package io.github.tep3idev.tickreel;

import java.util.List;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

/**
 * サーバー → クライアント。戻す・なぞるで移った先の tick で動いているピストン。
 * vanilla はこのブロックエンティティをクライアントへ送らない（クライアントがブロックイベントから自分で作る）ので、
 * 作るのに要る値を送る。moving_piston のブロックの更新より後に処理されるように、同じ bundle に続けて入れる。
 */
public record MovingPistonsPayload(List<Entry> pistons) implements CustomPacketPayload {
	public static final CustomPacketPayload.Type<MovingPistonsPayload> TYPE =
			new CustomPacketPayload.Type<>(TickReel.id("moving_pistons"));

	/** 載せる数の上限。bundle に入るパケットは 4096 個までで、1 個はこの payload が使う。 */
	public static final int MAX_PISTONS = 4095;

	/** progressO と progress は、その tick の終わりのサーバーの値。 */
	public record Entry(BlockPos pos, BlockState movedState, Direction direction, boolean extending, boolean source,
			float progressO, float progress) {
		static final StreamCodec<RegistryFriendlyByteBuf, Entry> CODEC = StreamCodec.ofMember(
				(entry, buf) -> {
					buf.writeBlockPos(entry.pos);
					buf.writeVarInt(Block.getId(entry.movedState));
					buf.writeEnum(entry.direction);
					buf.writeBoolean(entry.extending);
					buf.writeBoolean(entry.source);
					buf.writeFloat(entry.progressO);
					buf.writeFloat(entry.progress);
				},
				buf -> new Entry(buf.readBlockPos(), Block.stateById(buf.readVarInt()), buf.readEnum(Direction.class),
						buf.readBoolean(), buf.readBoolean(), buf.readFloat(), buf.readFloat()));
	}

	public static final StreamCodec<RegistryFriendlyByteBuf, MovingPistonsPayload> CODEC =
			Entry.CODEC.apply(ByteBufCodecs.list(MAX_PISTONS))
					.map(MovingPistonsPayload::new, MovingPistonsPayload::pistons);

	@Override
	public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
		return TYPE;
	}
}
