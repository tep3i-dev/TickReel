package io.github.tep3idev.tickreel;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * クライアント → サーバー。キーなどで押された操作。
 * count = 進める/戻す tick 数（STEP_*）・速度の段階（SET_SPEED）、target = 目標の論理 tick（SEEK）。使わない欄は 0。
 */
public record StepPayload(int action, int count, long target) implements CustomPacketPayload {
	public static final CustomPacketPayload.Type<StepPayload> TYPE =
			new CustomPacketPayload.Type<>(TickReel.id("step"));

	public static final StreamCodec<RegistryFriendlyByteBuf, StepPayload> CODEC = StreamCodec.composite(
			ByteBufCodecs.VAR_INT, StepPayload::action,
			ByteBufCodecs.VAR_INT, StepPayload::count,
			ByteBufCodecs.VAR_LONG, StepPayload::target,
			StepPayload::new);

	public static StepPayload of(StepAction action, int count) {
		return new StepPayload(action.id(), count, 0L);
	}

	/** 目標の tick へ動く（シーク）。 */
	public static StepPayload seek(long target) {
		return new StepPayload(StepAction.SEEK.id(), 0, target);
	}

	@Override
	public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
		return TYPE;
	}
}
