package io.github.tep3idev.tickreel.mixin;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.redstone.NeighborUpdater;

import io.github.tep3idev.tickreel.history.EventLog;
import io.github.tep3idev.tickreel.history.StepRecorder;

/**
 * 近隣更新（NC）の記録（段 7）。ブロックが変わったときの Level#updateNeighborsAt が積む「6 方向への近隣更新」
 * （CollectingNeighborUpdater の MultiNeighborUpdate）の、1 方向ぶんの実行 runNext の前後を挟む。出所は sourcePos、
 * 届いた先は sourcePos の UPDATE_ORDER[idx] 側（runNext が idx を進める前の値）。
 */
@Mixin(targets = "net.minecraft.world.level.redstone.CollectingNeighborUpdater$MultiNeighborUpdate")
public abstract class MultiNeighborUpdateMixin {
	@Shadow
	@Final
	private BlockPos sourcePos;
	@Shadow
	@Final
	private Block sourceBlock;
	@Shadow
	private int idx;

	@WrapMethod(method = "runNext")
	private boolean tickreel$runNext(Level level, Operation<Boolean> original) {
		EventLog.Scope scope = null;
		if (idx < NeighborUpdater.UPDATE_ORDER.length) {
			scope = StepRecorder.enterNeighborUpdate(level, sourcePos.relative(NeighborUpdater.UPDATE_ORDER[idx]), sourceBlock,
					sourcePos);
		}
		try {
			return original.call(level);
		} finally {
			StepRecorder.exitEvent(scope);
		}
	}
}
