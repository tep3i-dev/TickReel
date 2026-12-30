package io.github.tep3idev.tickreel.history;

import net.minecraft.core.BlockPos;
import net.minecraft.world.ticks.TickPriority;

/** 予約された tick 1 件の写し。triggerTick は記録時の gameTime 基準の絶対値。subTickOrder は元の値を保つ。 */
public record TickSnap<T>(T type, BlockPos pos, long triggerTick, TickPriority priority, long subTickOrder) {
}
