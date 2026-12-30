package io.github.tep3idev.tickreel.mixin;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerPlayerGameMode;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;

import io.github.tep3idev.tickreel.history.EventLog;
import io.github.tep3idev.tickreel.history.StepRecorder;
import io.github.tep3idev.tickreel.history.TickEvent;

/**
 * プレイヤー操作（ブロックを壊す・ブロックを使う/置く・アイテムを使う）の出来事（段 6）。
 * 操作の間に起きたブロックの変化を結びつける。何も起きなかった操作は出来事にしない（遅延）。
 */
@Mixin(ServerPlayerGameMode.class)
public abstract class ServerPlayerGameModeMixin {
	@Shadow
	@Final
	protected ServerPlayer player;

	@WrapMethod(method = "destroyBlock")
	private boolean tickreel$destroyBlock(BlockPos pos, Operation<Boolean> original) {
		EventLog.Scope scope = StepRecorder.enterPlayer(this.player, pos, TickEvent.PLAYER_DESTROY);
		try {
			return original.call(pos);
		} finally {
			StepRecorder.exitEvent(scope);
		}
	}

	@WrapMethod(method = "useItemOn")
	private InteractionResult tickreel$useItemOn(ServerPlayer player, Level level, ItemStack itemStack,
			InteractionHand hand, BlockHitResult hitResult, Operation<InteractionResult> original) {
		EventLog.Scope scope = StepRecorder.enterPlayer(player, hitResult.getBlockPos(), TickEvent.PLAYER_USE_BLOCK);
		try {
			return original.call(player, level, itemStack, hand, hitResult);
		} finally {
			StepRecorder.exitEvent(scope);
		}
	}

	@WrapMethod(method = "useItem")
	private InteractionResult tickreel$useItem(ServerPlayer player, Level level, ItemStack itemStack,
			InteractionHand hand, Operation<InteractionResult> original) {
		EventLog.Scope scope = StepRecorder.enterPlayer(player, player.blockPosition(), TickEvent.PLAYER_USE_ITEM);
		try {
			return original.call(player, level, itemStack, hand);
		} finally {
			StepRecorder.exitEvent(scope);
		}
	}

}
