package io.github.tep3idev.tickreel.mixin;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;

import io.github.tep3idev.tickreel.history.EventLog;
import io.github.tep3idev.tickreel.history.StepRecorder;

/**
 * 近隣更新（NC）の記録（段 7）。Level#neighborChanged(state, pos, block, orientation, movedByPiston) が積む 1 件の更新
 * （CollectingNeighborUpdater の FullNeighborUpdate。ピストンが動かしたブロックへの更新・コンパレーターへの出力の更新など）の
 * 実行 runNext の前後を挟む。出所の位置は渡されないので不明にする。
 */
@Mixin(targets = "net.minecraft.world.level.redstone.CollectingNeighborUpdater$FullNeighborUpdate")
public abstract class FullNeighborUpdateMixin {
	@Shadow
	@Final
	private BlockPos pos;
	@Shadow
	@Final
	private Block block;

	@WrapMethod(method = "runNext")
	private boolean tickreel$runNext(Level level, Operation<Boolean> original) {
		EventLog.Scope scope = StepRecorder.enterNeighborUpdate(level, pos, block, null);
		try {
			return original.call(level);
		} finally {
			StepRecorder.exitEvent(scope);
		}
	}
}
