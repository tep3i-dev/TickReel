package io.github.tep3idev.tickreel.history;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;

/**
 * 1 つのディメンションの 1 tick ぶんの出来事の並び（通し番号つき）。Minecraft に依らない。
 * 1 frame に積む件数には上限がある（巨大な /fill などで frame が肥大しないように）。超えた分は数だけ数える。
 *
 * 近隣更新・形の更新（{@link TickEvent.Kind#isUpdate}。段 7）は、1 回の setBlock で 6 件ずつ出て桁違いに多いので、
 * 上限を別枠（{@link #MAX_UPDATES}）にして、ブロックの変化・予約 tick などの出来事を押し出さないようにしている。
 * また、何も起きなかった更新（子の出来事が無く、注目するブロックでもない）は位置を持たず、数だけ数える。
 */
public final class EventBuffer {
	/** 1 つの frame（ディメンション）に積む出来事の上限（近隣更新・形の更新を除く）。 */
	public static final int MAX_EVENTS = 10_000;
	/** 1 つの frame（ディメンション）に積む近隣更新・形の更新の上限（上の MAX_EVENTS とは別枠）。 */
	public static final int MAX_UPDATES = 4_000;

	private final ArrayList<TickEvent> events = new ArrayList<>();
	private int nextSeq;
	private int randomUnchanged;
	private int dropped;
	/** events のうち近隣更新・形の更新の件数 */
	private int updates;
	private int updatesDropped;
	private int neighborQuiet;
	private int shapeQuiet;
	/** 位置 → その位置で最後に記録したブロックの変化の通し番号（frame を閉じるまでの作業用。{@link #endTick} で捨てる） */
	private Long2IntOpenHashMap lastBlock;

	/** 出来事を足して、通し番号を返す。上限を超えて捨てたら -1（通し番号は使わない）。 */
	int add(TickEvent.Kind kind, int parent, long pos, int a, int b, boolean changed) {
		if (kind.isUpdate()) {
			if (updates >= MAX_UPDATES) {
				updatesDropped++;
				return -1;
			}
			updates++;
		} else if (events.size() - updates >= MAX_EVENTS) {
			dropped++;
			return -1;
		}
		int seq = nextSeq++;
		events.add(new TickEvent(seq, kind, parent, pos, a, b, changed));
		return seq;
	}

	/** 最後に足したもの（index = size - 1）を含め、index 番目を置き換える。 */
	void replace(int index, TickEvent event) {
		events.set(index, event);
	}

	int size() {
		return events.size();
	}

	/** 変化の無かったランダムティックを 1 つ数える。 */
	void countRandomUnchanged() {
		randomUnchanged++;
	}

	/** 何も起きなかった近隣更新・形の更新を 1 つ数える。 */
	void countUpdateQuiet(TickEvent.Kind kind) {
		if (kind == TickEvent.Kind.NEIGHBOR_UPDATE) {
			neighborQuiet++;
		} else {
			shapeQuiet++;
		}
	}

	/** その位置のブロックの変化として記録した通し番号を覚える（近隣更新・形の更新の「出所の変化」を引くため）。 */
	void noteBlock(long pos, int seq) {
		if (lastBlock == null) {
			lastBlock = new Long2IntOpenHashMap();
			lastBlock.defaultReturnValue(-1);
		}
		lastBlock.put(pos, seq);
	}

	/** その位置で最後に記録したブロックの変化の通し番号。無ければ -1。 */
	int lastBlockSeq(long pos) {
		return lastBlock == null ? -1 : lastBlock.get(pos);
	}

	/** frame を閉じるとき。作業用の表を捨てる（記録としては持ち続けない）。 */
	public void endTick() {
		lastBlock = null;
	}

	/** 通し番号の順に並んだ出来事（読み取り専用）。 */
	public List<TickEvent> list() {
		return Collections.unmodifiableList(events);
	}

	/** 変化の無かったランダムティックの数（位置は持たない）。 */
	public int randomUnchanged() {
		return randomUnchanged;
	}

	/** 上限を超えて記録できなかった出来事の数（近隣更新・形の更新を除く）。 */
	public int dropped() {
		return dropped;
	}

	/** 上限（{@link #MAX_UPDATES}）を超えて記録できなかった近隣更新・形の更新の数。 */
	public int updatesDropped() {
		return updatesDropped;
	}

	/** 何も起きなかった近隣更新の数（位置は持たない。空気への更新は数えない）。 */
	public int neighborQuiet() {
		return neighborQuiet;
	}

	/** 何も起きなかった形の更新の数（位置は持たない。空気への更新は数えない）。 */
	public int shapeQuiet() {
		return shapeQuiet;
	}

	public boolean isEmpty() {
		return events.isEmpty() && randomUnchanged == 0 && dropped == 0 && updatesDropped == 0 && neighborQuiet == 0
				&& shapeQuiet == 0;
	}
}
