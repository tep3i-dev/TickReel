package io.github.tep3idev.tickreel;

import java.util.List;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

import io.github.tep3idev.tickreel.history.PowerEntry;
import io.github.tep3idev.tickreel.history.PowerMath;
import io.github.tep3idev.tickreel.history.PowerView;

/**
 * サーバー → クライアント（段 7）。カーソルの位置の tick の、通電・方向の表示のためのデータ（ワイヤーの強さ・信号源の出力と向き・
 * 動力を受けているブロック）。受け取ったプレイヤーのいるディメンションの範囲内のぶんだけ。出来事の payload
 * （{@link TickEventsPayload}）と同じ時機（停止中に、カーソルか積んでいる編集の数が変わったとき）に送る。
 * 中身は {@link PowerView}（意味は {@link PowerEntry}）。位置は long の BlockPos#asLong、ブロックは registry の id。
 */
public record PowerPayload(long tick, int total, List<PowerEntry> entries) implements CustomPacketPayload {
	public static final CustomPacketPayload.Type<PowerPayload> TYPE = new CustomPacketPayload.Type<>(TickReel.id("power"));

	private static final StreamCodec<RegistryFriendlyByteBuf, PowerEntry> ENTRY = StreamCodec.composite(
			ByteBufCodecs.VAR_LONG, PowerEntry::pos,
			ByteBufCodecs.VAR_INT, PowerEntry::block,
			ByteBufCodecs.VAR_INT, PowerEntry::kind,
			ByteBufCodecs.VAR_INT, PowerEntry::level,
			ByteBufCodecs.VAR_INT, PowerEntry::dirs,
			PowerEntry::new);

	public static final StreamCodec<RegistryFriendlyByteBuf, PowerPayload> CODEC = StreamCodec.composite(
			ByteBufCodecs.VAR_LONG, PowerPayload::tick,
			ByteBufCodecs.VAR_INT, PowerPayload::total,
			ENTRY.apply(ByteBufCodecs.list(PowerMath.MAX_ENTRIES)), PowerPayload::entries,
			PowerPayload::new);

	public static PowerPayload of(PowerView view) {
		return new PowerPayload(view.tick(), view.total(), view.entries());
	}

	@Override
	public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
		return TYPE;
	}
}
