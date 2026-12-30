package io.github.tep3idev.tickreel;

/** タイムライン（スライダー）の位置と tick の換算。Minecraft に依らない純粋な計算。 */
public final class TimelineMath {
	private TimelineMath() {
	}

	/** tick をスライダーの位置（0.0〜1.0）にする。範囲が 0 の長さのときは 1.0（右端）。範囲外は端に収める。 */
	public static double toValue(long tick, long oldest, long tip) {
		if (tip <= oldest) {
			return 1.0;
		}
		return Math.clamp((tick - oldest) / (double) (tip - oldest), 0.0, 1.0);
	}

	/** スライダーの位置（0.0〜1.0）を、いちばん近い tick にする。 */
	public static long toTick(double value, long oldest, long tip) {
		if (tip <= oldest) {
			return oldest;
		}
		return oldest + Math.round(Math.clamp(value, 0.0, 1.0) * (tip - oldest));
	}

	/** いまの tick から目標の tick へ動くための要求。負 = 戻す tick 数、正 = 進める tick 数、0 = 動かさない。 */
	public static long delta(long current, long target) {
		return target - current;
	}

	/** 数値入力の文字列を tick 数（1〜上限）にする。数字でない・空・0 以下は -1（無効）。 */
	public static int parseSteps(String text) {
		if (text == null || text.isBlank()) {
			return -1;
		}
		try {
			long value = Long.parseLong(text.trim());
			if (value < 1) {
				return -1;
			}
			return StepMath.clampSteps((int) Math.min(value, StepMath.MAX_STEPS));
		} catch (NumberFormatException e) {
			return -1;
		}
	}
}
