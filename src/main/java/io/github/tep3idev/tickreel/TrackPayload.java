package io.github.tep3idev.tickreel;

import java.util.Arrays;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

import io.github.tep3idev.tickreel.history.TrackMarks;

/**
 * サーバー → クライアント（段 6）。トラックの点のための、frame ごとの小さな要約。
 * ticks[i] の tick（その frame を適用した後の論理 tick）に、marks[i]（{@link TrackMarks} のビット）の印がある。
 * 印の無い frame は載せない（疎な並び）。tick は昇順で、同じ tick の印は 1 つにまとめてある。
 * 送るのは停止中だけで、記録が変わったときに間引いて送る（進行中は送らない）。
 * 長い記録（4096 frame を超える）は、新しい側の 4096 frame ぶんだけ。
 * ネットワークには、先頭の tick と以降の差分（VarLong）、印（1 バイト）で載せる。
 */
public record TrackPayload(long[] ticks, int[] marks) implements CustomPacketPayload {
	public static final CustomPacketPayload.Type<TrackPayload> TYPE =
			new CustomPacketPayload.Type<>(TickReel.id("track"));

	/** 載せる frame の上限（新しい側から数える）。 */
	public static final int MAX_FRAMES = 4096;

	public static final StreamCodec<RegistryFriendlyByteBuf, TrackPayload> CODEC = StreamCodec.ofMember(
			(payload, buf) -> {
				buf.writeVarInt(payload.ticks.length);
				long previous = 0;
				for (int i = 0; i < payload.ticks.length; i++) {
					buf.writeVarLong(payload.ticks[i] - previous);
					previous = payload.ticks[i];
					buf.writeByte(payload.marks[i]);
				}
			},
			buf -> {
				int count = buf.readVarInt();
				if (count < 0 || count > MAX_FRAMES) {
					throw new IllegalArgumentException("too many track marks: " + count);
				}
				long[] ticks = new long[count];
				int[] marks = new int[count];
				long previous = 0;
				for (int i = 0; i < count; i++) {
					previous += buf.readVarLong();
					ticks[i] = previous;
					marks[i] = buf.readByte();
				}
				return new TrackPayload(ticks, marks);
			});

	@Override
	public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
		return TYPE;
	}

	@Override
	public boolean equals(Object other) {
		return other instanceof TrackPayload that && Arrays.equals(ticks, that.ticks) && Arrays.equals(marks, that.marks);
	}

	@Override
	public int hashCode() {
		return 31 * Arrays.hashCode(ticks) + Arrays.hashCode(marks);
	}

	@Override
	public String toString() {
		return "TrackPayload" + Arrays.toString(ticks) + Arrays.toString(marks);
	}
}
