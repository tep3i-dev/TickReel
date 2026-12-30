package io.github.tep3idev.tickreel.gametest;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeverBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import io.github.tep3idev.tickreel.history.ScheduleSnapshot;
import io.github.tep3idev.tickreel.history.StepRecorder;

/**
 * ランダムティックで変わるブロック（小麦・耕地）とレッドストーン回路を一緒に置いた場面の往復の確認
 * （./gradlew runClientGameTest）。random_tick_speed を 3000 にして、短い tick 数でも確実に小麦が育つようにする。
 * 35 tick 実際に計算して毎 tick の写しを取り、一番古い位置まで戻して 1 tick ずつなぞって先端へ進めた各 tick の写しが
 * 最初の計算と一致すること、もう一度戻してなぞっても（2 往復目）、まとめてシークしても一致することを確かめる。
 * 停止中は tick が回らないので、なぞっている間はランダムティックは起きない（記録された変化だけが当たる）。
 * 結果は "[tickreel-randomtick]" で始まる行。失敗したら例外で止める。
 */
public class TickReelRandomTickTest implements FabricClientGameTest {
	private static final String TAG = "[tickreel-randomtick] ";
	private static final int TICKS = 35;

	private BlockPos origin;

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

			build(server);
			context.waitTicks(30);
			server.runCommand("treel config radius 4");
			server.runCommand("treel config history 600");
			context.waitTicks(3);
			server.runCommand("gamerule random_tick_speed 3000");

			// ---- 停止して、レバーを引き、35 tick 実際に計算する。毎 tick 写しを取る ----
			server.runCommand("treel freeze");
			context.waitTicks(5);
			check("frozen", server.computeOnServer(s -> s.tickRateManager().isFrozen()));
			long tickAtFreeze = tick(server);
			List<List<String>> sig = new ArrayList<>();
			sig.add(signature(server));
			server.runOnServer(s -> {
				ServerLevel level = s.overworld();
				BlockPos lever = origin.above();
				((LeverBlock) Blocks.LEVER).pull(level.getBlockState(lever), level, lever, null);
			});
			context.waitTicks(2);
			for (int i = 1; i <= TICKS; i++) {
				stepOne(context, server);
				sig.add(signature(server));
			}
			check("tick == freeze + " + TICKS, tick(server) == tickAtFreeze + TICKS && tip(server) == tick(server));

			int circuitChanged = 0;
			int randomChanged = 0;
			for (int i = 1; i < sig.size(); i++) {
				if (!circuit(sig.get(i)).equals(circuit(sig.get(i - 1)))) {
					circuitChanged++;
				}
				if (!random(sig.get(i)).equals(random(sig.get(i - 1)))) {
					randomChanged++;
				}
			}
			System.out.println(TAG + "ticks with circuit changes: " + circuitChanged + ", with random tick changes: " + randomChanged
					+ " of " + TICKS);
			check("circuit actually changed", circuitChanged >= 6);
			check("random ticks actually changed blocks (>= 3 ticks)", randomChanged >= 3);
			check("wheat grew between tick 0 and the tip", !random(sig.get(0)).equals(random(sig.get(TICKS))));
			System.out.println(TAG + "wheat at tick 0: " + random(sig.get(0)));
			System.out.println(TAG + "wheat at the tip: " + random(sig.get(TICKS)));

			// ---- 2 往復: 一番古い位置まで戻して、1 tick ずつなぞって先端へ。各 tick の写しが最初の計算と一致する ----
			for (int round = 1; round <= 2; round++) {
				server.runCommand("treel back " + TICKS);
				context.waitTicks(4);
				assertSame("round " + round + ": back -> tick 0", sig.get(0), signature(server));
				check("round " + round + ": rewound " + TICKS, rewound(server) == TICKS);
				long gameTime = gameTime(server);
				for (int i = 1; i <= TICKS; i++) {
					traceOne(context, server);
					assertSame("round " + round + ": trace -> tick " + i, sig.get(i), signature(server));
				}
				check("round " + round + ": gameTime unchanged while tracing", gameTime(server) == gameTime);
				check("round " + round + ": at the tip", rewound(server) == 0 && tick(server) == tip(server));
				assertSame("round " + round + ": the tip equals the computed world", sig.get(TICKS), signature(server));
				assertClientMatches("round " + round + ": client at the tip", context, server);
			}

			// ---- まとめて戻す・まとめてなぞる（1 回の要求）でも同じ ----
			server.runCommand("treel back 20");
			context.waitTicks(4);
			assertSame("back 20 -> tick 15", sig.get(15), signature(server));
			server.runCommand("treel step 20");
			context.waitTicks(5);
			check("traced to the tip in one request", rewound(server) == 0);
			assertSame("one request trace -> the tip", sig.get(TICKS), signature(server));

			server.runCommand("gamerule random_tick_speed 3");
			System.out.println(TAG + "ALL CHECKS PASSED");
		}
	}

	// ---- helpers ----

	private static StepRecorder recorder() {
		StepRecorder recorder = StepRecorder.current();
		if (recorder == null) {
			throw new AssertionError("recorder is not installed");
		}
		return recorder;
	}

	private static <T> T onRecorder(TestServerContext server, Function<StepRecorder, T> fn) {
		return server.computeOnServer(s -> fn.apply(recorder()));
	}

	private static long tick(TestServerContext server) {
		return onRecorder(server, StepRecorder::tick);
	}

	private static long tip(TestServerContext server) {
		return onRecorder(server, StepRecorder::tip);
	}

	private static int rewound(TestServerContext server) {
		return onRecorder(server, StepRecorder::rewoundTicks);
	}

	private static long gameTime(TestServerContext server) {
		return server.computeOnServer(s -> s.overworld().getGameTime());
	}

	private static void check(String name, boolean ok) {
		System.out.println(TAG + (ok ? "OK   " : "FAIL ") + name);
		if (!ok) {
			throw new AssertionError("check failed: " + name);
		}
	}

	private static void assertSame(String name, List<String> expected, List<String> actual) {
		if (expected.equals(actual)) {
			System.out.println(TAG + "OK   " + name + " (" + expected.size() + " entries)");
			return;
		}
		List<String> missing = new ArrayList<>(expected);
		missing.removeAll(actual);
		List<String> extra = new ArrayList<>(actual);
		extra.removeAll(expected);
		System.out.println(TAG + "FAIL " + name);
		missing.forEach(s -> System.out.println(TAG + "  expected only: " + s));
		extra.forEach(s -> System.out.println(TAG + "  actual only:   " + s));
		throw new AssertionError("state mismatch: " + name);
	}

	/** ランダムティックで変わるブロック（小麦・耕地）の行だけ。 */
	private static List<String> random(List<String> signature) {
		return signature.stream().filter(s -> s.contains("wheat") || s.contains("farmland")).toList();
	}

	/** 回路のブロックの行（ランダムティックのブロック以外）。 */
	private static List<String> circuit(List<String> signature) {
		return signature.stream().filter(s -> !s.contains("wheat") && !s.contains("farmland")).toList();
	}

	/** 回路（TickReelPlaybackTest と同じ）に、耕地 + 小麦と水を足す。 */
	private void build(TestServerContext server) {
		BlockPos base = server.computeOnServer(s -> s.getPlayerList().getPlayers().get(0).blockPosition());
		origin = new BlockPos(base.getX() + 4, base.getY(), base.getZ() + 4);
		int x = origin.getX();
		int y = origin.getY();
		int z = origin.getZ();
		server.runCommand(String.format("fill %d %d %d %d %d %d stone", x - 3, y - 1, z - 3, x + 11, y - 1, z + 7));
		server.runCommand(String.format("fill %d %d %d %d %d %d air", x - 3, y, z - 3, x + 11, y + 6, z + 7));
		server.runCommand(String.format("setblock %d %d %d stone", x, y, z));
		server.runCommand(String.format("setblock %d %d %d lever[face=floor,facing=east,powered=false]", x, y + 1, z));
		server.runCommand(String.format("setblock %d %d %d repeater[facing=west,delay=1]", x + 1, y, z));
		server.runCommand(String.format("setblock %d %d %d repeater[facing=west,delay=2]", x + 2, y, z));
		server.runCommand(String.format("setblock %d %d %d repeater[facing=west,delay=1]", x + 3, y, z));
		server.runCommand(String.format("setblock %d %d %d redstone_lamp", x + 4, y, z));
		server.runCommand(String.format("setblock %d %d %d repeater[facing=north,delay=1]", x, y, z + 1));
		server.runCommand(String.format("setblock %d %d %d repeater[facing=north,delay=1]", x, y, z + 2));
		server.runCommand(String.format("setblock %d %d %d sticky_piston[facing=up]", x, y, z + 3));
		server.runCommand(String.format("setblock %d %d %d stone", x, y + 1, z + 3));
		// 耕地 3 x 4（x+8..x+10, z+3..z+6）に小麦。真ん中の 1 つは水（耕地が乾いて土に戻るのも、ランダムティックの変化）
		server.runCommand(String.format("fill %d %d %d %d %d %d farmland", x + 8, y - 1, z + 3, x + 10, y - 1, z + 6));
		server.runCommand(String.format("fill %d %d %d %d %d %d wheat[age=0]", x + 8, y, z + 3, x + 10, y, z + 6));
		server.runCommand(String.format("setblock %d %d %d water", x + 9, y - 1, z + 5));
		server.runCommand(String.format("setblock %d %d %d air", x + 9, y, z + 5));
		System.out.println(TAG + "built circuit and crops at " + origin);
	}

	/** 1 tick 実際に進めて、進み終わるまで待つ。 */
	private static void stepOne(ClientGameTestContext context, TestServerContext server) {
		long t0 = gameTime(server);
		long tick0 = tick(server);
		server.runCommand("treel step");
		for (int i = 0; i < 60; i++) {
			context.waitTick();
			if (gameTime(server) > t0) {
				break;
			}
		}
		context.waitTicks(2);
		long t1 = gameTime(server);
		if (t1 != t0 + 1 || tick(server) != tick0 + 1) {
			throw new AssertionError("real step moved gameTime by " + (t1 - t0) + " and tick by " + (tick(server) - tick0));
		}
	}

	/** 1 tick なぞって進む（tick は回らない: gameTime が変わらず、論理 tick だけ 1 進む）。 */
	private static void traceOne(ClientGameTestContext context, TestServerContext server) {
		long t0 = gameTime(server);
		long tick0 = tick(server);
		server.runCommand("treel step");
		context.waitTicks(3);
		if (gameTime(server) != t0 || tick(server) != tick0 + 1) {
			throw new AssertionError("trace step moved gameTime by " + (gameTime(server) - t0) + " and tick by " + (tick(server) - tick0));
		}
	}

	/** ブロックの状態・ブロックエンティティの NBT・予約された tick（残り時間）の写し。 */
	private List<String> signature(TestServerContext server) {
		return server.computeOnServer(s -> {
			ServerLevel level = s.overworld();
			List<String> out = new ArrayList<>();
			BlockPos min = origin.offset(-2, -1, -2);
			BlockPos max = origin.offset(10, 4, 6);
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

	/** クライアント側の世界のブロックが、サーバー側と一致していること。 */
	private void assertClientMatches(String name, ClientGameTestContext context, TestServerContext server) {
		context.waitTicks(5);
		List<String> mismatches = new ArrayList<>();
		BlockPos min = origin.offset(-2, -1, -2);
		BlockPos max = origin.offset(10, 4, 6);
		for (BlockPos p : BlockPos.betweenClosed(min, max)) {
			BlockPos pos = p.immutable();
			BlockState serverState = server.computeOnServer(s -> s.overworld().getBlockState(pos));
			BlockState clientState = context.computeOnClient(mc -> mc.level.getBlockState(pos));
			if (serverState != clientState) {
				mismatches.add(pos.toShortString() + " server=" + serverState + " client=" + clientState);
			}
		}
		mismatches.forEach(m -> System.out.println(TAG + "  " + m));
		check(name + ": client matches server (" + mismatches.size() + " mismatches)", mismatches.isEmpty());
	}
}
