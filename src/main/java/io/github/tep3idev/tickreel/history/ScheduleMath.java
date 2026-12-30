package io.github.tep3idev.tickreel.history;

/**
 * 予約された tick（LevelTicks）の時刻の変換。Minecraft に依らない。
 * gameTime そのものは戻さないので、記録した時点の「残り何 tick か」に直して今の gameTime に足す。
 */
public final class ScheduleMath {
	private ScheduleMath() {
	}

	/** 記録した時点（snapshotGameTime）から見た、あと何 tick で実行されるか。 */
	public static long remaining(long triggerTick, long snapshotGameTime) {
		return triggerTick - snapshotGameTime;
	}

	/** 記録時の残りを保ったまま、今の gameTime 基準の実行時刻に直す。 */
	public static long rebase(long triggerTick, long snapshotGameTime, long nowGameTime) {
		return nowGameTime + remaining(triggerTick, snapshotGameTime);
	}
}
