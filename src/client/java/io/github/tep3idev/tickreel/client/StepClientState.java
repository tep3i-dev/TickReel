package io.github.tep3idev.tickreel.client;

import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.piston.PistonMovingBlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import io.github.tep3idev.tickreel.MovingPistonsPayload;
import io.github.tep3idev.tickreel.PowerPayload;
import io.github.tep3idev.tickreel.StatusPayload;
import io.github.tep3idev.tickreel.TickEventsPayload;
import io.github.tep3idev.tickreel.TrackPayload;
import io.github.tep3idev.tickreel.mixin.PistonMovingBlockEntityAccessor;

/**
 * サーバーから届いた記録の状況（HUD 用）・1 tick 内の出来事（段 6）・トラックの点・通電と方向のデータ（段 7）。
 * 届いていない（専用サーバーなど）ときは null。出来事・トラックの点・通電のデータは停止中だけ届く。
 */
public final class StepClientState {
	private static volatile StatusPayload status;
	private static volatile TickEventsPayload events;
	private static volatile TrackPayload track;
	private static volatile PowerPayload power;

	private StepClientState() {
	}

	public static StatusPayload status() {
		return status;
	}

	/** カーソルの位置の tick の出来事・予約の残り・BUD（停止中に届いた最後のもの）。 */
	public static TickEventsPayload events() {
		return events;
	}

	/** トラックの点（frame ごとの印）。 */
	public static TrackPayload track() {
		return track;
	}

	/**
	 * カーソルの位置の tick の通電・方向のデータ（停止中に届いた最後のもの。進行中は古い値が残る。
	 * 使うときは {@code power().tick() == status().tick()} を確かめて、古い payload を避ける）。
	 */
	public static PowerPayload power() {
		return power;
	}

	/** gametest 用: 届いた出来事を差し替える（古い payload を描かないことの確認）。 */
	public static void setEventsForTest(TickEventsPayload payload) {
		events = payload;
	}

	public static void register() {
		ClientPlayNetworking.registerGlobalReceiver(StatusPayload.TYPE, (payload, context) -> status = payload);
		ClientPlayNetworking.registerGlobalReceiver(TickEventsPayload.TYPE, (payload, context) -> events = payload);
		ClientPlayNetworking.registerGlobalReceiver(TrackPayload.TYPE, (payload, context) -> track = payload);
		ClientPlayNetworking.registerGlobalReceiver(PowerPayload.TYPE, (payload, context) -> power = payload);
		ClientPlayNetworking.registerGlobalReceiver(MovingPistonsPayload.TYPE,
				(payload, context) -> placeMovingPistons(context.client().level, payload));
		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
			status = null;
			events = null;
			track = null;
			power = null;
		});
	}

	/**
	 * 戻す・なぞるで移った先の tick の、動いているピストンの BE を作る。同じ bundle で先にブロックの更新が処理されている。
	 * ブロックの状態が変わらないまま BE を差し替えると、描画が前の BE を持ち続けるので、区画を描き直させる。
	 */
	private static void placeMovingPistons(ClientLevel level, MovingPistonsPayload payload) {
		for (MovingPistonsPayload.Entry entry : payload.pistons()) {
			BlockState state = level.getBlockState(entry.pos());
			if (!state.is(Blocks.MOVING_PISTON)) {
				continue;
			}
			PistonMovingBlockEntity piston = new PistonMovingBlockEntity(entry.pos(), state, entry.movedState(),
					entry.direction(), entry.extending(), entry.source());
			level.setBlockEntity(piston);
			PistonMovingBlockEntityAccessor accessor = (PistonMovingBlockEntityAccessor) piston;
			accessor.tickreel$setProgressO(entry.progressO());
			accessor.tickreel$setProgress(entry.progress());
			accessor.tickreel$setLastTicked(level.getGameTime());
			level.sendBlockUpdated(entry.pos(), state, state, Block.UPDATE_CLIENTS);
		}
	}
}
