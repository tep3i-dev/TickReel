package io.github.tep3idev.tickreel.history;

import java.util.ArrayList;

/**
 * 「いま実行中の出来事」の入れ子（スコープ）を持って、起きたことに原因の出来事の通し番号を結びつける。Minecraft に依らない。
 *
 * 予約 tick の実行・ブロックイベントの実行・ランダムティック・プレイヤー操作・近隣更新・形の更新は、実行の前後で
 * {@link #enter} / {@link #exit} する。その間に起きたブロックの変化・ブロックイベントの予約は、いちばん内側のスコープを
 * parent にする（スコープ自身も、入れ子の外側のスコープを parent にする）。スコープの中でブロックが変わったら、外側のスコープも含めて changed になる。
 *
 * lazy なスコープ（ランダムティック・プレイヤー操作・多くの近隣更新）は、中で何か起きるまで出来事として足さない。
 * ランダムティックは何も起きずに終わったら出来事にせず、数だけ {@link EventBuffer#randomUnchanged} に数える。
 * 近隣更新・形の更新も同じで、何も起きなかったものは {@link EventBuffer#neighborQuiet} / {@link EventBuffer#shapeQuiet} に数える。
 *
 * 近隣更新・形の更新（{@link #enterUpdate}）は、vanilla では更新が一度に実行されず、1 つの更新の処理が終わってから、その処理が
 * 起こした更新が実行される（深さ優先）ので、実行中のスコープは原因にならない。代わりに「出所の位置で最後に記録したブロックの変化」を
 * parent にする（出所が分からなければ、実行中のスコープ）。そのブロックの変化は、それを起こした更新の子なので、更新の連なりも
 * 原因の鎖としてたどれる。
 */
public final class EventLog {
	/** 実行中の出来事 1 つ。{@link #enter} が返し、{@link #exit} に渡す。 */
	public static final class Scope {
		private final EventBuffer buffer;
		private final TickEvent.Kind kind;
		private final long pos;
		private final int a;
		private final int b;
		/** 近隣更新・形の更新の「出所の変化」の通し番号（無ければ -1。実行中のスコープを parent にする） */
		private final int originSeq;
		/** 出来事として足した通し番号（まだ足していなければ -1） */
		private int seq = -1;
		/** buffer の中の位置（足していなければ -1） */
		private int index = -1;
		/** 足そうとしたが上限で捨てた */
		private boolean dropped;
		private boolean changed;

		private Scope(EventBuffer buffer, TickEvent.Kind kind, long pos, int a, int b, int originSeq) {
			this.buffer = buffer;
			this.kind = kind;
			this.pos = pos;
			this.a = a;
			this.b = b;
			this.originSeq = originSeq;
		}

		/** 出来事として足していれば、その通し番号（足していなければ -1）。 */
		public int seq() {
			return seq;
		}
	}

	private final ArrayList<Scope> stack = new ArrayList<>();

	/** 出来事の実行に入る。lazy = true なら、中で何か起きるまで出来事として足さない。 */
	public Scope enter(EventBuffer buffer, TickEvent.Kind kind, long pos, int a, int b, boolean lazy) {
		return push(new Scope(buffer, kind, pos, a, b, -1), lazy);
	}

	/**
	 * 近隣更新・形の更新の実行に入る。a は出所のブロックの registry id。origin は出所の位置（分からなければ {@link #NO_POS}）で、
	 * 届いた先 pos との差が b に入る（{@link TickEvent#packOrigin}）。出所の位置で記録したブロックの変化があれば、それが parent になる。
	 */
	public Scope enterUpdate(EventBuffer buffer, TickEvent.Kind kind, long pos, int a, long origin, boolean lazy) {
		int b = TickEvent.NO_ORIGIN;
		int originSeq = -1;
		if (origin != NO_POS) {
			b = TickEvent.packOrigin(unpackX(origin) - unpackX(pos), unpackY(origin) - unpackY(pos),
					unpackZ(origin) - unpackZ(pos));
			originSeq = buffer.lastBlockSeq(origin);
		}
		return push(new Scope(buffer, kind, pos, a, b, originSeq), lazy);
	}

	/** 位置の無い印（BlockPos#asLong が取りえない値）。 */
	public static final long NO_POS = Long.MIN_VALUE;

	// BlockPos#asLong の符号つき取り出し（x: 上位 26 bit、z: 次の 26 bit、y: 下位 12 bit）。Minecraft に依らないよう、ここで持つ。
	static int unpackX(long packed) {
		return (int) (packed >> 38);
	}

	static int unpackZ(long packed) {
		return (int) (packed << 26 >> 38);
	}

	static int unpackY(long packed) {
		return (int) (packed << 52 >> 52);
	}

	private Scope push(Scope scope, boolean lazy) {
		stack.add(scope);
		if (!lazy) {
			materialize(scope);
		}
		return scope;
	}

	/** 出来事の実行が終わった。内側の exit し忘れ（例外など）があれば一緒に閉じる。null は何もしない。 */
	public void exit(Scope scope) {
		if (scope == null) {
			return;
		}
		int index = stack.lastIndexOf(scope);
		if (index < 0) {
			return;
		}
		while (stack.size() > index + 1) {
			finish(stack.remove(stack.size() - 1));
		}
		finish(stack.remove(index));
	}

	/** ブロックの変化を足す。parent は今のスコープ。外側も含めて、スコープは changed になる。 */
	public void block(EventBuffer buffer, long pos, int oldStateId, int newStateId) {
		int parent = parentSeq(buffer);
		int seq = buffer.add(TickEvent.Kind.BLOCK, parent, pos, oldStateId, newStateId, true);
		if (seq >= 0) {
			buffer.noteBlock(pos, seq);
		}
		for (Scope scope : stack) {
			if (scope.buffer == buffer) {
				scope.changed = true;
			}
		}
	}

	/** 変化を伴わない出来事（ブロックイベントの予約など）を足す。parent は今のスコープ。通し番号（捨てたら -1）を返す。 */
	public int point(EventBuffer buffer, TickEvent.Kind kind, long pos, int a, int b) {
		return buffer.add(kind, parentSeq(buffer), pos, a, b, false);
	}

	/** 実行中のスコープを全部捨てる（frame を閉じるとき。exit し忘れが残っていても次の tick に持ち越さない）。 */
	public void clear() {
		stack.clear();
	}

	/** いま実行中のスコープの数（確認用）。 */
	public int depth() {
		return stack.size();
	}

	/** buffer に属する、いちばん内側のスコープの通し番号（足していなければここで足す）。無ければ -1。 */
	private int parentSeq(EventBuffer buffer) {
		for (int i = stack.size() - 1; i >= 0; i--) {
			Scope scope = stack.get(i);
			if (scope.buffer == buffer) {
				int seq = materialize(scope);
				if (seq >= 0 || !scope.dropped) {
					return seq;
				}
				// 上限で足せなかった更新のスコープは飛ばして、その外側を原因にする
			}
		}
		return -1;
	}

	/** スコープを出来事として足す（親になる外側のスコープが未登録なら先に足す）。通し番号（足せなければ -1）を返す。 */
	private int materialize(Scope scope) {
		if (scope.seq >= 0 || scope.dropped) {
			return scope.seq;
		}
		int parent = -1;
		if (scope.originSeq >= 0) {
			parent = scope.originSeq;
		} else {
			for (int i = stack.indexOf(scope) - 1; i >= 0; i--) {
				Scope outer = stack.get(i);
				if (outer.buffer == scope.buffer) {
					parent = materialize(outer);
					if (parent >= 0 || !outer.dropped) {
						break;
					}
				}
			}
		}
		int seq = scope.buffer.add(scope.kind, parent, scope.pos, scope.a, scope.b, false);
		if (seq < 0) {
			scope.dropped = true;
			return -1;
		}
		scope.seq = seq;
		scope.index = scope.buffer.size() - 1;
		return seq;
	}

	private void finish(Scope scope) {
		if (scope.index >= 0) {
			scope.buffer.replace(scope.index,
					new TickEvent(scope.seq, scope.kind, parentOf(scope), scope.pos, scope.a, scope.b, scope.changed));
		} else if (!scope.dropped && !scope.changed) {
			if (scope.kind == TickEvent.Kind.RANDOM_TICK) {
				scope.buffer.countRandomUnchanged();
			} else if (scope.kind.isUpdate()) {
				scope.buffer.countUpdateQuiet(scope.kind);
			}
		}
	}

	/** 足したときの parent をそのまま保つため、置き換え前の値から読む。 */
	private static int parentOf(Scope scope) {
		return scope.buffer.list().get(scope.index).parent();
	}
}
