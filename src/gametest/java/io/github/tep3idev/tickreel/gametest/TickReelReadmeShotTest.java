package io.github.tep3idev.tickreel.gametest;

import static io.github.tep3idev.tickreel.gametest.GameTestSupport.defaultModes;
import static io.github.tep3idev.tickreel.gametest.GameTestSupport.drawn;
import static io.github.tep3idev.tickreel.gametest.GameTestSupport.freeze;
import static io.github.tep3idev.tickreel.gametest.GameTestSupport.look;
import static io.github.tep3idev.tickreel.gametest.GameTestSupport.only;
import static io.github.tep3idev.tickreel.gametest.GameTestSupport.prepareShotWorld;
import static io.github.tep3idev.tickreel.gametest.GameTestSupport.setGuiScale;
import static io.github.tep3idev.tickreel.gametest.GameTestSupport.setLanguage;
import static io.github.tep3idev.tickreel.gametest.GameTestSupport.shot;
import static io.github.tep3idev.tickreel.gametest.GameTestSupport.stepOne;

import java.util.Arrays;
import java.util.Locale;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;

import io.github.tep3idev.tickreel.BarCorner;
import io.github.tep3idev.tickreel.DisplayMode;
import io.github.tep3idev.tickreel.StepConfig;
import io.github.tep3idev.tickreel.client.CheatSheetProbe;
import io.github.tep3idev.tickreel.client.OverlayProbe;
import io.github.tep3idev.tickreel.client.SettingsProbe;

/**
 * README の画像の撮影（./gradlew runClientGameTest -Pgametest=shots。指定なしでは流れない）。ピストンドア（{@link StudyCircuits} の 3x3 と、{@link DemoCircuits} の 2x2）を写す。
 * 1920x1080 の日本語（ja_jp）と英語（en_us）で、build/run/clientGameTest/screenshots/ の readme_*.png に出る。
 * docs/images/ へは、先頭の readme_ を取った名前で写す。
 * <ul>
 * <li>overview: SacredRedstone の 3x3 ドアが開く途中を南（裏）から。変化順・予約の残り・出来事の一覧・再生バー</li>
 * <li>settings: 同じ場面の上に設定画面</li>
 * <li>cheatsheet・cheatsheet_modes: 同じ場面の上にチートシートの 1 ページ目と 2 ページ目</li>
 * <li>power: 閉じた 2x2 ドアの通電と方向</li>
 * <li>flow: 2x2 ドアのレバーを切った tick の更新</li>
 * </ul>
 * どの画像も、実際に 1 tick 進めた直後（記録をなぞって移った直後ではない）の画面。
 */
public class TickReelReadmeShotTest implements FabricClientGameTest {
	private static final GameTestSupport T = new GameTestSupport("[tickreel-readme] ");
	/** overview で撮る、3x3 ドアのレバーを切ってからの tick。戸が半分開き、上の 2 段ピストンが中央の列を押し出す途中 */
	private static final int OVERVIEW_TICK = 17;
	/** 目の位置と、見る点（どちらも回路の原点からの相対） */
	static final double[] OVERVIEW_CAMERA = {3.5, 4.8, 8.5, 3.5, 4, 0.5};
	static final double[] DOOR_2X2_CAMERA = {1, 4.2, -4.2, 1, 0, -0.9};

	@Override
	public void runTest(ClientGameTestContext context) {
		setLanguage(context, "ja_jp");
		StepConfig config = StepConfig.get();
		config.setCompactBar(false);
		config.setBarCorner(BarCorner.BOTTOM_RIGHT);
		config.setLogFolded(false);
		defaultModes();
		context.getInput().resizeWindow(1920, 1080);
		// 既定の自動だと 1920x1080 で 3 倍になり、パネルが画面の半分を覆う
		setGuiScale(context, 2);

		door3x3Shots(context);
		door2x2Shots(context);

		setGuiScale(context, 0);
		context.getInput().resizeWindow(854, 480);
		context.waitTicks(5);
		T.log("ALL CHECKS PASSED");
	}

	/** overview・settings・cheatsheet。 */
	private void door3x3Shots(ClientGameTestContext context) {
		try (TestSingleplayerContext world = context.worldBuilder().create()) {
			TestServerContext server = world.getServer();
			prepareShotWorld(context, server);
			// 原点を (0, 0, 0) にすると、一覧に出る座標が解説の（列, 高さ）と同じになる
			look(server, BlockPos.ZERO, OVERVIEW_CAMERA);
			context.waitTicks(40);
			DemoCircuits.Door door = StudyCircuits.buildSacred3x3(context, server, BlockPos.ZERO);
			freeze(context, server);
			// 通電と方向は power の画像で見せる。ここで出すと、ワイヤーの数字が変化順の番号に重なる
			only(DisplayMode.ORDER, DisplayMode.SCHEDULE, DisplayMode.RANDOM, DisplayMode.BUD);
			DemoCircuits.pullLever(server, door);
			context.waitTicks(2);
			for (int i = 1; i <= OVERVIEW_TICK; i++) {
				stepOne(context, server);
			}
			context.waitTicks(8);
			T.check("overview: the door is half way (neither open nor closed)",
					server.computeOnServer(s -> !door.isOpen(s.overworld()) && !door.isClosed(s.overworld())));
			int order = drawn(context, "ORDER");
			int schedule = drawn(context, "SCHEDULE");
			T.check("overview: numbered changes (" + order + ") and countdowns (" + schedule + ") are drawn", order >= 1 && schedule >= 1);
			T.check("overview: the log is shown", context.computeOnClient(OverlayProbe::logShown));
			shotBothLanguages(context, "readme_overview", "readme_settings");
			cheatSheetShots(context);
		}
	}

	/** power と flow。 */
	private void door2x2Shots(ClientGameTestContext context) {
		try (TestSingleplayerContext world = context.worldBuilder().create()) {
			TestServerContext server = world.getServer();
			BlockPos origin = prepareShotWorld(context, server);
			look(server, origin, DOOR_2X2_CAMERA);
			DemoCircuits.Door door = DemoCircuits.buildDoor2x2(context, server, origin);
			freeze(context, server);
			// ログは見出しだけにする。開いていると、近くから写した回路の左側を隠す
			StepConfig.get().setLogFolded(true);

			only(DisplayMode.POWER, DisplayMode.DIRECTION);
			context.waitTicks(8);
			T.check("power: the door is closed", server.computeOnServer(s -> door.isClosed(s.overworld())));
			T.check("power: power and direction are drawn", drawn(context, "POWER") > 0 && drawn(context, "DIRECTION") > 0);
			shotBothLanguages(context, "readme_power", null);

			only(DisplayMode.FLOW);
			DemoCircuits.pullLever(server, door);
			context.waitTicks(2);
			stepOne(context, server);
			context.waitTicks(8);
			T.check("flow: updates are drawn", drawn(context, "FLOW") > 0);
			shotBothLanguages(context, "readme_flow", null);

			StepConfig.get().setLogFolded(false);
			defaultModes();
		}
	}

	/**
	 * いまの画面を日本語と英語で撮って、日本語に戻す。settings を渡すと、続けて同じ言語の設定画面も撮る（設定は既定のまま:
	 * 半径 4・長さ 600・メモリ 256・表示モードは既定）。
	 */
	private void shotBothLanguages(ClientGameTestContext context, String name, String settings) {
		for (String code : new String[] {"ja_jp", "en_us"}) {
			String lang = code.substring(0, 2);
			if (!"ja".equals(lang)) {
				setLanguage(context, code);
			}
			shot(context, name + "_" + lang);
			if (settings != null) {
				DisplayMode[] shown = Arrays.stream(DisplayMode.values()).filter(StepConfig.get()::modeOn).toArray(DisplayMode[]::new);
				defaultModes();
				// 倍率 2 だと画面に対して小さく写る
				setGuiScale(context, 3);
				// タブごとに撮る（記録のタブは _view・_keys を付けない）
				for (String tab : new String[] {"RECORD", "VIEW", "KEYS"}) {
					// キー操作は行が多いので、全部が写るようにウィンドウを縦に広げる（文字の大きさはほかと同じ）
					context.getInput().resizeWindow(1920, "KEYS".equals(tab) ? 1140 : 1080);
					setGuiScale(context, 3);
					context.runOnClient(mc -> SettingsProbe.open(mc, tab));
					// 前のテストが残したカーソルがボタンの上にあると、説明（ツールチップ）が写る
					context.getInput().setCursorPos(0, 0);
					context.waitTicks(5);
					T.check("the settings screen is open (" + lang + " " + tab + ")", context.computeOnClient(SettingsProbe::isOpen));
					shot(context, settings + ("RECORD".equals(tab) ? "" : "_" + tab.toLowerCase(Locale.ROOT)) + "_" + lang);
				}
				context.runOnClient(mc -> mc.gui.setScreen(null));
				context.getInput().resizeWindow(1920, 1080);
				setGuiScale(context, 2);
				only(shown);
			}
		}
		setLanguage(context, "ja_jp");
	}

	/** チートシートの 2 ページを日本語と英語で撮る（何も選んでいないとき）。 */
	private void cheatSheetShots(ClientGameTestContext context) {
		for (String code : new String[] {"ja_jp", "en_us"}) {
			String lang = code.substring(0, 2);
			setLanguage(context, code);
			context.runOnClient(CheatSheetProbe::open);
			context.getInput().setCursorPos(0, 0);
			context.waitTicks(5);
			T.check("the cheat sheet shows the explanations beside the bar (" + lang + ")",
					context.computeOnClient(CheatSheetProbe::isOpen)
							&& "aligned".equals(context.computeOnClient(CheatSheetProbe::arrangement)));
			shot(context, "readme_cheatsheet_" + lang);
			// 2 ページ目のボタンを押す
			int[] tab = context.computeOnClient(CheatSheetProbe::boxes).get("tab.overlays");
			double scale = context.computeOnClient(mc -> (double) mc.getWindow().getGuiScale());
			context.getInput().setCursorPos((tab[0] + tab[2] / 2.0) * scale, (tab[1] + tab[3] / 2.0) * scale);
			context.waitTick();
			context.getInput().pressMouse(1);
			context.waitTicks(3);
			context.getInput().setCursorPos(0, 0);
			context.waitTicks(5);
			T.check("the second page of the cheat sheet is shown (" + lang + ")",
					context.computeOnClient(CheatSheetProbe::page) == 2);
			shot(context, "readme_cheatsheet_modes_" + lang);
			context.runOnClient(mc -> mc.gui.setScreen(null));
			context.waitTicks(3);
		}
		setLanguage(context, "ja_jp");
	}
}
