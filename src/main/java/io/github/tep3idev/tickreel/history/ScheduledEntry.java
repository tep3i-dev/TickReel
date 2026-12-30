package io.github.tep3idev.tickreel.history;

/**
 * 予約された tick 1 件の「あと何 tick で動くか」（段 6。frame の終わりの schedulePost から作る）。
 * pos = BlockPos#asLong、target = 予約されたブロック（fluid なら液体）の registry id、remaining = あと何 tick で実行されるか
 * （frame の終わりの gameTime からの差。次の tick で動くものは 1）、priority = TickPriority の値（-3〜3）。
 */
public record ScheduledEntry(long pos, int target, boolean fluid, int remaining, int priority) {
}
