package io.github.tep3idev.tickreel.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;

import io.github.tep3idev.tickreel.history.StepRecorder;

/** BlockEntity#setChanged が呼ぶ Level#blockEntityChanged。中身が変わったブロックエンティティの印にする。 */
@Mixin(Level.class)
public abstract class LevelMixin {
	@Inject(method = "blockEntityChanged", at = @At("HEAD"))
	private void tickreel$onBlockEntityChanged(BlockPos pos, CallbackInfo ci) {
		StepRecorder.onBlockEntityChanged((Level) (Object) this, pos);
	}
}
