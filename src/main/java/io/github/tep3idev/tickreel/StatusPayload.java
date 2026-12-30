package io.github.tep3idev.tickreel;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * サーバー → クライアント。記録した tick 数・戻した tick 数・記録の上限（HUD の表示用）と、
 * タイムラインの位置（いまの論理 tick・記録の一番古い tick・記録の先端の tick）。
 * 段 4 から、recorded はカーソルより未来の記録も含む総数、rewound はそのうち未来（なぞって進める）の数、
 * tick はカーソルの位置、tip は先端（= oldest + recorded。編集だけのフレームが挟まるときは少し小さい）。
 * mode は再生の時計の状態（PlaybackClock.Mode の id）、speedIndex は再生速度の段階の番号。
 * limited は、記録のメモリの上限（バイト数）で古い側を捨てていて、記録が長さの設定（capacity）より短くなっていること。
 */
public record StatusPayload(int recorded, int rewound, int capacity, long tick, long oldest, long tip, boolean limited,
		int mode, int speedIndex)
		implements CustomPacketPayload {
	public static final CustomPacketPayload.Type<StatusPayload> TYPE =
			new CustomPacketPayload.Type<>(TickReel.id("status"));

	public static final StreamCodec<RegistryFriendlyByteBuf, StatusPayload> CODEC = StreamCodec.composite(
			ByteBufCodecs.VAR_INT, StatusPayload::recorded,
			ByteBufCodecs.VAR_INT, StatusPayload::rewound,
			ByteBufCodecs.VAR_INT, StatusPayload::capacity,
			ByteBufCodecs.VAR_LONG, StatusPayload::tick,
			ByteBufCodecs.VAR_LONG, StatusPayload::oldest,
			ByteBufCodecs.VAR_LONG, StatusPayload::tip,
			ByteBufCodecs.BOOL, StatusPayload::limited,
			ByteBufCodecs.VAR_INT, StatusPayload::mode,
			ByteBufCodecs.VAR_INT, StatusPayload::speedIndex,
			StatusPayload::new);

	@Override
	public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
		return TYPE;
	}
}
