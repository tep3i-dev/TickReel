package io.github.tep3idev.tickreel.history;

/**
 * トラックの上の点（frame ごとの小さな要約）のビット。Minecraft に依らない。
 * CHANGE = その tick にブロックが変わった（白）、RANDOM = ランダムティックで変わったブロックがあった（緑）、
 * BUD = BUD 状態が新しく始まった（橙）。
 */
public final class TrackMarks {
	public static final int CHANGE = 1;
	public static final int RANDOM = 2;
	public static final int BUD = 4;

	private TrackMarks() {
	}

	public static int of(boolean change, boolean random, boolean budStart) {
		return (change ? CHANGE : 0) | (random ? RANDOM : 0) | (budStart ? BUD : 0);
	}
}
