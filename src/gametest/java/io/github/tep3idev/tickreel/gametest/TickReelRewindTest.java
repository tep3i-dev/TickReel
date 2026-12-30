package io.github.tep3idev.tickreel.gametest;

import java.util.ArrayList;
import java.util.List;

import com.mojang.blaze3d.platform.InputConstants;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeverBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import io.github.tep3idev.tickreel.StatusPayload;
import io.github.tep3idev.tickreel.StepConfig;
import io.github.tep3idev.tickreel.TimelineMath;
import io.github.tep3idev.tickreel.client.StepClientState;
import io.github.tep3idev.tickreel.client.TimelineScreen;
import io.github.tep3idev.tickreel.history.ScheduleSnapshot;
import io.github.tep3idev.tickreel.history.StepRecorder;

/**
 * 差分の記録と 1 tick 戻る（段 2）の確認（./gradlew runClientGameTest）。
 * レバー → リピーター → ランプ / ピストン、ホッパー → チェストの回路を作り、停止して 10 tick 進め、
 * 1 tick ずつ戻したブロック・ブロックエンティティ・予約された tick が、進める前と一致することをログで確かめる。
 * 結果は "[tickreel-rewind]" で始まる行。失敗したら例外で止める。
 */
public class TickReelRewindTest implements FabricClientGameTest {
	private static final String TAG = "[tickreel-rewind] ";

	/** 26.x のマウスボタン番号は左 = 1（MouseButtonInfo#isLeftMouse）。GLFW の 0 ではない */
	private static final int LEFT_BUTTON = 1;

	private BlockPos origin;

	@Override
	public void runTest(ClientGameTestContext context) {
		context.runOnClient(mc -> {
			mc.options.languageCode = "ja_jp";
			mc.getLanguageManager().setSelected("ja_jp");
		});
		context.runOnClient(net.minecraft.client.Minecraft::reloadResourcePacks);
		context.waitTicks(40);

		try (TestSingleplayerContext world = context.worldBuilder().create()) {
			TestServerContext server = world.getServer();
			server.runCommand("difficulty peaceful");
			server.runCommand("gamerule advance_time false");
			server.runCommand("gamerule advance_weather false");
			context.waitTicks(20);
			server.runOnServer(s -> s.getPlayerList()
					.op(new net.minecraft.server.players.NameAndId(s.getPlayerList().getPlayers().get(0).getGameProfile())));
			context.waitTicks(5);

			build(context, server);
			context.waitTicks(30);

			// ---- 設定 ----
			server.runCommand("treel config radius 3");
			server.runCommand("treel config history 50");
			context.waitTicks(3);
			check("config radius", StepConfig.get().radius() == 3);
			check("config history", StepConfig.get().history() == 50);
			check("recorder capacity", recorder(server).capacity() == 50);
			server.runCommand("treel config history 600");
			server.runCommand("treel config radius 4");
			context.waitTicks(3);
			check("config restored", StepConfig.get().history() == 600 && StepConfig.get().radius() == 4);
			check("config file exists", java.nio.file.Files.exists(
					net.fabricmc.loader.api.FabricLoader.getInstance().getConfigDir().resolve("tickreel.json")));

			// 記録が溜まっていることを確かめてから停止（通常の進行も記録される）
			int recordedWhileRunning = recorder(server).recordedTicks();
			System.out.println(TAG + "recorded while running: " + recordedWhileRunning);
			check("records while running", recordedWhileRunning >= 20);

			// 戻せるのは停止中だけ
			server.runCommand("treel back 1");
			context.waitTicks(2);
			check("back refused while running", recorder(server).rewoundTicks() == 0
					&& recorder(server).recordedTicks() >= recordedWhileRunning);

			// タイムライン画面（N）を開くと停止を要求する。画面はゲームを一時停止させない
			context.getInput().pressKey(InputConstants.KEY_N);
			context.waitTicks(10);
			check("timeline screen opened", context.computeOnClient(mc -> mc.gui.screen() instanceof TimelineScreen));
			check("timeline screen does not pause", !context.computeOnClient(mc -> mc.gui.screen().isPauseScreen()));
			check("frozen by opening timeline", server.computeOnServer(s -> s.tickRateManager().isFrozen()));
			context.takeScreenshot("20_timeline_opened");
			context.getInput().pressKey(InputConstants.KEY_N);
			context.waitTicks(3);
			check("timeline screen closed by key", context.computeOnClient(mc -> mc.gui.screen() == null));

			// 撮影用のカメラ（観戦モードで回路を斜め上から）
			server.runCommand("gamemode spectator @p");
			server.runCommand("tp @p " + (origin.getX() + 4.5) + " " + (origin.getY() + 5.5) + " " + (origin.getZ() - 3.5) + " 0 50");
			context.waitTicks(10);

			// ここを基準（記録をいったん空にして数えやすくする）
			List<List<String>> sig = new ArrayList<>();
			sig.add(signature(server));
			context.takeScreenshot("10_rewind_start");

			// レバーを引く（停止中の編集）→ 1 tick ずつ 10 tick 進めて、毎回写す
			int before = recorder(server).recordedTicks();
			server.runOnServer(s -> {
				ServerLevel level = s.overworld();
				BlockPos lever = origin.above();
				((LeverBlock) Blocks.LEVER).pull(level.getBlockState(lever), level, lever, null);
			});
			context.waitTicks(2);
			List<String> afterEdit = signature(server);
			for (int i = 1; i <= 10; i++) {
				stepOne(context, server);
				sig.add(signature(server));
				if (i == 3) {
					context.takeScreenshot("11_stepped_3");
				}
				if (i == 10) {
					context.takeScreenshot("12_stepped_10");
				}
			}
			check("recorded 10 more ticks", recorder(server).recordedTicks() == before + 10);
			int changedStates = 0;
			for (int i = 1; i < sig.size(); i++) {
				if (!sig.get(i).equals(sig.get(i - 1))) {
					changedStates++;
				}
			}
			System.out.println(TAG + "distinct consecutive states while stepping: " + changedStates + " of 10");
			check("circuit actually changed", changedStates >= 5);
			check("lamp lit at tick 10", signatureHas(sig.get(10), "redstone_lamp", "lit=true"));
			check("piston extended at tick 10", signatureHas(sig.get(10), "sticky_piston", "extended=true"));
			long gameTimeAtTop = server.computeOnServer(s -> s.overworld().getGameTime());

			// ---- 1 tick ずつ戻す（キー , で 1 回、残りはコマンド）。毎回、進める前の写しと一致すること ----
			context.getInput().pressKey(InputConstants.KEY_COMMA);
			context.waitTicks(5);
			assertSame("key back 1 -> tick 9", sig.get(9), signature(server));
			context.takeScreenshot("13_back_via_key_tick9");
			for (int i = 8; i >= 5; i--) {
				server.runCommand("treel back");
				context.waitTicks(3);
				assertSame("back -> tick " + i, sig.get(i), signature(server));
			}
			check("rewound count 5", recorder(server).rewoundTicks() == 5);
			check("gameTime not rewound", server.computeOnServer(s -> s.overworld().getGameTime()) == gameTimeAtTop);
			assertClientMatches("client after rewind", context, server);
			context.takeScreenshot("14_rewound_to_tick5");

			// ---- 戻した先から進め直す（段 4: 記録をなぞる。tick は回さない）: 予約された tick（リピーター・ピストン）まで再現され、元と同じ結果になる ----
			for (int i = 6; i <= 10; i++) {
				traceOne(context, server);
				assertSame("replay -> tick " + i, sig.get(i), signature(server));
			}
			check("rewound reset after tracing to the tip", recorder(server).rewoundTicks() == 0);
			check("future records kept while rewinding and tracing", recorder(server).recordedTicks() == before + 10);
			context.takeScreenshot("15_replayed_to_tick10");

			timelineChecks(context, server, sig);

			// ---- いちばん最初（停止した時点）まで戻す。レバーを引いた編集は 1 tick 目に含まれる ----
			server.runCommand("treel back 10");
			context.waitTicks(5);
			assertSame("back 10 -> start", sig.get(0), signature(server));
			assertClientMatches("client at start", context, server);
			context.takeScreenshot("16_rewound_to_start");
			check("lever off at start", signatureHas(signature(server), "lever", "powered=false"));

			// 記録が尽きるまで戻す（部分的に戻してメッセージ）。段 4: 未来の記録は残る（カーソルが一番古い位置へ）
			int remaining = recorder(server).recordedTicks();
			System.out.println(TAG + "records: " + remaining);
			server.runCommand("treel back 72000");
			context.waitTicks(5);
			check("exhausted: cursor at the oldest", recorder(server).cursor() == 0 && recorder(server).recordedTicks() == remaining);
			server.runCommand("treel back");
			context.waitTicks(3);
			check("nothing to rewind", recorder(server).cursor() == 0 && recorder(server).recordedTicks() == remaining);
			context.takeScreenshot("17_exhausted");

			// 一番古い位置から先端まで、記録を全部なぞる（回路を作る前の記録も含む）。先端の写しは 10 tick 目と一致する
			long gameTimeBeforeTrace = server.computeOnServer(s -> s.overworld().getGameTime());
			server.runCommand("treel step " + remaining);
			context.waitTicks(5);
			check("traced to the tip", recorder(server).rewoundTicks() == 0 && recorder(server).tick() == recorder(server).tip());
			check("gameTime unchanged while tracing", server.computeOnServer(s -> s.overworld().getGameTime()) == gameTimeBeforeTrace);
			assertSame("full trace oldest -> tip equals tick 10 state", sig.get(10), signature(server));
			assertClientMatches("client after full trace", context, server);

			// 再開
			server.runCommand("treel freeze");
			context.waitTicks(10);
			System.out.println(TAG + "afterEdit state had " + afterEdit.size() + " entries");
			System.out.println(TAG + "ALL CHECKS PASSED");
		}
	}

	private static StatusPayload status(ClientGameTestContext context) {
		return context.computeOnClient(mc -> StepClientState.status());
	}

	/**
	 * タイムライン画面（段 3）: 実際のマウス操作でスライダーを動かし、離したときに差分だけ戻す・進めることを、
	 * 段 2 の記録（sig[i] = i tick 目の写し）と照らして確かめる。呼ぶ時点で sig の 10 tick 目にいて、停止中。
	 */
	private void timelineChecks(ClientGameTestContext context, TestServerContext server, List<List<String>> sig) {
		context.getInput().pressKey(InputConstants.KEY_N);
		context.waitTicks(5);
		StatusPayload st = status(context);
		long t10 = st.tick();
		System.out.println(TAG + "timeline status: " + st);
		check("status tick == tip == oldest+recorded", st.tip() == t10 && st.tick() - st.oldest() == st.recorded());
		check("recorded covers 10 ticks", st.recorded() >= 10);

		// 左へ 5 tick（戻す）。離したときに差分だけ戻り、段 2 の記録（5 tick 目の写し）と一致する
		dragSliderTo(context, t10 - 5, false);
		context.waitTicks(5);
		st = status(context);
		System.out.println(TAG + "after drag left: " + st);
		check("drag left -> tick " + (t10 - 5), st.tick() == t10 - 5 && st.tip() == t10);
		assertSame("drag left -> tick 5 state", sig.get(5), signature(server));
		check("future records kept (tip - oldest == recorded, rewound == tip - tick)",
				st.tip() - st.oldest() == st.recorded() && st.rewound() == st.tip() - st.tick());
		context.takeScreenshot("21_timeline_dragged_to_5");

		// 右へ（段 4: 記録をなぞって 5 tick 進む。元と同じ 10 tick 目になる）
		dragSliderTo(context, t10, false);
		context.waitTicks(15);
		st = status(context);
		check("drag right -> tick " + t10, st.tick() == t10 && st.tip() == t10);
		assertSame("drag right -> tick 10 state", sig.get(10), signature(server));

		// 掴んだまま撮影して、目標（つまみ）といまの tick（黄色の印）を見る
		dragSliderTo(context, t10 - 3, true);
		context.takeScreenshot("22_timeline_dragging_to_7");
		context.getInput().releaseMouse(LEFT_BUTTON);
		context.waitTicks(5);
		st = status(context);
		check("release -> tick " + (t10 - 3), st.tick() == t10 - 3 && st.tip() == t10);
		assertSame("release -> tick 7 state", sig.get(7), signature(server));
		context.takeScreenshot("23_timeline_at_7");

		// スライダーと同じ要求（画面のメソッド）で先端まで進める
		context.runOnClient(mc -> ((TimelineScreen) mc.gui.screen()).requestTick(t10));
		context.waitTicks(15);
		st = status(context);
		check("request -> tick " + t10, st.tick() == t10);
		assertSame("request -> tick 10 state", sig.get(10), signature(server));
		check("server and client agree on frozen", context.computeOnClient(mc -> mc.level.tickRateManager().isFrozen()));
		context.getInput().pressKey(InputConstants.KEY_N);
		context.waitTicks(3);
		check("timeline closed", context.computeOnClient(mc -> mc.gui.screen() == null));
	}

	/** スライダーの、ある tick に当たる位置へカーソルを動かす。hold = true なら押したまま（離さない）。 */
	private static void dragSliderTo(ClientGameTestContext context, long targetTick, boolean hold) {
		StatusPayload st = status(context);
		double[] pos = context.computeOnClient(mc -> {
			int[] b = ((TimelineScreen) mc.gui.screen()).sliderBounds();
			double scale = mc.getWindow().getGuiScale();
			double from = TimelineMath.toValue(st.tick(), st.oldest(), st.tip());
			double to = TimelineMath.toValue(targetTick, st.oldest(), st.tip());
			double y = (b[1] + b[3] / 2.0) * scale;
			return new double[] {(b[0] + 4 + from * (b[2] - 8)) * scale, y, (b[0] + 4 + to * (b[2] - 8)) * scale};
		});
		context.getInput().setCursorPos(pos[0], pos[1]);
		context.waitTick();
		context.getInput().holdMouse(LEFT_BUTTON);
		context.waitTick();
		context.getInput().setCursorPos(pos[2], pos[1]);
		context.waitTick();
		if (!hold) {
			context.getInput().releaseMouse(LEFT_BUTTON);
		}
	}

	private static StepRecorder recorder(TestServerContext server) {
		StepRecorder recorder = StepRecorder.current();
		if (recorder == null) {
			throw new AssertionError("recorder is not installed");
		}
		return recorder;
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

	/** 回路を組む。床は石、周りは空気にして、プレイヤーの近くに置く。 */
	private void build(ClientGameTestContext context, TestServerContext server) {
		ServerPlayer player = server.computeOnServer(s -> s.getPlayerList().getPlayers().get(0));
		BlockPos base = server.computeOnServer(s -> s.getPlayerList().getPlayers().get(0).blockPosition());
		origin = new BlockPos(base.getX() + 4, base.getY(), base.getZ() + 4);
		int x = origin.getX();
		int y = origin.getY();
		int z = origin.getZ();
		server.runCommand(String.format("fill %d %d %d %d %d %d stone", x - 3, y - 1, z - 3, x + 11, y - 1, z + 7));
		server.runCommand(String.format("fill %d %d %d %d %d %d air", x - 3, y, z - 3, x + 11, y + 6, z + 7));
		// レバー（床）→ 石 S → 東へリピーター 3 つ → ランプ、南へリピーター 2 つ → ピストン（上向き）で石を押す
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
		// ホッパー → チェスト（ブロックエンティティの中身が動く）
		server.runCommand(String.format("setblock %d %d %d chest[facing=west]", x + 7, y, z));
		server.runCommand(String.format("setblock %d %d %d hopper[facing=east]", x + 6, y, z));
		server.runCommand(String.format("item replace block %d %d %d container.0 with cobblestone 20", x + 6, y, z));
		server.runCommand(String.format("item replace block %d %d %d container.1 with gold_ingot 3", x + 6, y, z));
		System.out.println(TAG + "built circuit at " + origin + " (player " + player.getName().getString() + ")");
	}

	/** 1 tick なぞって進む（記録の範囲内。tick は回らない: gameTime が変わらず、論理 tick だけ 1 進む）。 */
	private static void traceOne(ClientGameTestContext context, TestServerContext server) {
		long gameTime = server.computeOnServer(s -> s.overworld().getGameTime());
		long tick = recorder(server).tick();
		server.runCommand("treel step");
		context.waitTicks(3);
		long gameTime1 = server.computeOnServer(s -> s.overworld().getGameTime());
		if (gameTime1 != gameTime || recorder(server).tick() != tick + 1) {
			throw new AssertionError("trace step moved gameTime " + gameTime + " -> " + gameTime1
					+ ", tick " + tick + " -> " + recorder(server).tick());
		}
	}

	/** 1 tick 進めて、進み終わるまで待つ。 */
	private static void stepOne(ClientGameTestContext context, TestServerContext server) {
		long t0 = server.computeOnServer(s -> s.overworld().getGameTime());
		server.runCommand("treel step");
		for (int i = 0; i < 60; i++) {
			context.waitTick();
			if (server.computeOnServer(s -> s.overworld().getGameTime()) > t0) {
				break;
			}
		}
		context.waitTicks(2);
		long t1 = server.computeOnServer(s -> s.overworld().getGameTime());
		if (t1 != t0 + 1) {
			throw new AssertionError("stepped " + (t1 - t0) + " ticks instead of 1");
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

	/** クライアント側の世界のブロックが、サーバー側と一致していること（反映が確実に行われている）。 */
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
		if (!mismatches.isEmpty()) {
			mismatches.forEach(m -> System.out.println(TAG + "  " + m));
		}
		check(name + ": client matches server (" + mismatches.size() + " mismatches)", mismatches.isEmpty());
	}
}
