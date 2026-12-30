package io.github.tep3idev.tickreel;

/**
 * 再生バーの表示の純粋な計算（Minecraft に依らない）。バッジの種類・トラックの表示範囲と位置・速度の段階・キーの 1 回あたりの tick 数。
 * 見た目の基準は docs/ui-mock.html（view() の考え方）。
 */
public final class PlaybackBarMath {
	/** Shift を押しながら `,` `.` を押したときに動かす tick 数。 */
	public static final int SHIFT_STEPS = 10;

	/** トラックの先端の先に空ける幅の下限（tick）。 */
	private static final int VIEW_MARGIN_MIN = 12;
	/** トラックの先端の先に空ける幅（記録の長さに対する割合、パーセント）。小数の誤差を避けて整数で計算する。 */
	private static final long VIEW_MARGIN_PERCENT = 22;

	private PlaybackBarMath() {
	}

	/** バッジの種類。 */
	public enum Badge {
		/** 記録の範囲内を再生している（なぞり再生） */
		TRACE,
		/** 先端の先を実際に計算しながら再生している */
		COMPUTE,
		/** 逆再生 */
		REVERSE,
		/** 停止中（カーソルが記録の途中でも先端でも同じ） */
		PAUSED
	}

	public static Badge badge(PlaybackClock.Mode mode, long tick, long tip) {
		return switch (mode) {
			case FORWARD -> tick < tip ? Badge.TRACE : Badge.COMPUTE;
			case REVERSE -> Badge.REVERSE;
			case STOPPED -> Badge.PAUSED;
		};
	}

	/** トラックの右端の tick。先端の少し先まで（先端の先を見せる余白）。 */
	public static long viewEnd(long oldest, long tip) {
		long span = Math.max(0, tip - oldest);
		long margin = (span * VIEW_MARGIN_PERCENT + 99) / 100;
		return Math.max(tip + VIEW_MARGIN_MIN, tip + margin);
	}

	/** tick のトラック上の位置（0〜1）。範囲の外は端に収める。 */
	public static double fraction(long tick, long oldest, long viewEnd) {
		long width = viewEnd - oldest;
		if (width <= 0) {
			return 0;
		}
		return Math.max(0, Math.min(1, (tick - oldest) / (double) width));
	}

	/** トラックの幅（ピクセル）に対する位置（左端 = 0）。 */
	public static int pixel(long tick, long oldest, long viewEnd, int trackWidth) {
		return (int) Math.round(fraction(tick, oldest, viewEnd) * trackWidth);
	}

	/**
	 * トラック上の位置（トラックの左端からのピクセル）を tick にする（{@link #pixel} の逆）。範囲の外は両端に収める。
	 * viewEnd は表示の右端の tick なので、先端より右（先端の先）の tick にもなる。
	 */
	public static long tickAt(double px, int trackWidth, long oldest, long viewEnd) {
		if (trackWidth <= 0 || viewEnd <= oldest) {
			return oldest;
		}
		double f = Math.max(0, Math.min(1, px / trackWidth));
		return oldest + Math.round(f * (viewEnd - oldest));
	}

	/** 速度の段階を delta だけ動かす。両端で止まる。 */
	public static int shiftSpeed(int index, int delta) {
		return PlaybackClock.clampIndex(index + delta);
	}

	/** `,` `.` で動かす tick 数（Shift を押していれば 10、そうでなければ 1）。 */
	public static int stepCount(boolean shift) {
		return shift ? SHIFT_STEPS : 1;
	}
}
