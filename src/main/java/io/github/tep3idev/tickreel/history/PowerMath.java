package io.github.tep3idev.tickreel.history;

import java.util.Comparator;
import java.util.List;

/**
 * 通電・方向の表示のための純粋な計算（段 7）。Minecraft に依らない。向きは Direction#ordinal の順
 * （0 DOWN・1 UP・2 NORTH・3 SOUTH・4 WEST・5 EAST。反対向きは番号の最下位ビットを反転させたもの）で持つ。
 */
public final class PowerMath {
	/** レッドストーンワイヤー（level = 信号の強さ） */
	public static final int WIRE = 0;
	/** ワイヤー以外の信号源（level = 出している強さ、dirs = 出している向き） */
	public static final int SOURCE = 1;
	/** 強く動力を受けているブロック（隣の信号源から直接の動力を受けている） */
	public static final int STRONG = 2;
	/** 弱く動力を受けているブロック（隣の信号を受けているが、直接の動力ではない） */
	public static final int WEAK = 3;
	/**
	 * 動力を受ける側のブロック（ピストン・ディスペンサー・ドロッパー・ランプ・ドア・トラップドア・フェンスゲート・音符ブロック）で、
	 * 隣から信号を受けているもの（vanilla の hasNeighborSignal が true）。導体の STRONG / WEAK とは別の種類で、この種類のブロックは
	 * 導体であっても STRONG / WEAK にはせず、これだけで出す。level = 隣から受けている一番強い信号（1〜15）。
	 * ピストンの準接続（真上の動力）は入れない（BUD の表示が受け持つ）。
	 */
	public static final int RECEIVER = 4;

	/** クライアントへ送る件数の上限（超えたら位置の順に切る。全件数は別に送る）。 */
	public static final int MAX_ENTRIES = 4096;
	/** 6 方向すべてのビット */
	public static final int ALL_DIRS = 0b111111;

	/** 位置の順（同じ位置なら種類の順）。 */
	public static final Comparator<PowerEntry> ORDER =
			Comparator.comparingLong(PowerEntry::pos).thenComparingInt(PowerEntry::kind);

	private PowerMath() {
	}

	/** 向き（Direction#ordinal）のビット。 */
	public static int dirBit(int direction) {
		return 1 << direction;
	}

	public static boolean hasDir(int dirs, int direction) {
		return (dirs & dirBit(direction)) != 0;
	}

	/** 反対向き（Direction#getOpposite）の番号。 */
	public static int opposite(int direction) {
		return direction ^ 1;
	}

	/** 各向きで `BlockState#getSignal(level, pos, 向き)` が返した値のうち最大のもの（そのブロックが出している強さ）。 */
	public static int outputLevel(int[] signals) {
		int best = 0;
		for (int signal : signals) {
			best = Math.max(best, signal);
		}
		return best;
	}

	/**
	 * 信号を出している向き（出す先のブロックがある向き）のビット。`getSignal(…, d)` は「d の反対側にあるブロックへ出す信号」
	 * （受け取る側から見た向きで聞くため）なので、signals[d] > 0 なら反対向き d^1 のビットを立てる。
	 * 例: リピーターは FACING（入力側）を聞かれたときだけ値を返す = 出力は FACING の反対側。
	 */
	public static int outputDirs(int[] signals) {
		int dirs = 0;
		for (int d = 0; d < signals.length; d++) {
			if (signals[d] > 0) {
				dirs |= dirBit(opposite(d));
			}
		}
		return dirs;
	}

	/**
	 * 動力を受けているブロックの種類。direct = そのブロックが隣から受けている直接の動力の強さ（SignalGetter#getDirectSignalTo）、
	 * best = 隣から受けている一番強い信号（getBestNeighborSignal。直接の動力を含む）。どちらも 0 なら -1。
	 */
	public static int poweredKind(int direct, int best) {
		if (direct > 0) {
			return STRONG;
		}
		return best > 0 ? WEAK : -1;
	}

	/** {@link #poweredKind} に対応する強さ。 */
	public static int poweredLevel(int direct, int best) {
		return direct > 0 ? direct : best;
	}

	/** 位置の順に並べて、上限の件数に切る。 */
	public static List<PowerEntry> sortedAndLimited(List<PowerEntry> entries, int max) {
		List<PowerEntry> sorted = entries.stream().sorted(ORDER).toList();
		return sorted.size() <= max ? sorted : List.copyOf(sorted.subList(0, max));
	}
}
