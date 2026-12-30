package io.github.tep3idev.tickreel.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;

import io.github.tep3idev.tickreel.ClientBlockChanges;
import io.github.tep3idev.tickreel.history.StepRecorder;

/**
 * ブロックが置き換わる箇所（Level#setBlock の本体）。サーバー側では置き換わる前の状態を記録に渡し、クライアント側では
 * 変わったことだけを数える（「向き」の表示の調べ直し）。
 */
@Mixin(LevelChunk.class)
public abstract class LevelChunkMixin {
	@Inject(method = "setBlockState", at = @At("HEAD"))
	private void tickreel$beforeSetBlockState(BlockPos pos, BlockState state, int flags,
			CallbackInfoReturnable<BlockState> cir) {
		LevelChunk chunk = (LevelChunk) (Object) this;
		if (chunk.getLevel().isClientSide()) {
			ClientBlockChanges.mark();
		}
		StepRecorder.onBlockChange(chunk, pos, state);
	}
}
