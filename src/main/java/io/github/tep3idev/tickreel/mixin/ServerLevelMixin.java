package io.github.tep3idev.tickreel.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockEventData;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;

import io.github.tep3idev.tickreel.history.EventLog;
import io.github.tep3idev.tickreel.history.StepRecorder;

/**
 * 1 tick の中の出来事の記録（段 6）。ServerLevel#tick の中で vanilla が行う順に、次を捕まえる。
 * 予約 tick の実行（tickBlock / tickFluid。LevelTicks#tick から呼ばれる）→ ランダムティック（tickChunk の中の randomTick）
 * → ブロックイベントの実行（runBlockEvents の中の doBlockEvent）。ブロックイベントの予約は blockEvent の先頭。
 * いずれも実行の前後を try/finally（WrapMethod / WrapOperation）で挟み、その間に起きたブロックの変化を結びつける。
 */
@Mixin(ServerLevel.class)
public abstract class ServerLevelMixin {
	@Inject(method = "blockEvent", at = @At("HEAD"))
	private void tickreel$onBlockEventQueued(BlockPos pos, Block block, int b0, int b1, CallbackInfo ci) {
		StepRecorder.onBlockEventQueued((ServerLevel) (Object) this, pos, block, b0, b1);
	}

	@WrapMethod(method = "doBlockEvent")
	private boolean tickreel$doBlockEvent(BlockEventData eventData, Operation<Boolean> original) {
		EventLog.Scope scope = StepRecorder.enterBlockEvent((ServerLevel) (Object) this, eventData);
		try {
			return original.call(eventData);
		} finally {
			StepRecorder.exitEvent(scope);
		}
	}

	@WrapMethod(method = "tickBlock")
	private void tickreel$tickBlock(BlockPos pos, Block type, Operation<Void> original) {
		EventLog.Scope scope = StepRecorder.enterScheduledBlock((ServerLevel) (Object) this, pos, type);
		try {
			original.call(pos, type);
		} finally {
			StepRecorder.exitEvent(scope);
		}
	}

	@WrapMethod(method = "tickFluid")
	private void tickreel$tickFluid(BlockPos pos, Fluid type, Operation<Void> original) {
		EventLog.Scope scope = StepRecorder.enterScheduledFluid((ServerLevel) (Object) this, pos, type);
		try {
			original.call(pos, type);
		} finally {
			StepRecorder.exitEvent(scope);
		}
	}

	@WrapOperation(method = "tickChunk", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/world/level/block/state/BlockState;randomTick(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/core/BlockPos;Lnet/minecraft/util/RandomSource;)V"))
	private void tickreel$randomTickBlock(BlockState state, ServerLevel level, BlockPos pos, RandomSource random,
			Operation<Void> original) {
		EventLog.Scope scope = StepRecorder.enterRandomTickBlock(level, pos, state.getBlock());
		try {
			original.call(state, level, pos, random);
		} finally {
			StepRecorder.exitEvent(scope);
		}
	}

	@WrapOperation(method = "tickChunk", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/world/level/material/FluidState;randomTick(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/core/BlockPos;Lnet/minecraft/util/RandomSource;)V"))
	private void tickreel$randomTickFluid(FluidState state, ServerLevel level, BlockPos pos, RandomSource random,
			Operation<Void> original) {
		EventLog.Scope scope = StepRecorder.enterRandomTickFluid(level, pos, state.getType());
		try {
			original.call(state, level, pos, random);
		} finally {
			StepRecorder.exitEvent(scope);
		}
	}
}
