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

import io.github.tep3idev.tickreel.StatusPayload;
import io.github.tep3idev.tickreel.client.StepClientState;
import io.github.tep3idev.tickreel.history.ScheduleSnapshot;
import io.github.tep3idev.tickreel.history.StepRecorder;

/**
 * 記録をなぞる前進・分岐（段 4）の確認（./gradlew runClientGameTest）。
 * レバー → リピーター → ランプ / ピストン、ホッパー → チェストの回路を実際に計算して各 tick の写しを取り、
 * 一番古い位置まで戻して、記録をなぞって先端まで進めた各 tick の写し（ブロック・BE の NBT・予約 tick の残り時間）が
 * 最初に実際に計算したときと一致すること、先端に着いたあとの実際の計算も一致すること、分岐・自動分岐を確かめる。
 * 最後にメモリの見積もり（件数と大まかなバイト数）をログに出す。
 * 結果は "[tickreel-playback]" で始まる行。失敗したら例外で止める。
 */
public class TickReelPlaybackTest implements FabricClientGameTest {
	private static final String TAG = "[tickreel-playback] ";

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

			// ---- 停止して、レバーを引き（停止中の編集）、35 tick 実際に計算する。毎 tick 写しを取る ----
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
			for (int i = 1; i <= 35; i++) {
				stepOne(context, server);
				sig.add(signature(server));
			}
			int changed = 0;
			for (int i = 1; i < sig.size(); i++) {
				if (!sig.get(i).equals(sig.get(i - 1))) {
					changed++;
				}
			}
			System.out.println(TAG + "distinct consecutive states: " + changed + " of 35");
			check("circuit actually changed", changed >= 10);
			check("tick == freeze + 35", tick(server) == tickAtFreeze + 35 && tip(server) == tick(server));
			check("lamp lit at tick 10", signatureHas(sig.get(10), "redstone_lamp", "lit=true"));
			check("piston extended at tick 10", signatureHas(sig.get(10), "sticky_piston", "extended=true"));

			// ---- 15 tick 戻す（未来の記録が残る）→ 分岐（未来を捨てる） ----
			server.runCommand("treel back 15");
			context.waitTicks(4);
			assertSame("back 15 -> tick 20", sig.get(20), signature(server));
			check("future records kept after rewinding", rewound(server) == 15 && tip(server) == tickAtFreeze + 35
					&& tick(server) == tickAtFreeze + 20);
			StatusPayload st = clientStatus(context);
			check("client status: tick/tip/rewound", st != null && st.tick() == tickAtFreeze + 20
					&& st.tip() == tickAtFreeze + 35 && st.rewound() == 15);
			server.runCommand("treel branch");
			context.waitTicks(3);
			check("branch discarded the future", rewound(server) == 0 && tip(server) == tick(server)
					&& tick(server) == tickAtFreeze + 20);
			assertSame("branch keeps the world as is (tick 20)", sig.get(20), signature(server));
			int recordedAfterBranch = server.computeOnServer(s -> recorder().recordedTicks());
			server.runCommand("treel branch");
			context.waitTicks(3);
			check("branch at the tip does nothing", server.computeOnServer(s -> recorder().recordedTicks()) == recordedAfterBranch);

			// ---- 一番古い位置（停止した時点）まで戻し、1 tick ずつなぞって先端へ。各 tick の写しが最初の計算と一致する ----
			server.runCommand("treel back 20");
			context.waitTicks(4);
			assertSame("back 20 -> tick 0", sig.get(0), signature(server));
			check("lever off at tick 0", signatureHas(signature(server), "lever", "powered=false"));
			long gameTime = gameTime(server);
			for (int i = 1; i <= 20; i++) {
				traceOne(context, server);
				assertSame("trace -> tick " + i, sig.get(i), signature(server));
			}
			check("gameTime unchanged while tracing", gameTime(server) == gameTime);
			check("at the tip after tracing", rewound(server) == 0 && tick(server) == tip(server));
			assertClientMatches("client after tracing to the tip", context, server);
			st = clientStatus(context);
			check("client status after tracing", st != null && st.tick() == tickAtFreeze + 20 && st.rewound() == 0);

			// ---- 先端に着いたあと、実際に 5 tick 進める: 最初から実際に計算した場合（sig 21〜25）と一致する ----
			for (int i = 21; i <= 25; i++) {
				stepOne(context, server);
				assertSame("real step after the tip -> tick " + i, sig.get(i), signature(server));
			}
			check("gameTime advanced by real stepping", gameTime(server) == gameTime + 5);

			// ---- 1 回の要求が両方にまたがる: 先端の 3 tick 手前で 10 tick 進む（3 tick なぞって 7 tick 実際に計算） ----
			server.runCommand("treel back 3");
			context.waitTicks(4);
			assertSame("back 3 -> tick 22", sig.get(22), signature(server));
			long gameTimeMixed = gameTime(server);
			server.runCommand("treel step 10");
			for (int i = 0; i < 100 && tick(server) < tickAtFreeze + 32; i++) {
				context.waitTick();
			}
			context.waitTicks(3);
			check("mixed request reached tick 32", tick(server) == tickAtFreeze + 32 && tip(server) == tick(server));
			check("mixed request computed only 7 ticks", gameTime(server) == gameTimeMixed + 7);
			assertSame("mixed request -> tick 32", sig.get(32), signature(server));

			// ---- 自動分岐: 停止中に、カーソルが先端より手前で範囲内のブロックを編集する ----
			server.runCommand("treel back 4");
			context.waitTicks(4);
			assertSame("back 4 -> tick 28", sig.get(28), signature(server));
			check("cursor behind the tip", rewound(server) == 4);
			BlockPos edit = origin.offset(9, 0, 5);
			server.runCommand(String.format("setblock %d %d %d stone", edit.getX(), edit.getY(), edit.getZ()));
			context.waitTicks(3);
			check("auto branch on edit: future discarded", rewound(server) == 0 && tip(server) == tick(server)
					&& tick(server) == tickAtFreeze + 28);
			check("edit is in the world", server.computeOnServer(s -> s.overworld().getBlockState(edit).is(Blocks.STONE)));
			stepOne(context, server);
			check("real step after auto branch keeps the edit",
					server.computeOnServer(s -> s.overworld().getBlockState(edit).is(Blocks.STONE)) && tick(server) == tickAtFreeze + 29);

			// ---- 再開で分岐: 記録の途中で停止を解除すると、未来の記録を捨ててから進む ----
			server.runCommand("treel back 3");
			context.waitTicks(4);
			check("cursor behind the tip (resume)", rewound(server) == 3);
			server.runCommand("treel freeze");
			context.waitTicks(2);
			check("resume branched at once", rewound(server) == 0 && tip(server) == tick(server));
			server.runCommand("treel freeze");
			context.waitTicks(5);
			check("frozen again", server.computeOnServer(s -> s.tickRateManager().isFrozen()));

			// ---- /tick unfreeze（こちらの toggleFreeze を通らない）でも、実際に tick が進んだら未来を捨てる ----
			server.runCommand("treel back 2");
			context.waitTicks(4);
			check("cursor behind the tip (/tick unfreeze)", rewound(server) == 2);
			server.runCommand("tick unfreeze");
			context.waitTicks(5);
			server.runCommand("tick freeze");
			context.waitTicks(5);
			check("real tick discarded the future", rewound(server) == 0 && tip(server) == tick(server));

			// ---- BE（チェストの中身）の編集でも自動分岐する ----
			server.runCommand("treel back 2");
			context.waitTicks(4);
			check("cursor behind the tip (BE edit)", rewound(server) == 2);
			server.runCommand(String.format("item replace block %d %d %d container.5 with diamond 1",
					origin.getX() + 7, origin.getY(), origin.getZ()));
			context.waitTicks(3);
			check("auto branch on block entity edit", rewound(server) == 0 && tip(server) == tick(server));

			// ---- 一番古い記録から先端まで全部なぞる（回路を作る前の記録も含む）。いまの写し（BE の編集つき）と一致する ----
			List<String> now = signature(server);
			int recorded = server.computeOnServer(s -> recorder().recordedTicks());
			server.runCommand("treel back 72000");
			context.waitTicks(5);
			check("rewound to the oldest", server.computeOnServer(s -> recorder().cursor()) == 0);
			check("block entity edit is gone at the oldest", !signature(server).equals(now));
			int traceCount = server.computeOnServer(s -> recorder().rewoundTicks());
			server.runCommand("treel step " + traceCount);
			context.waitTicks(5);
			check("traced to the tip", rewound(server) == 0);
			assertSame("full trace oldest -> tip equals the state before", now, signature(server));
			assertClientMatches("client after full trace", context, server);
			System.out.println(TAG + "full trace of " + traceCount + " records (recorded " + recorded + ")");

			memoryReport(context, server);
			System.out.println(TAG + "ALL CHECKS PASSED");
		}
	}

	/**
	 * メモリの見積もり: 回路を動かし続けた 600 tick（10 tick ごとにレバーを切り替える）と、止まった世界の 600 tick で、
	 * 記録の件数と大まかなバイト数をログに出す（半径 4 チャンク）。
	 */
	private void memoryReport(ClientGameTestContext context, TestServerContext server) {
		server.runCommand("treel config history 600");
		server.runCommand("treel config radius 4");
		context.waitTicks(3);
		StepRecorder.MemoryReport warm = server.computeOnServer(s -> recorder().estimateMemory());
		System.out.println(TAG + "memory (before the long run): " + describe(warm));
		server.runCommand("treel freeze"); // 再開
		context.waitTicks(2);
		// 回路を動かし続ける: 10 tick ごとにレバーを切り替える
		for (int i = 0; i < 60; i++) {
			server.runOnServer(s -> {
				ServerLevel level = s.overworld();
				BlockPos lever = origin.above();
				((LeverBlock) Blocks.LEVER).pull(level.getBlockState(lever), level, lever, null);
			});
			context.waitTicks(10);
		}
		StepRecorder.MemoryReport busy = server.computeOnServer(s -> recorder().estimateMemory());
		System.out.println(TAG + "memory (circuit running, 600 ticks, radius 4): " + describe(busy));
		check("recorded 600 ticks", busy.frames() == 600);
		// レバーを止めて 600 tick（ホッパーの転送が終わったあとは何も動かない世界）
		context.waitTicks(600);
		StepRecorder.MemoryReport idle = server.computeOnServer(s -> recorder().estimateMemory());
		System.out.println(TAG + "memory (idle world, 600 ticks, radius 4): " + describe(idle));
		// 増分で持っている合計は、毎回全部を数え直した見積もりと同じ値（止まっていて、frame が増えない間に比べる）
		server.runCommand("treel freeze");
		context.waitTicks(5);
		long[] both = server.computeOnServer(s -> new long[] {recorder().usedBytes(), recorder().estimateMemory().approxBytes()});
		System.out.println(TAG + "used (incremental) = " + both[0] + ", estimate (recount) = " + both[1]);
		check("incremental byte total equals the full recount (busy circuit)", both[0] == both[1]);
		memoryLimit(context, server);
	}

	/**
	 * バイト数の上限: 上限を 1 MB にして /fill で大きな差分（約 2.2 MB）を作ると、古い記録が捨てられて frame が 1 つになり、
	 * limited が立ってクライアントの status にも届く。上限を戻すと印が消える。
	 */
	private void memoryLimit(ClientGameTestContext context, TestServerContext server) {
		server.runCommand("treel freeze"); // 再開
		context.waitTicks(3);
		check("limit not hit at 256 MB", !server.computeOnServer(s -> recorder().limited()));
		int before = server.computeOnServer(s -> recorder().recordedTicks());
		check("many frames before the limit test", before > 100);
		server.runCommand("treel config memory 1");
		context.waitTicks(3);
		BlockPos base = origin.offset(-3, 8, -3);
		server.runCommand(String.format("fill %d %d %d %d %d %d stone", base.getX(), base.getY(), base.getZ(),
				base.getX() + 29, base.getY() + 29, base.getZ() + 29));
		context.waitTicks(5);
		int after = server.computeOnServer(s -> recorder().recordedTicks());
		long used = server.computeOnServer(s -> recorder().usedBytes());
		System.out.println(TAG + "after /fill with a 1 MB limit: frames " + before + " -> " + after + ", used " + (used / 1024) + " KiB");
		check("old frames were dropped by the byte limit", after < before && after >= 1);
		check("limited flag is set", server.computeOnServer(s -> recorder().limited()));
		StatusPayload st = clientStatus(context);
		check("client status carries the limited flag", st != null && st.limited());
		server.runCommand("treel config memory 256");
		context.waitTicks(3);
		check("limited flag is cleared after raising the limit", !server.computeOnServer(s -> recorder().limited()));
		st = clientStatus(context);
		check("client status: limited cleared", st != null && !st.limited());
		server.runCommand("treel config");
		server.runCommand(String.format("fill %d %d %d %d %d %d air", base.getX(), base.getY(), base.getZ(),
				base.getX() + 29, base.getY() + 29, base.getZ() + 29));
		context.waitTicks(3);
	}

	private static String describe(StepRecorder.MemoryReport r) {
		return "frames=" + r.frames() + " blockEntries=" + r.blockEntries() + " blockEntityEntries=" + r.blockEntityEntries()
				+ " distinctNbt=" + r.distinctNbt() + " nbtBytes=" + r.nbtBytes() + " distinctSchedules=" + r.distinctSchedules()
				+ " tickSnaps=" + r.tickSnaps() + " events=" + r.eventEntries() + " (updates " + r.updateEntries() + ", counted only " + r.quietUpdates()
				+ ") bud=" + r.budEntries()
				+ " approx=" + (r.approxBytes() / 1024) + "KiB";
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

	private static StatusPayload clientStatus(ClientGameTestContext context) {
		context.waitTicks(2);
		return context.computeOnClient(mc -> StepClientState.status());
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

	private static boolean signatureHas(List<String> signature, String blockId, String property) {
		return signature.stream().anyMatch(s -> s.contains(blockId) && s.contains(property));
	}

	/** 回路を組む。床は石、周りは空気にして、プレイヤーの近くに置く（TickReelRewindTest と同じ）。 */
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
		server.runCommand(String.format("setblock %d %d %d chest[facing=west]", x + 7, y, z));
		server.runCommand(String.format("setblock %d %d %d hopper[facing=east]", x + 6, y, z));
		server.runCommand(String.format("item replace block %d %d %d container.0 with cobblestone 20", x + 6, y, z));
		server.runCommand(String.format("item replace block %d %d %d container.1 with gold_ingot 3", x + 6, y, z));
		System.out.println(TAG + "built circuit at " + origin);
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
