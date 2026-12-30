package io.github.tep3idev.tickreel.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import net.minecraft.world.level.block.piston.PistonMovingBlockEntity;

/**
 * 動いているピストンの内部の値。NBT には progressO しか入らない（progress は保存されない）ので、
 * 書き戻したあとに直接合わせる。
 */
@Mixin(PistonMovingBlockEntity.class)
public interface PistonMovingBlockEntityAccessor {
	@Accessor("progress")
	void tickreel$setProgress(float progress);

	@Accessor("progressO")
	float tickreel$getProgressO();

	@Accessor("progressO")
	void tickreel$setProgressO(float progressO);

	@Accessor("lastTicked")
	void tickreel$setLastTicked(long lastTicked);
}
