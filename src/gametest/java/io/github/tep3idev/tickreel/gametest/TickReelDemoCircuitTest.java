package io.github.tep3idev.tickreel.gametest;

import static io.github.tep3idev.tickreel.gametest.GameTestSupport.gameTime;
import static io.github.tep3idev.tickreel.gametest.GameTestSupport.rewound;
import static io.github.tep3idev.tickreel.gametest.GameTestSupport.stepOne;
import static io.github.tep3idev.tickreel.gametest.GameTestSupport.tick;
import static io.github.tep3idev.tickreel.gametest.GameTestSupport.tip;
import static io.github.tep3idev.tickreel.gametest.GameTestSupport.traceOne;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import io.github.tep3idev.tickreel.history.ScheduleSnapshot;

/**
 * デモ回路（{@link DemoCircuits} のピストンドア）の確認（./gradlew runClientGameTest）。
 * 回路ごとに: 通常の進行で開閉を 3 往復して毎回同じ状態になること、停止して 1 tick ずつ開→閉を計算した各 tick の写しが、
 * 巻き戻し・なぞる再生・途中の tick からの分岐と計算し直しのどれでも一致することを確かめる。
 * 開閉の各 tick の変化の数と予約の残りもログに出す（README の撮影で、どの tick を使うかを選ぶため）。
 * 結果は "[tickreel-demo]" で始まる行。失敗したら例外で止める。
 */
public class TickReelDemoCircuitTest implements FabricClientGameTest {
	private static final GameTestSupport T = new GameTestSupport("[tickreel-demo] ");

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

			BlockPos origin2 = base.offset(0, 0, 8);
			look(server, origin2, 1.0, 4.0, -7.0, 0, 28);
			DemoCircuits.Door door2 = DemoCircuits.buildDoor2x2(context, server, origin2);
			verifyDoor(context, server, "door2x2", door2);

			BlockPos origin3 = base.offset(0, 0, 32);
			look(server, origin3, 0.5, 6.0, -9.0, 0, 14);
			DemoCircuits.Door door3 = DemoCircuits.buildDoor3x3(context, server, origin3);
			verifyDoor(context, server, "door3x3", door3);
			// 裏側の仕組み（斜め後ろの上から）
			look(server, origin3, 10.5, 11.0, 15.5, 144, 32);
			context.waitTicks(10);
			shot(context, "door3x3_back");

			T.log("ALL CHECKS PASSED");
		}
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

	private void verifyDoor(ClientGameTestContext context, TestServerContext server, String name, DemoCircuits.Door door) {
		T.check(name + ": closed after building", server.computeOnServer(s -> door.isClosed(s.overworld())));
		context.waitTicks(10);
		shot(context, name + "_closed");
		roundTrips(context, server, name, door);
		replay(context, server, name, door);
	}

	/** 通常の進行で 3 往復。上限の tick で開ききる・閉じきることと、状態が毎回同じこと（ブロックの置き去りが無い）。 */
	private void roundTrips(ClientGameTestContext context, TestServerContext server, String name, DemoCircuits.Door door) {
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
			if (i == open) {
				T.check(name + ": open at tick " + i, server.computeOnServer(s -> door.isOpen(s.overworld())));
			}
		}
		T.check(name + ": closed at tick " + end, server.computeOnServer(s -> door.isClosed(s.overworld())));
		T.assertSame(name + ": closed state after a cycle equals the start", sig.get(0), sig.get(end));
		int openPick = report(name + " open", sig, 0, open);
		int closePick = report(name + " close", sig, open, end);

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

		// 開く途中・閉じる途中の tick から分岐して、最後まで計算し直す。開く側は後半（3x3 は P1 を引き直している途中）からも
		branch(context, server, name, door, sig, openPick);
		branch(context, server, name, door, sig, lastMoving(sig, 0, open));
		branch(context, server, name, door, sig, closePick);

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

	/** from より後で to までの、ブロックが動いている最後の tick。 */
	private static int lastMoving(List<List<String>> sig, int from, int to) {
		for (int i = to; i > from; i--) {
			if (sig.get(i).stream().anyMatch(s -> s.contains("moving_piston"))) {
				return i;
			}
		}
		throw new AssertionError("no moving block between tick " + from + " and " + to);
	}

	/**
	 * from（レバーを操作する前）から to までの各 tick の、前の tick から変わった行の数と予約の残りの数をログに出し、
	 * いちばん動きの多い tick（動いているブロックがある中で、変化 + 予約が最大）を返す。
	 */
	private static int report(String phase, List<List<String>> sig, int from, int to) {
		int pick = from + 1;
		int best = -1;
		for (int i = from + 1; i <= to; i++) {
			List<String> added = new ArrayList<>(sig.get(i));
			added.removeAll(sig.get(i - 1));
			long scheduled = sig.get(i).stream().filter(s -> s.startsWith("tick ")).count();
			long moving = sig.get(i).stream().filter(s -> s.contains("moving_piston")).count();
			if (!added.isEmpty() || scheduled > 0) {
				T.log(phase + ": tick " + (i - from) + " after the lever: changed=" + added.size() + " moving=" + moving
						+ " scheduled=" + scheduled);
			}
			int score = (int) (added.size() + scheduled);
			if (moving > 0 && score > best) {
				best = score;
				pick = i;
			}
		}
		T.log(phase + ": representative tick = " + (pick - from) + " after the lever");
		return pick;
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
