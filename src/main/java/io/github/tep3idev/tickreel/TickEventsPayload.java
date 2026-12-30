package io.github.tep3idev.tickreel;

import java.util.List;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

import io.github.tep3idev.tickreel.history.BudEntry;
import io.github.tep3idev.tickreel.history.ScheduledEntry;
import io.github.tep3idev.tickreel.history.TickEvent;
import io.github.tep3idev.tickreel.history.TickView;

/**
 * サーバー → クライアント（段 6）。カーソルの位置の tick の 1 tick 内の出来事・予約 tick の残り・BUD の一覧を、
 * 受け取ったプレイヤーのいるディメンションの範囲内のぶんだけ。停止中に、カーソルが動いたときと、計算した tick の終わりに送る
 * （進行中は送らない）。中身は {@link TickView}（出来事の意味は {@link TickEvent}）。
 * 出来事の位置・ブロックは long の BlockPos#asLong と registry の id（クライアントも同じ registry を持つ）で送る。
 */
public record TickEventsPayload(long tick, boolean live, int randomUnchanged, int neighborQuiet, int shapeQuiet, int dropped,
		int schedulesTotal, List<TickEvent> events, List<TickEvent> pending, List<ScheduledEntry> schedules,
		List<BudEntry> buds) implements CustomPacketPayload {
	public static final CustomPacketPayload.Type<TickEventsPayload> TYPE =
			new CustomPacketPayload.Type<>(TickReel.id("tick_events"));

	private static final StreamCodec<RegistryFriendlyByteBuf, TickEvent> EVENT = StreamCodec.composite(
			ByteBufCodecs.VAR_INT, TickEvent::seq,
			ByteBufCodecs.VAR_INT, event -> event.kind().id(),
			ByteBufCodecs.VAR_INT, event -> event.parent() + 1,
			ByteBufCodecs.VAR_LONG, TickEvent::pos,
			ByteBufCodecs.VAR_INT, TickEvent::a,
			ByteBufCodecs.VAR_INT, TickEvent::b,
			ByteBufCodecs.BOOL, TickEvent::changed,
			(seq, kind, parent, pos, a, b, changed) -> new TickEvent(seq, TickEvent.Kind.fromId(kind), parent - 1, pos, a, b, changed));

	private static final StreamCodec<RegistryFriendlyByteBuf, ScheduledEntry> SCHEDULED = StreamCodec.composite(
			ByteBufCodecs.VAR_LONG, ScheduledEntry::pos,
			ByteBufCodecs.VAR_INT, ScheduledEntry::target,
			ByteBufCodecs.BOOL, ScheduledEntry::fluid,
			ByteBufCodecs.VAR_INT, ScheduledEntry::remaining,
			ByteBufCodecs.VAR_INT, ScheduledEntry::priority,
			ScheduledEntry::new);

	private static final StreamCodec<RegistryFriendlyByteBuf, BudEntry> BUD = StreamCodec.composite(
			ByteBufCodecs.VAR_LONG, BudEntry::pos,
			ByteBufCodecs.VAR_INT, BudEntry::block,
			ByteBufCodecs.VAR_INT, BudEntry::kind,
			ByteBufCodecs.BOOL, BudEntry::viaQc,
			BudEntry::new);

	public static final StreamCodec<RegistryFriendlyByteBuf, TickEventsPayload> CODEC = StreamCodec.composite(
			ByteBufCodecs.VAR_LONG, TickEventsPayload::tick,
			ByteBufCodecs.BOOL, TickEventsPayload::live,
			ByteBufCodecs.VAR_INT, TickEventsPayload::randomUnchanged,
			ByteBufCodecs.VAR_INT, TickEventsPayload::neighborQuiet,
			ByteBufCodecs.VAR_INT, TickEventsPayload::shapeQuiet,
			ByteBufCodecs.VAR_INT, TickEventsPayload::dropped,
			ByteBufCodecs.VAR_INT, TickEventsPayload::schedulesTotal,
			EVENT.apply(ByteBufCodecs.list(TickView.MAX_SENT_EVENTS)), TickEventsPayload::events,
			EVENT.apply(ByteBufCodecs.list(TickView.MAX_SENT_EVENTS)), TickEventsPayload::pending,
			SCHEDULED.apply(ByteBufCodecs.list(TickView.MAX_SCHEDULES)), TickEventsPayload::schedules,
			BUD.apply(ByteBufCodecs.list(TickView.MAX_BUDS)), TickEventsPayload::buds,
			TickEventsPayload::new);

	/** view（サーバーの記録）を送る形にする。件数は上限に収める。 */
	public static TickEventsPayload of(TickView view) {
		return new TickEventsPayload(view.tick(), view.live(), view.randomUnchanged(), view.neighborQuiet(), view.shapeQuiet(),
				view.dropped(), view.schedulesTotal(),
				cap(view.events(), TickView.MAX_SENT_EVENTS), cap(view.pending(), TickView.MAX_SENT_EVENTS),
				cap(view.schedules(), TickView.MAX_SCHEDULES), cap(view.buds(), TickView.MAX_BUDS));
	}

	private static <T> List<T> cap(List<T> list, int max) {
		return list.size() <= max ? list : List.copyOf(list.subList(0, max));
	}

	@Override
	public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
		return TYPE;
	}
}
