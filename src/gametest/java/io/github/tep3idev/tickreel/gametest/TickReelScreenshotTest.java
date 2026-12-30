package io.github.tep3idev.tickreel.gametest;

import java.util.function.Function;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;

import io.github.tep3idev.tickreel.BarCorner;
import io.github.tep3idev.tickreel.PlaybackClock;
import io.github.tep3idev.tickreel.StepConfig;
import io.github.tep3idev.tickreel.history.StepRecorder;

/**
 * 停止/再開・1 tick 進む・HUD（再生バー）の確認（./gradlew runClientGameTest）。
 * 実際のキー（M・.・[ ]・- =・Home End・Shift+B など）を押してサーバーの状態が動くことを確かめ、再生バーと「● 記録中」を撮る。
 * PNG は build/run/clientGameTest/screenshots/ に出る。
 */
public class TickReelScreenshotTest implements FabricClientGameTest {
	private static final String TAG = "[tickreel-playbar] ";

	@Override
	public void runTest(ClientGameTestContext context) {
		context.runOnClient(mc -> {
			mc.options.languageCode = "ja_jp";
			mc.getLanguageManager().setSelected("ja_jp");
		});
		context.runOnClient(net.minecraft.client.Minecraft::reloadResourcePacks);
		context.waitTicks(40);

		try (TestSingleplayerContext world = context.worldBuilder().create()) {
			world.getServer().runCommand("gamerule advance_time false");
			context.waitTicks(20);
			context.takeScreenshot("01_running");

			// 権限が無いときの動作を先に確かめる（M を押しても止まらない）
			context.getInput().pressKey(InputConstants.KEY_M);
			context.waitTicks(10);
			System.out.println("[tickreel-gametest] without cheats: frozen="
					+ world.getServer().computeOnServer(s -> s.tickRateManager().isFrozen()));
			context.takeScreenshot("00_no_permission");
			// チート許可（op）にする
			world.getServer().runOnServer(server -> server.getPlayerList()
					.op(new net.minecraft.server.players.NameAndId(server.getPlayerList().getPlayers().get(0).getGameProfile())));
			context.waitTicks(10);
			boolean allowed = world.getServer().computeOnServer(s -> s.getPlayerList().getPlayers().stream()
					.allMatch(p -> io.github.tep3idev.tickreel.StepControl.hasPermission(p.permissions())));
			System.out.println("[tickreel-gametest] player has permission: " + allowed);
			// M で停止
			context.getInput().pressKey(InputConstants.KEY_M);
			context.waitTicks(10);
			boolean frozen = world.getServer().computeOnServer(s -> s.tickRateManager().isFrozen());
			System.out.println("[tickreel-gametest] after M: frozen=" + frozen);
			context.takeScreenshot("02_frozen");

			// . で 1 tick 進む（3 回）
			long t0 = world.getServer().computeOnServer(s -> s.overworld().getGameTime());
			for (int i = 0; i < 3; i++) {
				context.getInput().pressKey(InputConstants.KEY_PERIOD);
				context.waitTicks(5);
			}
			long t1 = world.getServer().computeOnServer(s -> s.overworld().getGameTime());
			long client = context.computeOnClient(mc -> mc.level.getGameTime());
			System.out.println("[tickreel-gametest] server tick " + t0 + " -> " + t1 + ", client " + client);
			context.takeScreenshot("03_stepped_3");

			// コマンド
			world.getServer().runCommand("treel step 10");
			context.waitTicks(5);
			long t2 = world.getServer().computeOnServer(s -> s.overworld().getGameTime());
			System.out.println("[tickreel-gametest] after /treel step 10: server tick " + t2);
			context.takeScreenshot("04_command_step_10");

			playbar(context, world.getServer());

			// F1 中は出ない
			context.getInput().pressKey(InputConstants.KEY_F1);
			context.waitTicks(3);
			context.takeScreenshot("05_f1_hidden");
			context.getInput().pressKey(InputConstants.KEY_F1);

			// 再開
			world.getServer().runCommand("treel freeze");
			context.waitTicks(10);
			boolean frozen2 = world.getServer().computeOnServer(s -> s.tickRateManager().isFrozen());
			System.out.println("[tickreel-gametest] after /treel freeze: frozen=" + frozen2);
			// 停止していないときは、隅に小さく「● 記録中」だけ
			context.takeScreenshot("06_resumed");

			// 停止していないときに再生系のキーを押しても何も起きない（アクションバーで知らせる）
			context.getInput().pressKey(InputConstants.KEY_RBRACKET);
			context.waitTicks(3);
			check("play key while running is refused", mode(world.getServer()) == PlaybackClock.Mode.STOPPED
					&& !world.getServer().computeOnServer(s -> s.tickRateManager().isFrozen()));
			context.takeScreenshot("19_play_key_while_running");
			System.out.println(TAG + "ALL CHECKS PASSED");
		}
	}

	/**
	 * 再生バー（段 5 コミット 1）。停止中・なぞり再生・計算しながら再生・逆再生・隅の切り替えを撮り、
	 * 新しいキー（[ ] - = Home End Shift+B、Shift+, Shift+.）でサーバー側の状態が変わることを確かめる。
	 * 前提: 停止中・記録の先端・チートの許可あり。終わったときも停止中・先端・速度は既定。
	 */
	private static void playbar(ClientGameTestContext context, TestServerContext server) {
		// 直前の `treel step 10` が終わるのを待つ（実際の tick は 1 tick ずつ回る）
		context.waitTicks(20);
		long tip0 = tip(server);
		check("starts at the tip with some record", tick(server) == tip0 && tip0 - oldest(server) >= 30);
		context.takeScreenshot("10_bar_paused_tip");

		// Shift+, で 10 tick 戻る（なぞりの逆）
		shiftPress(context, InputConstants.KEY_COMMA);
		check("Shift+, goes back 10 ticks", tick(server) == tip0 - 10);
		check("clock is still stopped after a step", mode(server) == PlaybackClock.Mode.STOPPED);
		context.takeScreenshot("11_bar_paused_mid");
		// , だけなら 1 tick
		context.getInput().pressKey(InputConstants.KEY_COMMA);
		context.waitTicks(4);
		check(", alone goes back 1 tick", tick(server) == tip0 - 11);
		// Shift+. で 10 tick 進む（なぞり）。. だけなら 1 tick
		shiftPress(context, InputConstants.KEY_PERIOD);
		check("Shift+. goes forward 10 ticks (traced)", tick(server) == tip0 - 1);
		context.getInput().pressKey(InputConstants.KEY_PERIOD);
		context.waitTicks(4);
		check(". alone goes forward 1 tick", tick(server) == tip0 && tip(server) == tip0);

		// Home / End
		context.getInput().pressKey(InputConstants.KEY_HOME);
		context.waitTicks(6);
		long oldest = oldest(server);
		check("Home seeks to the oldest record", tick(server) == oldest);
		context.takeScreenshot("12_bar_paused_oldest");
		context.getInput().pressKey(InputConstants.KEY_END);
		context.waitTicks(6);
		check("End seeks to the tip", tick(server) == tip0 && tip(server) == tip0);

		// ] = 再生（記録の範囲内 = なぞり再生）。もう一度で一時停止
		context.getInput().pressKey(InputConstants.KEY_HOME);
		context.waitTicks(6);
		context.getInput().pressKey(InputConstants.KEY_RBRACKET);
		context.waitTicks(3);
		check("] starts forward playback", mode(server) == PlaybackClock.Mode.FORWARD);
		check("tracing: still inside the record", tick(server) > oldest && tick(server) < tip0);
		context.takeScreenshot("13_bar_trace");
		context.getInput().pressKey(InputConstants.KEY_RBRACKET);
		context.waitTicks(3);
		check("] again pauses", mode(server) == PlaybackClock.Mode.STOPPED);
		// [ = 逆再生（先端から）。もう一度で一時停止。一番古い位置に着くと自動で止まるので、遠い先端から始める
		context.getInput().pressKey(InputConstants.KEY_END);
		context.waitTicks(6);
		check("End before reverse", tick(server) == tip0);
		context.getInput().pressKey(InputConstants.KEY_LBRACKET);
		context.waitTicks(3);
		check("[ starts reverse playback", mode(server) == PlaybackClock.Mode.REVERSE);
		check("reverse moved back from the tip", tick(server) < tip0 && tick(server) > oldest);
		context.takeScreenshot("15_bar_reverse");
		context.getInput().pressKey(InputConstants.KEY_LBRACKET);
		context.waitTicks(3);
		check("[ again pauses", mode(server) == PlaybackClock.Mode.STOPPED);
		// ] で再生 → [ に切り替える（向きが違えば、そのまま向きを変えて始まる）
		context.getInput().pressKey(InputConstants.KEY_RBRACKET);
		context.waitTicks(2);
		context.getInput().pressKey(InputConstants.KEY_LBRACKET);
		context.waitTicks(2);
		check("[ while playing forward switches to reverse", mode(server) == PlaybackClock.Mode.REVERSE);
		context.getInput().pressKey(InputConstants.KEY_LBRACKET);
		context.waitTicks(2);
		check("paused again", mode(server) == PlaybackClock.Mode.STOPPED);

		// 先端から再生 = 計算しながら再生
		context.getInput().pressKey(InputConstants.KEY_END);
		context.waitTicks(6);
		check("back at the tip", tick(server) == tip0);
		long gameTime = gameTime(server);
		context.getInput().pressKey(InputConstants.KEY_RBRACKET);
		context.waitTicks(25);
		check("] at the tip plays while computing", mode(server) == PlaybackClock.Mode.FORWARD && tick(server) > tip0
				&& tip(server) == tick(server));
		check("computing really advanced the game", gameTime(server) > gameTime);
		context.takeScreenshot("14_bar_compute");
		context.getInput().pressKey(InputConstants.KEY_RBRACKET);
		context.waitTicks(3);
		check("paused after computing", mode(server) == PlaybackClock.Mode.STOPPED);

		// - = で速度の段階が変わり、端で止まる（既定は段階 3 = 2 t/s）
		check("default speed is index 3", speed(server) == PlaybackClock.DEFAULT_SPEED_INDEX);
		context.getInput().pressKey(InputConstants.KEY_MINUS);
		context.waitTicks(4);
		check("- lowers the speed index", speed(server) == 2);
		context.getInput().pressKey(InputConstants.KEY_EQUALS);
		context.getInput().pressKey(InputConstants.KEY_EQUALS);
		context.waitTicks(4);
		check("= raises the speed index", speed(server) == 4);
		for (int i = 0; i < PlaybackClock.SPEED_COUNT + 2; i++) {
			context.getInput().pressKey(InputConstants.KEY_EQUALS);
		}
		context.waitTicks(4);
		check("= stops at the fastest", speed(server) == PlaybackClock.SPEED_COUNT - 1);
		context.takeScreenshot("16_bar_speed_max");
		for (int i = 0; i < PlaybackClock.SPEED_COUNT + 2; i++) {
			context.getInput().pressKey(InputConstants.KEY_MINUS);
		}
		context.waitTicks(4);
		check("- stops at the slowest", speed(server) == 0);
		context.getInput().pressKey(InputConstants.KEY_EQUALS);
		context.getInput().pressKey(InputConstants.KEY_EQUALS);
		context.getInput().pressKey(InputConstants.KEY_EQUALS);
		context.waitTicks(4);
		check("speed back to the default", speed(server) == PlaybackClock.DEFAULT_SPEED_INDEX);

		// Shift+B = 分岐。B だけでは何も起きない
		long tip1 = tip(server);
		shiftPress(context, InputConstants.KEY_COMMA);
		shiftPress(context, InputConstants.KEY_COMMA);
		check("went back 20 ticks", tick(server) == tip1 - 20 && rewound(server) >= 20);
		context.getInput().pressKey(InputConstants.KEY_B);
		context.waitTicks(4);
		check("B alone does not branch", tip(server) == tip1 && rewound(server) >= 20);
		shiftPress(context, InputConstants.KEY_B);
		check("Shift+B branches (future discarded)", tip(server) == tip1 - 20 && tick(server) == tip(server) && rewound(server) == 0);

		// Shift+. で先端の先へ 10 tick（実際に計算）
		long tip2 = tip(server);
		long gameTime2 = gameTime(server);
		shiftPress(context, InputConstants.KEY_PERIOD);
		context.waitTicks(20);
		check("Shift+. beyond the tip computes 10 ticks", tick(server) == tip2 + 10 && gameTime(server) == gameTime2 + 10);

		// 隅の設定（/treel config corner）。設定は撮ったあとに右下へ戻す
		for (String corner : new String[] {"tl", "tr", "bl"}) {
			server.runCommand("treel config corner " + corner);
			context.waitTicks(3);
			context.takeScreenshot("17_bar_corner_" + corner);
		}
		server.runCommand("treel config corner br");
		context.waitTicks(3);
		check("corner setting is back to br", StepConfig.get().barCorner() == BarCorner.BOTTOM_RIGHT);
		System.out.println(TAG + "playbar checks done");
	}

	/** Shift を押しながらキーを 1 回押す（キーの処理は押した tick の終わりに Shift の状態を見る）。 */
	private static void shiftPress(ClientGameTestContext context, int key) {
		context.getInput().holdShift();
		context.getInput().pressKey(key);
		context.getInput().releaseShift();
		context.waitTicks(5);
	}

	private static <T> T onRecorder(TestServerContext server, Function<StepRecorder, T> fn) {
		return server.computeOnServer(s -> fn.apply(StepRecorder.current()));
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

	private static int rewound(TestServerContext server) {
		return onRecorder(server, StepRecorder::rewoundTicks);
	}

	private static int speed(TestServerContext server) {
		return onRecorder(server, r -> r.clock().speedIndex());
	}

	private static PlaybackClock.Mode mode(TestServerContext server) {
		return onRecorder(server, r -> r.clock().mode());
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
}
