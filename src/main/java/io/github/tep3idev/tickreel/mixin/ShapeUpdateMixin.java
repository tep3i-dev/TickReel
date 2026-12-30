package io.github.tep3idev.tickreel.mixin;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

import io.github.tep3idev.tickreel.history.EventLog;
import io.github.tep3idev.tickreel.history.StepRecorder;

/**
 * 形の更新（PP）の記録（段 7）。Level#neighborShapeChanged が積む 1 件の更新（CollectingNeighborUpdater の ShapeUpdate）の
 * 実行 runNext の前後を挟む。届いた先は pos（形を更新されるブロック）、出所は neighborPos（変わった隣）。
 */
@Mixin(targets = "net.minecraft.world.level.redstone.CollectingNeighborUpdater$ShapeUpdate")
public abstract class ShapeUpdateMixin {
	@Shadow
	@Final
	private BlockPos pos;
	@Shadow
	@Final
	private BlockPos neighborPos;
	@Shadow
	@Final
	private BlockState neighborState;

	@WrapMethod(method = "runNext")
	private boolean tickreel$runNext(Level level, Operation<Boolean> original) {
		EventLog.Scope scope = StepRecorder.enterShapeUpdate(level, pos, neighborState.getBlock(), neighborPos);
		try {
			return original.call(level);
		} finally {
			StepRecorder.exitEvent(scope);
		}
	}
}
