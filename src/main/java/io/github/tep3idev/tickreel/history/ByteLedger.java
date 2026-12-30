package io.github.tep3idev.tickreel.history;

import java.util.IdentityHashMap;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.LongSupplier;

/**
 * 記録が使っているバイト数の見積もりの合計を、増分で持つ帳簿。Minecraft に依らない。
 *
 * 1 つの frame にだけ属するもの（差分 1 件など）は {@link #add} で足し引きする。複数の frame で共有されるもの
 * （前の frame の after と次の frame の before が同じ NBT、同じ中身の予約の写しなど）は {@link #retain} /
 * {@link #release} で参照を数え、最初の 1 回だけバイト数を足し、最後の参照が外れたときに引く（同一性で見分ける）。
 * こうして、毎 tick 全部を数え直さずに合計を保つ。
 */
public final class ByteLedger {
	private static final class Entry {
		final long bytes;
		int refs;

		Entry(long bytes) {
			this.bytes = bytes;
		}
	}

	private final Map<Object, Entry> shared = new IdentityHashMap<>();
	private long total;

	/** いまの合計（バイト）。 */
	public long total() {
		return total;
	}

	/** 共有されている物の種類の数（テスト・確認用）。 */
	public int sharedCount() {
		return shared.size();
	}

	/** その frame だけが持つ分を足す（引くときは負の値）。 */
	public void add(long bytes) {
		total += bytes;
	}

	/**
	 * 共有される物を 1 つ参照する。初めて参照されたときだけ bytes を計算して合計に足し、true を返す
	 * （呼び出し側は、その物が持つ別の共有物もここで参照する）。2 回目以降は何も足さず false。
	 */
	public boolean retain(Object key, LongSupplier bytes) {
		Entry entry = shared.get(key);
		if (entry != null) {
			entry.refs++;
			return false;
		}
		entry = new Entry(bytes.getAsLong());
		entry.refs = 1;
		shared.put(key, entry);
		total += entry.bytes;
		return true;
	}

	/** {@link #retain} の対。最後の参照が外れたときだけ合計から引き、true を返す。 */
	public boolean release(Object key) {
		Entry entry = shared.get(key);
		if (entry == null) {
			return false;
		}
		if (--entry.refs > 0) {
			return false;
		}
		shared.remove(key);
		total -= entry.bytes;
		return true;
	}

	/**
	 * 合計が limit を超えている間、古い側から捨てる（release が捨てた要素の分を帳簿から引く）。
	 * 1 つは必ず残す（1 つの frame だけで超えていても、それ以上は捨てられない）。捨てた数を返す。
	 */
	public <T> int trim(RingBuffer<T> buffer, long limit, Consumer<T> release) {
		int removed = 0;
		while (total > limit && buffer.size() > 1) {
			release.accept(buffer.removeFirst());
			removed++;
		}
		return removed;
	}
}
