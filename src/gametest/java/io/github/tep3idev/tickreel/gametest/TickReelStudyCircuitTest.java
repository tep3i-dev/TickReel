package io.github.tep3idev.tickreel.gametest;

import static io.github.tep3idev.tickreel.gametest.GameTestSupport.gameTime;
import static io.github.tep3idev.tickreel.gametest.GameTestSupport.rewound;
import static io.github.tep3idev.tickreel.gametest.GameTestSupport.stepOne;
import static io.github.tep3idev.tickreel.gametest.GameTestSupport.tick;
import static io.github.tep3idev.tickreel.gametest.GameTestSupport.tip;
import static io.github.tep3idev.tickreel.gametest.GameTestSupport.traceOne;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;

import io.github.tep3idev.tickreel.EventText;
import io.github.tep3idev.tickreel.history.ScheduleSnapshot;
import io.github.tep3idev.tickreel.history.ScheduledEntry;
import io.github.tep3idev.tickreel.history.TickEvent;
import io.github.tep3idev.tickreel.history.TickView;

/**
 * 解説の題材の回路（{@link StudyCircuits}）の確認（./gradlew runClientGameTest）。
 * 通常の進行で開閉を 3 往復して毎回同じ状態になること、停止して 1 tick ずつ開→閉を計算した各 tick の写しが、
 * 巻き戻し・なぞる再生・途中の tick からの分岐と計算し直しのどれでも一致すること、原点を変えても開閉できることを確かめる。
 * 1 tick ずつ進める間の出来事（予約 tick の実行・ピストンのブロックイベントと原因・届いたブロック・予約の残り）は
 * "[tickreel-study] timeline" で始まる行に出す（docs/study/smallest-3x3-ticks.md の記録の元）。失敗したら例外で止める。
 */
public class TickReelStudyCircuitTest implements FabricClientGameTest {
	private static final GameTestSupport T = new GameTestSupport("[tickreel-study] ");

	@Override
	public void runTest(ClientGameTestContext context) {
		try (TestSingleplayerContext world = context.worldBuilder().create()) {
			TestServerContext server = world.getServer();
			server.runCommand("difficulty peaceful");
			server.runCommand("gamerule advance_time false");
			server.runCommand("gamerule advance_weather false");
			context.waitTicks(20);
			server.runOnServer(s -> s.getPlayerList()
					.op(new net.minecraft.server.players.NameAndId(s.getPlayerList().getPlayers().get(0).getGameProfile())));
			context.waitTicks(5);
			server.runCommand("gamemode spectator @p");
			server.runCommand("treel config radius 4");
			server.runCommand("treel config history 600");
			context.waitTicks(3);
			BlockPos base = server.computeOnServer(s -> s.getPlayerList().getPlayers().get(0).blockPosition());

			BlockPos origin = base.offset(0, 0, 8);
			lookFront(server, origin);
			DemoCircuits.Door door = StudyCircuits.buildSacred3x3(context, server, origin);
			String name = "sacred3x3";
			T.check(name + ": closed after building", server.computeOnServer(s -> door.isClosed(s.overworld())));
			context.waitTicks(10);
			shot(context, name + "_closed");
			roundTrips(context, server, name, door);
			// 図と同じ裏（南）からの見た目
			lookBack(server, origin);
			context.waitTicks(10);
			shot(context, name + "_closed_back");
			lookFront(server, origin);
			context.waitTicks(10);
			replay(context, server, name, door);
			otherOrigins(context, server, base);

			T.log("ALL CHECKS PASSED");
		}
	}

	private static void lookFront(TestServerContext server, BlockPos origin) {
		look(server, origin, 3.5, 2.4, -8.5, 0, 0);
	}

	private static void lookBack(TestServerContext server, BlockPos origin) {
		look(server, origin, 3.5, 2.4, 9.5, 180, 0);
	}

	/** 撮影と記録の中心になる位置（原点からの相対）へプレイヤーを移す。 */
	private static void look(TestServerContext server, BlockPos origin, double x, double y, double z, int yaw, int pitch) {
		server.runCommand(String.format(Locale.ROOT, "tp @p %.1f %.1f %.1f %d %d",
				origin.getX() + x, origin.getY() + y, origin.getZ() + z, yaw, pitch));
	}

	/** 形を目で確かめるための撮影。コマンドの返事（チャット）を消してから撮る。 */
	private static void shot(ClientGameTestContext context, String name) {
		context.runOnClient(mc -> mc.gui.hud.getChat().clearMessages(false));
		context.waitTicks(2);
		context.takeScreenshot(name);
	}

	/** 通常の進行で 3 往復。上限の tick で開ききる・閉じきることと、状態が毎回同じこと（ブロックの置き去りが無い）。 */
	private void roundTrips(ClientGameTestContext context, TestServerContext server, String name, DemoCircuits.Door door) {
		context.waitTicks(20);
		List<String> closed = signature(server, door);
		List<String> open = null;
		for (int i = 1; i <= 3; i++) {
			DemoCircuits.pullLever(server, door);
			context.waitTicks(door.openTicks());
			T.check(name + ": round " + i + " open within " + door.openTicks() + " ticks",
					server.computeOnServer(s -> door.isOpen(s.overworld())));
			context.waitTicks(20);
			if (open == null) {
				open = signature(server, door);
				shot(context, name + "_open");
				lookBack(server, door.origin());
				context.waitTicks(10);
				shot(context, name + "_open_back");
				lookFront(server, door.origin());
				context.waitTicks(10);
			} else {
				T.assertSame(name + ": round " + i + " open state equals round 1", open, signature(server, door));
			}
			DemoCircuits.pullLever(server, door);
			context.waitTicks(door.closeTicks());
			T.check(name + ": round " + i + " closed within " + door.closeTicks() + " ticks",
					server.computeOnServer(s -> door.isClosed(s.overworld())));
			context.waitTicks(20);
			T.assertSame(name + ": round " + i + " closed state equals the first", closed, signature(server, door));
		}
	}

	/** 停止して開→閉を 1 tick ずつ計算し、巻き戻し・なぞる再生・分岐して計算し直しで各 tick が一致すること。 */
	private void replay(ClientGameTestContext context, TestServerContext server, String name, DemoCircuits.Door door) {
		server.runCommand("treel freeze");
		context.waitTicks(5);
		T.check(name + ": frozen", server.computeOnServer(s -> s.tickRateManager().isFrozen()));
		int open = door.openTicks();
		int end = open + door.closeTicks();
		long start = tick(server);

		// sig.get(i) = 開き始めから i tick 目。レバーの操作は停止中の編集で、次の tick の記録に含まれる
		List<List<String>> sig = new ArrayList<>();
		sig.add(signature(server, door));
		for (int i = 1; i <= end; i++) {
			if (i == 1 || i == open + 1) {
				DemoCircuits.pullLever(server, door);
				context.waitTicks(2);
			}
			stepOne(context, server);
			sig.add(signature(server, door));
			timeline(server, door, i <= open ? "open " + i : "close " + (i - open));
			if (i == open) {
				T.check(name + ": open at tick " + i, server.computeOnServer(s -> door.isOpen(s.overworld())));
			}
		}
		T.check(name + ": closed at tick " + end, server.computeOnServer(s -> door.isClosed(s.overworld())));
		T.assertSame(name + ": closed state after a cycle equals the start", sig.get(0), sig.get(end));

		for (int i = end - 1; i >= 0; i--) {
			server.runCommand("treel back");
			context.waitTicks(3);
			T.assertSameQuiet(name + ": back -> tick " + i, sig.get(i), signature(server, door));
		}
		T.check(name + ": rewound all " + end + " ticks", rewound(server) == end && tick(server) == start);
		long gameTime = gameTime(server);
		for (int i = 1; i <= end; i++) {
			traceOne(context, server);
			T.assertSameQuiet(name + ": trace -> tick " + i, sig.get(i), signature(server, door));
		}
		T.check(name + ": traced to the tip without running ticks", rewound(server) == 0 && gameTime(server) == gameTime);

		// 分岐点: 開く途中のブロックを手放す tick（16）とピストンを引き直している tick（30）、閉じる途中（18）
		branch(context, server, name, door, sig, 16);
		branch(context, server, name, door, sig, 30);
		branch(context, server, name, door, sig, open + 18);

		server.runCommand("treel freeze"); // 再開
		context.waitTicks(10);
		T.check(name + ": closed after resuming", server.computeOnServer(s -> door.isClosed(s.overworld())));
	}

	/** from tick 目まで戻して分岐し（未来の記録を捨てる）、最後まで実際に計算し直して、各 tick が元と一致すること。 */
	private void branch(ClientGameTestContext context, TestServerContext server, String name, DemoCircuits.Door door,
			List<List<String>> sig, int from) {
		int end = sig.size() - 1;
		server.runCommand("treel back " + (end - from));
		context.waitTicks(5);
		T.assertSame(name + ": back to tick " + from + " before branching", sig.get(from), signature(server, door));
		server.runCommand("treel branch");
		context.waitTicks(3);
		T.check(name + ": branch at tick " + from + " discarded the future",
				rewound(server) == 0 && tip(server) == tick(server));
		long gameTime = gameTime(server);
		for (int i = from + 1; i <= end; i++) {
			if (i == door.openTicks() + 1) {
				DemoCircuits.pullLever(server, door);
				context.waitTicks(2);
			}
			stepOne(context, server);
			T.assertSameQuiet(name + ": recomputed from tick " + from + " -> tick " + i, sig.get(i), signature(server, door));
		}
		T.check(name + ": recomputed " + (end - from) + " ticks from tick " + from + " and every tick matched",
				gameTime(server) == gameTime + (end - from));
	}

	/** 原点（チャンク内の位置と高さ）を変えて建てても 2 往復できること。 */
	private void otherOrigins(ClientGameTestContext context, TestServerContext server, BlockPos base) {
		BlockPos[] origins = {base.offset(21, 0, 8), base.offset(-26, 0, 13), base.offset(3, 17, 30)};
		for (BlockPos origin : origins) {
			lookFront(server, origin);
			DemoCircuits.Door door = StudyCircuits.buildSacred3x3(context, server, origin);
			String name = "origin " + origin.subtract(base).toShortString();
			boolean ok = server.computeOnServer(s -> door.isClosed(s.overworld()));
			for (int i = 0; i < 2; i++) {
				DemoCircuits.pullLever(server, door);
				context.waitTicks(door.openTicks() + 10);
				ok &= server.computeOnServer(s -> door.isOpen(s.overworld()));
				DemoCircuits.pullLever(server, door);
				context.waitTicks(door.closeTicks() + 10);
				ok &= server.computeOnServer(s -> door.isClosed(s.overworld()));
			}
			T.check(name + ": opens and closes twice", ok);
		}
	}

	/** いま見ている tick の出来事を 1 行ずつ出す（`/treel events` と同じ記録）。 */
	private static void timeline(TestServerContext server, DemoCircuits.Door door, String label) {
		BlockPos o = door.origin();
		List<String> out = server.computeOnServer(s -> {
			ServerLevel level = s.overworld();
			TickView view = GameTestSupport.recorder().view(level);
			List<TickEvent> events = view.events();
			Set<String> lines = new LinkedHashSet<>();
			for (TickEvent e : events) {
				BlockPos p = BlockPos.of(e.pos());
				if (e.kind() == TickEvent.Kind.SCHEDULED_BLOCK) {
					lines.add("tick " + at(o, p) + " " + BuiltInRegistries.BLOCK.byId(e.a()).getDescriptionId()
							.replace("block.minecraft.", "") + onOff(level.getBlockState(p)) + (e.changed() ? "" : " nochange"));
				} else if (e.kind() == TickEvent.Kind.BLOCK_EVENT_RUN) {
					int type = TickEvent.blockEventType(e.b());
					lines.add("run " + at(o, p) + " type=" + type + " changed=" + e.changed()
							+ " by " + cause(events, e.pos(), o) + (type == 0 && e.changed() ? power(level, p) : ""));
				} else if (e.kind() == TickEvent.Kind.BLOCK_EVENT_QUEUED && !runsInSameTick(events, e)) {
					lines.add("queued " + at(o, p) + " type=" + TickEvent.blockEventType(e.b()) + " by " + cause(events, e.pos(), o));
				} else if (e.kind() == TickEvent.Kind.BLOCK && Block.stateById(e.a()).is(Blocks.MOVING_PISTON)) {
					BlockState after = Block.stateById(e.b());
					lines.add("arrive " + at(o, p) + " " + after.getBlock().getDescriptionId().replace("block.minecraft.", ""));
				}
			}
			StringBuilder remain = new StringBuilder("remain");
			for (ScheduledEntry entry : view.schedules()) {
				remain.append(' ').append(at(o, BlockPos.of(entry.pos()))).append('+').append(entry.remaining());
			}
			lines.add(remain.toString());
			lines.add("doorway open=" + door.isOpen(level) + " closed=" + door.isClosed(level));
			return new ArrayList<>(lines);
		});
		out.forEach(x -> T.log("timeline " + label + ": " + x));
	}

	/** 動力で切り替わるブロックの、tick の終わりの時点の状態。 */
	private static String onOff(BlockState state) {
		for (BooleanProperty property : List.of(BlockStateProperties.POWERED, BlockStateProperties.LIT)) {
			if (state.hasProperty(property)) {
				return state.getValue(property) ? " on" : " off";
			}
		}
		return "";
	}

	private static String at(BlockPos origin, BlockPos p) {
		BlockPos r = p.subtract(origin);
		return "(" + r.getX() + "," + r.getY() + (r.getZ() == 0 ? "" : ",z" + r.getZ()) + ")";
	}

	private static boolean runsInSameTick(List<TickEvent> events, TickEvent queued) {
		return events.stream().anyMatch(e -> e.kind() == TickEvent.Kind.BLOCK_EVENT_RUN && e.seq() > queued.seq()
				&& e.pos() == queued.pos() && e.b() == queued.b());
	}

	/** そのピストンのブロックイベントを積んだ出来事の、原因の鎖（根まで）。同じ tick に積まれていなければ "earlier"。 */
	private static String cause(List<TickEvent> events, long pos, BlockPos o) {
		for (TickEvent q : events) {
			if (q.kind() == TickEvent.Kind.BLOCK_EVENT_QUEUED && q.pos() == pos) {
				StringBuilder sb = new StringBuilder();
				for (int i = q.parent(); i >= 0; i = events.get(i).parent()) {
					TickEvent c = events.get(i);
					sb.append(c.kind()).append(at(o, BlockPos.of(c.pos())));
					if (c.hasOrigin()) {
						sb.append("from").append(at(o, BlockPos.of(EventText.originPos(c))));
					}
					sb.append('<');
				}
				return sb.toString();
			}
		}
		return "earlier";
	}

	/** tick の終わりの時点の、ピストンへの通電（direct = 自分の位置、qc = 1 つ上の位置が受けている）。 */
	private static String power(ServerLevel level, BlockPos p) {
		BlockState state = level.getBlockState(p);
		Direction facing = state.hasProperty(BlockStateProperties.FACING) ? state.getValue(BlockStateProperties.FACING) : null;
		StringBuilder sb = new StringBuilder(" power[");
		for (Direction d : Direction.values()) {
			if (d != facing && level.hasSignal(p.relative(d), d)) {
				sb.append("direct:").append(d).append(' ');
			}
			if (d != Direction.DOWN && level.hasSignal(p.above().relative(d), d)) {
				sb.append("qc:").append(d).append(' ');
			}
		}
		return sb.append(']').toString();
	}

	/** 回路の範囲のブロックの状態・ブロックエンティティの NBT・予約された tick（残り時間）の写し。 */
	private static List<String> signature(TestServerContext server, DemoCircuits.Door door) {
		BlockPos min = door.min();
		BlockPos max = door.max();
		BlockPos origin = door.origin();
		return server.computeOnServer(s -> {
			ServerLevel level = s.overworld();
			List<String> out = new ArrayList<>();
			for (BlockPos p : BlockPos.betweenClosed(min, max)) {
				BlockState state = level.getBlockState(p);
				if (state.isAir()) {
					continue;
				}
				StringBuilder sb = new StringBuilder(p.toShortString()).append(' ').append(state);
				BlockEntity be = level.getBlockEntity(p);
				if (be != null) {
					sb.append(' ').append(be.saveWithoutMetadata(level.registryAccess()));
				}
				out.add(sb.toString());
			}
			LongOpenHashSet chunks = new LongOpenHashSet();
			int cx0 = origin.getX() >> 4;
			int cz0 = origin.getZ() >> 4;
			for (int dx = -2; dx <= 2; dx++) {
				for (int dz = -2; dz <= 2; dz++) {
					chunks.add(ChunkPos.pack(cx0 + dx, cz0 + dz));
				}
			}
			ScheduleSnapshot snap = ScheduleSnapshot.take(level, chunks, null);
			long now = level.getGameTime();
			snap.blocks().forEach(t -> out.add("tick block " + t.type() + " " + t.pos().toShortString()
					+ " in " + (t.triggerTick() - now) + " prio " + t.priority()));
			snap.fluids().forEach(t -> out.add("tick fluid " + t.type() + " " + t.pos().toShortString()
					+ " in " + (t.triggerTick() - now) + " prio " + t.priority()));
			out.sort(null);
			return out;
		});
	}
}
