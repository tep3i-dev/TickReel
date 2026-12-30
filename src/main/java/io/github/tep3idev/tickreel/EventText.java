package io.github.tep3idev.tickreel;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.piston.PistonBaseBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;

import io.github.tep3idev.tickreel.history.BudEntry;
import io.github.tep3idev.tickreel.history.BudMath;
import io.github.tep3idev.tickreel.history.ScheduledEntry;
import io.github.tep3idev.tickreel.history.TickEvent;
import io.github.tep3idev.tickreel.history.TickView;

/**
 * 1 tick の中の出来事（{@link TickView}）を文章にする。`/treel events`（チャットへ順に出す）が使う。
 * 出来事は通し番号の順に 1 行ずつ。原因の出来事がある行には「←#n」をつける。
 */
public final class EventText {
	/** チャットへ出す出来事の最大件数（超えた分は件数だけ出す）。 */
	public static final int MAX_LINES = 100;

	private EventText() {
	}

	/**
	 * 近隣更新・形の更新を、チャットに並べるか。何か起きたもの（子の出来事がある・ブロックが変わった）だけ並べる
	 * （数が多いので。全部は /treel events updates）。他の出来事は全部並べる。
	 */
	public static boolean listedByDefault(TickEvent event, Set<Integer> parents) {
		return !event.kind().isUpdate() || event.changed() || parents.contains(event.seq());
	}

	private static Set<Integer> parentsOf(List<TickEvent> events) {
		Set<Integer> parents = new HashSet<>();
		for (TickEvent event : events) {
			if (event.parent() >= 0) {
				parents.add(event.parent());
			}
		}
		return parents;
	}

	/** 近隣更新・形の更新の出所の位置（BlockPos#asLong）。分からなければ {@link TickEvent#NO_ORIGIN} ではなく Long.MIN_VALUE。 */
	public static long originPos(TickEvent event) {
		if (!event.hasOrigin()) {
			return Long.MIN_VALUE;
		}
		return BlockPos.offset(event.pos(), TickEvent.originDx(event.b()), TickEvent.originDy(event.b()),
				TickEvent.originDz(event.b()));
	}

	public static List<Component> lines(TickView view) {
		List<Component> out = new ArrayList<>();
		out.add(Component.translatable("tickreel.events.header", view.tick(), view.events().size()));
		appendEvents(out, view.events());
		out.add(updateSummary(view));
		if (view.randomUnchanged() > 0) {
			out.add(Component.translatable("tickreel.events.random_unchanged", view.randomUnchanged()));
		}
		if (view.dropped() > 0) {
			out.add(Component.translatable("tickreel.events.dropped", view.dropped()));
		}
		if (!view.pending().isEmpty()) {
			out.add(Component.translatable("tickreel.events.pending", view.pending().size()));
			appendEvents(out, view.pending());
		}
		out.add(Component.translatable("tickreel.events.schedules", view.schedulesTotal()));
		int shown = 0;
		for (ScheduledEntry entry : view.schedules()) {
			if (shown++ >= 20) {
				break;
			}
			out.add(Component.translatable(entry.fluid() ? "tickreel.events.schedule_fluid" : "tickreel.events.schedule",
					entry.remaining(), pos(entry.pos()), targetName(entry.target(), entry.fluid())));
		}
		out.add(Component.translatable("tickreel.events.buds", view.buds().size()));
		for (BudEntry bud : view.buds()) {
			out.add(Component.translatable(bud.kind() == BudMath.POWERED_IDLE
					? "tickreel.events.bud_powered_idle" : "tickreel.events.bud_unpowered_active",
					pos(bud.pos()), blockName(bud.block()),
					bud.viaQc() ? Component.translatable("tickreel.events.bud_qc") : Component.empty()));
		}
		return out;
	}

	private static void appendEvents(List<Component> out, List<TickEvent> events) {
		Set<Integer> parents = parentsOf(events);
		List<TickEvent> listed = events.stream().filter(event -> listedByDefault(event, parents)).toList();
		int shown = 0;
		for (TickEvent event : listed) {
			if (shown++ >= MAX_LINES) {
				out.add(Component.translatable("tickreel.events.more", listed.size() - MAX_LINES));
				return;
			}
			out.add(line(event));
		}
	}

	/** 近隣更新・形の更新の件数の要約（並べなかったものがあるときは /treel events updates を案内する）。 */
	private static Component updateSummary(TickView view) {
		int nc = 0;
		int pp = 0;
		for (List<TickEvent> list : List.of(view.events(), view.pending())) {
			for (TickEvent event : list) {
				if (event.kind() == TickEvent.Kind.NEIGHBOR_UPDATE) {
					nc++;
				} else if (event.kind() == TickEvent.Kind.SHAPE_UPDATE) {
					pp++;
				}
			}
		}
		return Component.translatable("tickreel.events.updates", nc, pp, view.neighborQuiet(), view.shapeQuiet());
	}

	/** /treel events updates: 記録した近隣更新・形の更新を、何も起きなかったものも含めて通し番号順に並べる（100 件まで）。 */
	public static List<Component> updateLines(TickView view) {
		List<Component> out = new ArrayList<>();
		List<TickEvent> updates = new ArrayList<>();
		for (List<TickEvent> list : List.of(view.events(), view.pending())) {
			for (TickEvent event : list) {
				if (event.kind().isUpdate()) {
					updates.add(event);
				}
			}
		}
		out.add(Component.translatable("tickreel.events.updates_header", view.tick(), updates.size()));
		int shown = 0;
		for (TickEvent event : updates) {
			if (shown++ >= MAX_LINES) {
				out.add(Component.translatable("tickreel.events.more", updates.size() - MAX_LINES));
				break;
			}
			out.add(line(event));
		}
		out.add(updateSummary(view));
		return out;
	}

	/** 出来事 1 件の行。「#通し番号 種類 位置 内容（←原因）」。 */
	public static Component line(TickEvent event) {
		MutableComponent line = Component.literal("#" + event.seq() + " ");
		switch (event.kind()) {
			case BLOCK -> line.append(Component.translatable("tickreel.event.block", pos(event.pos()),
					describeChange(event.a(), event.b())));
			case SCHEDULED_BLOCK, SCHEDULED_FLUID -> line.append(Component.translatable("tickreel.event.scheduled",
					pos(event.pos()), targetName(event.a(), event.kind() == TickEvent.Kind.SCHEDULED_FLUID),
					event.b() == 0 ? Component.translatable("tickreel.event.result_stale") : result(event)));
			case RANDOM_TICK -> line.append(Component.translatable("tickreel.event.random", pos(event.pos()),
					targetName(event.a(), event.b() == 1), result(event)));
			case BLOCK_EVENT_QUEUED -> line.append(Component.translatable("tickreel.event.block_event_queued",
					pos(event.pos()), blockName(event.a()), blockEventLabel(event.a(), event.b())));
			case BLOCK_EVENT_RUN -> line.append(Component.translatable("tickreel.event.block_event_run",
					pos(event.pos()), blockName(event.a()), blockEventLabel(event.a(), event.b()), result(event)));
			case NEIGHBOR_UPDATE -> line.append(Component.translatable("tickreel.event.neighbor", pos(event.pos()),
					origin(event), blockName(event.a()), result(event)));
			case SHAPE_UPDATE -> line.append(Component.translatable("tickreel.event.shape", pos(event.pos()),
					origin(event), blockName(event.a()), result(event)));
			case PLAYER -> line.append(Component.translatable("tickreel.event.player",
					Component.translatable("tickreel.event.action." + actionKey(event.a())), pos(event.pos()),
					event.b() == 0 ? Component.empty() : blockName(event.b())));
		}
		if (event.parent() >= 0) {
			line.append(Component.translatable("tickreel.event.cause", event.parent()));
		}
		return line;
	}

	private static Component origin(TickEvent event) {
		long origin = originPos(event);
		return origin == Long.MIN_VALUE ? Component.translatable("tickreel.event.origin_unknown") : pos(origin);
	}

	private static Component result(TickEvent event) {
		return Component.translatable(event.changed() ? "tickreel.event.result_changed" : "tickreel.event.result_none");
	}

	public static String actionKey(int action) {
		return switch (action) {
			case TickEvent.PLAYER_DESTROY -> "destroy";
			case TickEvent.PLAYER_USE_BLOCK -> "use_block";
			default -> "use_item";
		};
	}

	/** ブロックイベントの種類・値。ピストンは「伸びる / 縮む / 縮む（すぐ完了）」、それ以外は数値のまま。 */
	public static Component blockEventLabel(int blockId, int packed) {
		int type = TickEvent.blockEventType(packed);
		if (BuiltInRegistries.BLOCK.byId(blockId) instanceof PistonBaseBlock && type >= 0 && type <= 2) {
			return Component.translatable("tickreel.event.piston." + type);
		}
		return Component.translatable("tickreel.event.block_event_raw", type, TickEvent.blockEventData(packed));
	}

	private static Component pos(long packed) {
		return Component.literal(BlockPos.of(packed).toShortString());
	}

	public static Component blockName(int blockId) {
		return BuiltInRegistries.BLOCK.byId(blockId).getName();
	}

	public static Component targetName(int id, boolean fluid) {
		return fluid ? Component.literal(BuiltInRegistries.FLUID.getKey(BuiltInRegistries.FLUID.byId(id)).getPath()) : blockName(id);
	}

	/** ブロックの変化の説明。ブロックが変わったときは「A → B」、同じブロックで状態だけ変わったときは「A  プロパティ: 前→後」。 */
	public static Component describeChange(int oldStateId, int newStateId) {
		BlockState before = Block.stateById(oldStateId);
		BlockState after = Block.stateById(newStateId);
		if (before.getBlock() != after.getBlock()) {
			return Component.empty().append(before.getBlock().getName()).append(" → ").append(after.getBlock().getName());
		}
		StringBuilder diff = new StringBuilder();
		for (Property<?> property : before.getProperties()) {
			appendDiff(diff, property, before, after);
		}
		return Component.empty().append(before.getBlock().getName()).append(" " + diff);
	}

	private static <T extends Comparable<T>> void appendDiff(StringBuilder diff, Property<T> property, BlockState before,
			BlockState after) {
		T a = before.getValue(property);
		T b = after.getValue(property);
		if (!a.equals(b)) {
			if (!diff.isEmpty()) {
				diff.append(", ");
			}
			diff.append(property.getName()).append(": ").append(property.getName(a)).append("→").append(property.getName(b));
		}
	}
}
