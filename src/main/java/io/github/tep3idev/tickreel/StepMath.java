package io.github.tep3idev.tickreel;

/** Minecraft に依らない純粋な計算。 */
public final class StepMath {
	/** vanilla の /tick step と同じ上限。 */
	public static final int MAX_STEPS = 72000;

	public static final int DEFAULT_RADIUS = 4;
	public static final int MIN_RADIUS = 1;
	public static final int MAX_RADIUS = 32;
	public static final int DEFAULT_HISTORY = 600;
	public static final int MIN_HISTORY = 1;
	public static final int MAX_HISTORY = 72000;

	/** 記録が使うメモリの上限（メガバイト）。見積もりの合計がこれを超えたら古い側から捨てる。 */
	public static final int DEFAULT_MEMORY_MB = 256;
	public static final int MIN_MEMORY_MB = 1;
	public static final int MAX_MEMORY_MB = 16384;

	private StepMath() {
	}

	/** メモリの上限（メガバイト）を MIN_MEMORY_MB〜MAX_MEMORY_MB に収める。 */
	public static int clampMemoryMb(int megabytes) {
		return Math.max(MIN_MEMORY_MB, Math.min(MAX_MEMORY_MB, megabytes));
	}

	/** メガバイトをバイトにする。 */
	public static long memoryBytes(int megabytes) {
		return (long) clampMemoryMb(megabytes) * 1024L * 1024L;
	}

	/** 進める tick 数を 1〜MAX_STEPS に収める。 */
	public static int clampSteps(int steps) {
		return Math.max(1, Math.min(MAX_STEPS, steps));
	}

	/** 戻す tick 数を 1〜MAX_STEPS に収める。 */
	public static int clampBack(int steps) {
		return clampSteps(steps);
	}

	/** 記録する範囲（プレイヤーの周りのチャンク半径）を 1〜MAX_RADIUS に収める。 */
	public static int clampRadius(int radius) {
		return Math.max(MIN_RADIUS, Math.min(MAX_RADIUS, radius));
	}

	/** 記録の長さ（tick）を 1〜MAX_HISTORY に収める。 */
	public static int clampHistory(int history) {
		return Math.max(MIN_HISTORY, Math.min(MAX_HISTORY, history));
	}
}
