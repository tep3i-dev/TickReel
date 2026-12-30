package io.github.tep3idev.tickreel.gametest;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import java.util.function.Supplier;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.event.Event;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeverBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import io.github.tep3idev.tickreel.PlaybackClock;
import io.github.tep3idev.tickreel.StatusPayload;
import io.github.tep3idev.tickreel.StepAction;
import io.github.tep3idev.tickreel.StepControl;
import io.github.tep3idev.tickreel.StepPayload;
import io.github.tep3idev.tickreel.client.StepClientState;
import io.github.tep3idev.tickreel.history.ScheduleSnapshot;
import io.github.tep3idev.tickreel.history.StepRecorder;

/**
 * サーバー側の再生の時計（段 4 コミット 2）の確認（./gradlew runClientGameTest）。
 * 回路（レバー → リピーター → ランプ / ピストン、ホッパー → チェスト）を実際に 70 tick 計算して毎 tick の写しを取り、
 * シーク・再生・逆再生・先端を越えた「計算しながら再生」の世界が、その写しと一致することを確かめる。
 * 時計を目標の tick でぴったり止めるために、サーバー tick の終わり（mod の処理のあと）で止める確認用の手がかりを置く。
 * 結果は "[tickreel-clock]" で始まる行。失敗したら例外で止める。
 */
public class TickReelClockTest implements FabricClientGameTest {
	private static final String TAG = "[tickreel-clock] ";
	private static final int TICKS = 70;
	private static final Identifier LATE = Identifier.fromNamespaceAndPath("tickreel-gametest", "late");

	/** この論理 tick に着いたら、再生の時計を止める（確認用。サーバースレッドだけが読む） */
	private static volatile long stopAt = Long.MAX_VALUE;
	private static boolean hookRegistered;

	private BlockPos origin;

	@Override
	public void runTest(ClientGameTestContext context) {
		registerHook();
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

			// ---- 再生を始めるには停止が要る ----
			server.runCommand("treel play");
			context.waitTicks(3);
			check("play is refused while the world is running", mode(server) == PlaybackClock.Mode.STOPPED);

			// ---- 停止して、レバーを引き、実際に 70 tick 計算して毎 tick の写しを取る ----
			server.runCommand("treel freeze");
			context.waitTicks(5);
			check("frozen", server.computeOnServer(s -> s.tickRateManager().isFrozen()));
			long tick0 = tick(server);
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
			check("tick == freeze + 70 and at the tip", tick(server) == tick0 + TICKS && tip(server) == tick(server));
			check("lamp lit at tick 10", signatureHas(sig.get(10), "redstone_lamp", "lit=true"));

			// ---- シーク: 範囲内はなぞる・戻すで一気に動く（gameTime は動かない） ----
			long gameTime = gameTime(server);
			seekAndCheck(context, server, sig, tick0, 10);
			seekAndCheck(context, server, sig, tick0, 40);
			seekAndCheck(context, server, sig, tick0, 70);
			check("gameTime unchanged by in-range seeks", gameTime(server) == gameTime);
			server.runCommand("treel seek 0");
			context.waitTicks(4);
			check("seek before the oldest clamps to the oldest", tick(server) == oldest(server) && cursor(server) == 0);
			check("oldest is before the freeze point", oldest(server) < tick0);
			server.runCommand("treel seek " + (tick0 + TICKS));
			context.waitTicks(4);
			assertSame("seek oldest -> tick 70 (through the pre-freeze history)", sig.get(TICKS), signature(server));
			check("gameTime still unchanged", gameTime(server) == gameTime);
			// クライアントからの payload（権限・受け取りは StepKeys と同じ道）
			context.runOnClient(mc -> ClientPlayNetworking.send(StepPayload.seek(tick0 + 20)));
			waitUntil(context, () -> tick(server) == tick0 + 20, 60);
			context.waitTicks(3);
			assertSame("seek by payload -> tick 20", sig.get(20), signature(server));

			// ---- 逆再生: 一番古い記録まで戻り、自動で止まる（速度 20 = 1 サーバー tick に 1 frame） ----
			server.runCommand("treel seek " + (tick0 + TICKS));
			context.waitTicks(4);
			server.runCommand("treel speed 20");
			context.waitTicks(2);
			int frames = server.computeOnServer(s -> recorder().recordedTicks());
			int serverTicks0 = serverTickCount(server);
			server.runCommand("treel reverse");
			waitUntil(context, () -> mode(server) == PlaybackClock.Mode.STOPPED, 600);
			int elapsed = serverTickCount(server) - serverTicks0;
			System.out.println(TAG + "reverse at 20/s: " + frames + " frames in about " + elapsed + " server ticks");
			check("reverse stopped by itself at the oldest record", cursor(server) == 0 && oldest(server) == tick(server));
			check("reverse at 20/s moved one frame per server tick", elapsed >= frames - 1 && elapsed <= frames + 8);
			check("gameTime unchanged by reverse playback", gameTime(server) == gameTime);
			StatusPayload st = clientStatus(context);
			check("client status: stopped, speed index 6", st != null && st.mode() == PlaybackClock.Mode.STOPPED.id() && st.speedIndex() == 6);

			// ---- 前へ再生（記録をなぞる）: tick 25 でぴったり止めて写しと比べ、続けて tip（70）で止める ----
			int serverTicks1 = serverTickCount(server);
			stopAt = tick0 + 25;
			server.runCommand("treel play");
			waitUntil(context, () -> mode(server) == PlaybackClock.Mode.STOPPED, 600);
			stopAt = Long.MAX_VALUE;
			int elapsed1 = serverTickCount(server) - serverTicks1;
			check("play stopped exactly at tick 25", tick(server) == tick0 + 25);
			System.out.println(TAG + "play at 20/s: " + (frames - TICKS + 25) + " frames in about " + elapsed1 + " server ticks");
			assertSame("play oldest -> tick 25", sig.get(25), signature(server));
			stopAt = tick0 + TICKS;
			server.runCommand("treel play");
			waitUntil(context, () -> mode(server) == PlaybackClock.Mode.STOPPED, 600);
			stopAt = Long.MAX_VALUE;
			check("play stopped exactly at the tip (tick 70)", tick(server) == tick0 + TICKS && tip(server) == tick0 + TICKS);
			assertSame("play oldest -> tip equals the computed world (tick 70)", sig.get(TICKS), signature(server));
			check("gameTime unchanged by replay playback", gameTime(server) == gameTime);
			assertClientMatches("client after the replay", context, server);

			// ---- 速度 10 では 2 サーバー tick に 1 frame ----
			server.runCommand("treel seek " + (tick0 + 5));
			context.waitTicks(3);
			server.runCommand("treel speed 10");
			long beforeTick = tick(server);
			int beforeTicks = serverTickCount(server);
			server.runCommand("treel play");
			context.waitTicks(40);
			server.runCommand("treel pause");
			int ticksUsed = serverTickCount(server) - beforeTicks;
			long moved = tick(server) - beforeTick;
			System.out.println(TAG + "play at 10/s: moved " + moved + " frames in " + ticksUsed + " server ticks");
			check("speed 10 moves about one frame per two server ticks", Math.abs(moved - (ticksUsed + 1) / 2) <= 2);
			check("pause stops the clock but keeps the world frozen",
					mode(server) == PlaybackClock.Mode.STOPPED && server.computeOnServer(s -> s.tickRateManager().isFrozen()));

			// ---- 先端を越えて計算しながら再生: 50 で分岐して（記録の先端を 50 にして）、62 までぴったり再生 ----
			server.runCommand("treel seek " + (tick0 + 50));
			context.waitTicks(3);
			server.runCommand("treel branch");
			context.waitTicks(3);
			check("branched at tick 50", tip(server) == tick0 + 50 && tick(server) == tick0 + 50 && rewound(server) == 0);
			long gameTime50 = gameTime(server);
			server.runCommand("treel speed 20");
			stopAt = tick0 + 62;
			int serverTicks2 = serverTickCount(server);
			server.runCommand("treel play");
			waitUntil(context, () -> mode(server) == PlaybackClock.Mode.STOPPED, 600);
			stopAt = Long.MAX_VALUE;
			context.waitTicks(3);
			int elapsed2 = serverTickCount(server) - serverTicks2;
			System.out.println(TAG + "live play beyond the tip: 12 ticks in about " + elapsed2 + " server ticks");
			// 先端の先は、frame が閉じる tick に次の step を出すので、止めた位置が目標より 1 つ先になることがある
			int reached = (int) (tick(server) - tick0);
			check("live play went past the tip up to tick 62 (or one more)", reached >= 62 && reached <= 64 && tip(server) == tick(server));
			check("live play really ticked the game once per frame", gameTime(server) == gameTime50 + (reached - 50));
			check("live play ran at most one real tick per server tick", elapsed2 >= reached - 50);
			assertSame("live play beyond the tip -> tick " + reached + " equals the first computation", sig.get(reached), signature(server));
			seekAndCheck(context, server, sig, tick0, 55);
			seekAndCheck(context, server, sig, tick0, 62);

			// ---- シークが先端をまたぐ: 58 へ戻ってから 66 へ（先端までなぞって、残りを実際に計算する） ----
			seekAndCheck(context, server, sig, tick0, 58);
			long gameTime58 = gameTime(server);
			long tipBefore = tip(server) - tick0;
			server.runCommand("treel seek " + (tick0 + 66));
			waitUntil(context, () -> tick(server) == tick0 + 66, 100);
			context.waitTicks(3);
			check("seek across the tip: traced up to the tip, computed " + (66 - tipBefore),
					tick(server) == tick0 + 66 && gameTime(server) == gameTime58 + (66 - tipBefore));
			assertSame("seek across the tip -> tick 66", sig.get(66), signature(server));

			// ---- クライアントの payload: 速度・再生・停止 ----
			context.runOnClient(mc -> ClientPlayNetworking.send(StepPayload.of(StepAction.SET_SPEED, 0)));
			context.waitTicks(3);
			check("payload SET_SPEED", server.computeOnServer(s -> recorder().clock().speedIndex()) == 0);
			context.runOnClient(mc -> ClientPlayNetworking.send(StepPayload.of(StepAction.REVERSE, 0)));
			context.waitTicks(4);
			check("payload REVERSE", mode(server) == PlaybackClock.Mode.REVERSE);
			st = clientStatus(context);
			check("client status shows reverse at 0.25", st != null && st.mode() == PlaybackClock.Mode.REVERSE.id() && st.speedIndex() == 0);
			context.runOnClient(mc -> ClientPlayNetworking.send(StepPayload.of(StepAction.PLAY, 0)));
			context.waitTicks(4);
			check("payload PLAY", mode(server) == PlaybackClock.Mode.FORWARD);
			context.runOnClient(mc -> ClientPlayNetworking.send(StepPayload.of(StepAction.PAUSE, 0)));
			context.waitTicks(4);
			check("payload PAUSE", mode(server) == PlaybackClock.Mode.STOPPED);

			// ---- 手動の操作・分岐・編集・再開は、時計を止めてからそれぞれの処理をする（遅い速度で動かしておく） ----
			server.runCommand("treel seek " + (tick0 + 30));
			context.waitTicks(3);
			stopsClock(context, server, "manual step (treel step)", "treel step");
			stopsClock(context, server, "manual back (treel back)", "treel back");
			stopsClock(context, server, "branch", "treel branch");
			server.runCommand("treel seek " + (tick0 + 30));
			server.runCommand("treel back 5");
			context.waitTicks(3);
			check("cursor behind the tip (edit)", rewound(server) >= 4);
			BlockPos edit = origin.offset(9, 0, 5);
			stopsClock(context, server, "auto branch by an edit", String.format("setblock %d %d %d stone", edit.getX(), edit.getY(), edit.getZ()));
			check("edit kept and the future was discarded", rewound(server) == 0
					&& server.computeOnServer(s -> s.overworld().getBlockState(edit).is(Blocks.STONE)));
			// 逆再生で一番古い位置にいる: すぐ止まる
			server.runCommand("treel seek 0");
			context.waitTicks(3);
			server.runCommand("treel reverse");
			context.waitTicks(3);
			check("reverse at the oldest does not start", mode(server) == PlaybackClock.Mode.STOPPED);
			// 再開
			server.runCommand("treel seek " + (tick0 + 20));
			context.waitTicks(3);
			server.runCommand("treel back 5");
			context.waitTicks(3);
			check("cursor behind the tip (resume)", rewound(server) >= 4);
			stopsClock(context, server, "resume (treel freeze)", "treel freeze");
			check("resumed: the world runs again", !server.computeOnServer(s -> s.tickRateManager().isFrozen()));
			server.runCommand("treel play");
			context.waitTicks(3);
			check("play is refused after resuming", mode(server) == PlaybackClock.Mode.STOPPED);
			server.runCommand("treel freeze");
			context.waitTicks(5);

			System.out.println(TAG + "ALL CHECKS PASSED");
		}
	}

	/** 確認用の手がかり: mod の処理のあと（遅い phase）で、目標の tick に着いていたら時計を止める。 */
	private static void registerHook() {
		if (hookRegistered) {
			return;
		}
		hookRegistered = true;
		ServerTickEvents.END_SERVER_TICK.addPhaseOrdering(Event.DEFAULT_PHASE, LATE);
		ServerTickEvents.END_SERVER_TICK.register(LATE, server -> {
			StepRecorder recorder = StepRecorder.current();
			if (recorder != null && recorder.clock().mode() != PlaybackClock.Mode.STOPPED && recorder.tick() >= stopAt) {
				StepControl.stopClock(server);
			}
		});
	}

	/** 遅い速度（0.25）で再生を始め、コマンドが時計を止めることを確かめる。 */
	private static void stopsClock(ClientGameTestContext context, TestServerContext server, String name, String command) {
		server.runCommand("treel speed 0.25");
		server.runCommand("treel play");
		context.waitTicks(3);
		check(name + ": the clock was playing", mode(server) == PlaybackClock.Mode.FORWARD);
		server.runCommand(command);
		context.waitTicks(3);
		check(name + ": the clock is stopped", mode(server) == PlaybackClock.Mode.STOPPED);
	}

	private void seekAndCheck(ClientGameTestContext context, TestServerContext server, List<List<String>> sig, long tick0, int index) {
		server.runCommand("treel seek " + (tick0 + index));
		context.waitTicks(4);
		check("seek -> tick " + index, tick(server) == tick0 + index);
		assertSame("seek -> tick " + index, sig.get(index), signature(server));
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

	private static long oldest(TestServerContext server) {
		return onRecorder(server, StepRecorder::oldestTick);
	}

	private static int cursor(TestServerContext server) {
		return onRecorder(server, StepRecorder::cursor);
	}

	private static int rewound(TestServerContext server) {
		return onRecorder(server, StepRecorder::rewoundTicks);
	}

	private static PlaybackClock.Mode mode(TestServerContext server) {
		return onRecorder(server, r -> r.clock().mode());
	}

	private static int serverTickCount(TestServerContext server) {
		return server.computeOnServer(s -> s.getTickCount());
	}

	private static long gameTime(TestServerContext server) {
		return server.computeOnServer(s -> s.overworld().getGameTime());
	}

	private static StatusPayload clientStatus(ClientGameTestContext context) {
		context.waitTicks(2);
		return context.computeOnClient(mc -> StepClientState.status());
	}

	private static void waitUntil(ClientGameTestContext context, Supplier<Boolean> condition, int maxTicks) {
		for (int i = 0; i < maxTicks; i++) {
			if (condition.get()) {
				context.waitTick();
				return;
			}
			context.waitTick();
		}
		throw new AssertionError("timed out waiting for a condition (" + maxTicks + " ticks)");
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

	/** 回路を組む。床は石、周りは空気にして、プレイヤーの近くに置く（TickReelPlaybackTest と同じ）。 */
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
