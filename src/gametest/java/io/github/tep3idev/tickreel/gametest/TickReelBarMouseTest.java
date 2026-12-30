package io.github.tep3idev.tickreel.gametest;

import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Function;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;

import io.github.tep3idev.tickreel.CursorMode;
import io.github.tep3idev.tickreel.DisplayMode;
import io.github.tep3idev.tickreel.PlaybackBarMath;
import io.github.tep3idev.tickreel.PlaybackClock;
import io.github.tep3idev.tickreel.StatusPayload;
import io.github.tep3idev.tickreel.StepConfig;
import io.github.tep3idev.tickreel.client.PlaybackBarProbe;
import io.github.tep3idev.tickreel.client.SettingsProbe;
import io.github.tep3idev.tickreel.client.StepClientState;
import io.github.tep3idev.tickreel.client.TimelineScreen;
import io.github.tep3idev.tickreel.history.StepRecorder;

/**
 * 再生バーのマウス操作（段 5 コミット 2）の確認（./gradlew runClientGameTest）。
 * Alt を押している間だけカーソルが出る・離すと戻る・停止していないときは何もしない・別の画面が開いていれば何もしない、
 * トラックのクリックとドラッグ（記録の範囲内はドラッグ中も SEEK、先端より右は離したときに計算）、各ボタン、小さくする、
 * アクションバーとの重なりを、実際のマウス・キーの入力で確かめて撮影する。結果は "[tickreel-barmouse]" で始まる行。
 * PNG は build/run/clientGameTest/screenshots/ に出る。
 */
public class TickReelBarMouseTest implements FabricClientGameTest {
	private static final String TAG = "[tickreel-barmouse] ";
	/** 26.x のマウスの左ボタン（SDL の番号） */
	private static final int LEFT = 1;
	private static final int MIDDLE = 2;

	@Override
	public void runTest(ClientGameTestContext context) {
		if (!"ja_jp".equals(context.computeOnClient(mc -> mc.options.languageCode))) {
			context.runOnClient(mc -> {
				mc.options.languageCode = "ja_jp";
				mc.getLanguageManager().setSelected("ja_jp");
			});
			context.runOnClient(net.minecraft.client.Minecraft::reloadResourcePacks);
			context.waitTicks(40);
		}
		StepConfig.get().setCompactBar(false);

		try (TestSingleplayerContext world = context.worldBuilder().create()) {
			TestServerContext server = world.getServer();
			server.runCommand("difficulty peaceful");
			server.runCommand("gamerule advance_time false");
			server.runCommand("gamerule advance_weather false");
			context.waitTicks(20);
			server.runOnServer(s -> s.getPlayerList()
					.op(new net.minecraft.server.players.NameAndId(s.getPlayerList().getPlayers().get(0).getGameProfile())));
			context.waitTicks(5);

			StepConfig.get().setCursorMode(CursorMode.HOLD);
			altCursor(context, server);
			toggleCursor(context, server);
			bottomRow(context, server);
			track(context, server);
			buttons(context, server);
			actionBarOverlap(context, server);
			timelineSlider(context, server);

			StepConfig.get().setCompactBar(false);
			System.out.println(TAG + "ALL CHECKS PASSED");
		}
	}

	// ---- Alt を押している間のカーソル ----

	private void altCursor(ClientGameTestContext context, TestServerContext server) {
		boolean grabbed0 = context.computeOnClient(mc -> mc.mouseHandler.isMouseGrabbed());
		System.out.println(TAG + "mouse grabbed at start: " + grabbed0);

		// 停止していないときは、Alt を押しても何もしない
		context.getInput().holdAlt();
		context.waitTicks(4);
		check("Alt while running does nothing", !cursorScreen(context)
				&& context.computeOnClient(mc -> mc.mouseHandler.isMouseGrabbed()) == grabbed0);
		context.getInput().releaseAlt();
		context.waitTicks(3);

		// 停止して、記録を作る（60 tick を実際に計算）
		server.runCommand("treel freeze");
		context.waitTicks(5);
		check("frozen", server.computeOnServer(s -> s.tickRateManager().isFrozen()));
		server.runCommand("treel step 60");
		waitUntil(context, () -> !server.computeOnServer(s -> s.tickRateManager().isSteppingForward()), 200);
		context.waitTicks(5);
		check("recorded at least 60 ticks", tip(server) - oldest(server) >= 60 && tick(server) == tip(server));
		context.takeScreenshot("30_bar_no_alt");

		// 別の画面（タイムライン）が開いているときは、Alt を押しても何も起きない（その画面を優先する）
		context.getInput().pressKey(InputConstants.KEY_N);
		context.waitTicks(4);
		check("timeline screen opened", context.computeOnClient(mc -> mc.gui.screen() instanceof TimelineScreen));
		context.getInput().holdAlt();
		context.waitTicks(4);
		check("Alt does not replace another screen", context.computeOnClient(mc -> mc.gui.screen() instanceof TimelineScreen));
		context.getInput().releaseAlt();
		context.waitTicks(3);
		context.getInput().pressKey(InputConstants.KEY_N);
		context.waitTicks(4);
		check("timeline screen closed", context.computeOnClient(mc -> mc.gui.screen() == null));

		// Alt を押すとカーソルが出る（視点は動かさない）
		float yaw0 = context.computeOnClient(mc -> mc.player.getYRot());
		context.getInput().holdAlt();
		context.waitTicks(4);
		check("Alt opens the cursor screen", cursorScreen(context));
		check("mouse is released while Alt is held", !context.computeOnClient(mc -> mc.mouseHandler.isMouseGrabbed()));
		context.takeScreenshot("31_bar_alt_live");

		// 視点は動かない（カーソルを動かしても向きが変わらない）。WASD では動ける
		moveCursor(context, 300, 200);
		moveCursor(context, 100, 100);
		check("cursor moves do not turn the player", context.computeOnClient(mc -> mc.player.getYRot()) == yaw0);
		double[] p0 = context.computeOnClient(mc -> new double[] {mc.player.getX(), mc.player.getZ()});
		context.getInput().holdKeyFor(o -> o.keyUp, 12);
		context.waitTicks(3);
		double[] p1 = context.computeOnClient(mc -> new double[] {mc.player.getX(), mc.player.getZ()});
		double moved = Math.hypot(p1[0] - p0[0], p1[1] - p0[1]);
		System.out.println(TAG + "walked " + moved + " blocks while Alt was held");
		check("WASD still moves the player while Alt is held", moved > 0.5);
		check("cursor screen is still open after walking", cursorScreen(context));

		// このモッドのキー（M, . , など）もそのまま効く
		long t0 = tick(server);
		context.getInput().pressKey(InputConstants.KEY_COMMA);
		context.waitTicks(4);
		check("', ' works while Alt is held", tick(server) == t0 - 1);
		context.getInput().pressKey(InputConstants.KEY_PERIOD);
		context.waitTicks(4);
		check("'.' works while Alt is held", tick(server) == t0);

		// 押せるボタンにマウスを乗せると強調と tooltip が出る
		hover(context, "REVERSE");
		context.waitTicks(3);
		context.takeScreenshot("32_bar_hover_tooltip");

		// 離すと戻る（掴み直す）
		context.getInput().releaseAlt();
		context.waitTicks(4);
		check("releasing Alt closes the cursor screen", !cursorScreen(context)
				&& context.computeOnClient(mc -> mc.gui.screen() == null));
		check("mouse is grabbed again after releasing Alt", context.computeOnClient(mc -> mc.mouseHandler.isMouseGrabbed()) == grabbed0);

		// Alt を押している間に別の画面が開いたら、そちらが優先される（壊れない）
		context.getInput().holdAlt();
		context.waitTicks(4);
		check("cursor screen opened again", cursorScreen(context));
		context.runOnClient(mc -> mc.gui.setScreen(new net.minecraft.client.gui.screens.ChatScreen("", false)));
		context.waitTicks(3);
		check("another screen takes over", context.computeOnClient(mc -> mc.gui.screen() instanceof net.minecraft.client.gui.screens.ChatScreen));
		context.getInput().releaseAlt();
		context.waitTicks(4);
		check("the other screen stays after releasing Alt", context.computeOnClient(mc -> mc.gui.screen() instanceof net.minecraft.client.gui.screens.ChatScreen));
		context.runOnClient(mc -> mc.gui.setScreen(null));
		context.waitTicks(3);
		check("no cursor screen is left over", !cursorScreen(context));

		// Esc で閉じても、Alt を押したままでは開き直さない。離して押し直すと開く
		context.getInput().holdAlt();
		context.waitTicks(4);
		check("cursor screen before Esc", cursorScreen(context));
		context.getInput().pressKey(InputConstants.KEY_ESCAPE);
		context.waitTicks(4);
		check("Esc closes the cursor screen and it does not reopen while Alt is held", context.computeOnClient(mc -> mc.gui.screen() == null));
		context.getInput().releaseAlt();
		context.waitTicks(3);
		context.getInput().holdAlt();
		context.waitTicks(4);
		check("pressing Alt again reopens it", cursorScreen(context));
		context.getInput().releaseAlt();
		context.waitTicks(4);
		check("closed again", !cursorScreen(context));
	}

	// ---- 切り替えモード ----

	private void toggleCursor(ClientGameTestContext context, TestServerContext server) {
		StepConfig config = StepConfig.get();
		DisplayMode first = DisplayMode.byNumber(1);
		boolean firstOn = config.modeOn(first);

		// 押している間モードで、停止していないときに押した分は、後で切り替えにしても効かない
		server.runCommand("tick unfreeze");
		context.waitTicks(5);
		tapAlt(context);
		config.setCursorMode(CursorMode.TOGGLE);
		server.runCommand("treel freeze");
		context.waitTicks(5);
		check("toggle: an earlier press in hold mode does not open it later", !cursorScreen(context));

		// 停止していないときに押しても、後から開かない（キーリピートの押下回数が来ても同じ）
		server.runCommand("tick unfreeze");
		context.waitTicks(5);
		context.getInput().holdAlt();
		context.waitTicks(3);
		check("toggle: Alt while running does nothing", !cursorScreen(context));
		server.runCommand("treel freeze");
		context.waitTicks(5);
		repeatAlt(context);
		check("toggle: a held Alt does not open it after freezing", !cursorScreen(context));
		context.getInput().releaseAlt();
		context.waitTicks(3);

		// 開く・離しても開いたまま・もう一度押して離すと閉じる
		context.getInput().holdAlt();
		context.waitTicks(4);
		check("toggle: pressing Alt opens it", cursorScreen(context));
		context.getInput().releaseAlt();
		context.waitTicks(4);
		check("toggle: it stays open after release", cursorScreen(context)
				&& !context.computeOnClient(mc -> mc.mouseHandler.isMouseGrabbed()));
		context.takeScreenshot("41_toggle_live_ja");
		context.getInput().holdAlt();
		context.waitTicks(4);
		check("toggle: it is still open while Alt is pressed again", cursorScreen(context));
		context.getInput().releaseAlt();
		context.waitTicks(4);
		check("toggle: the second release closes it", !cursorScreen(context));
		context.takeScreenshot("42_toggle_idle_ja");

		// tick の間の素早い押下も拾う
		tapAlt(context);
		check("toggle: a quick tap opens it", cursorScreen(context));
		tapAlt(context);
		check("toggle: a quick tap closes it", !cursorScreen(context));

		// Esc で閉じる。Alt を押したままでは（キーリピートが来ても）開き直さない
		context.getInput().holdAlt();
		context.waitTicks(4);
		context.getInput().pressKey(InputConstants.KEY_ESCAPE);
		context.waitTicks(3);
		repeatAlt(context);
		check("toggle: Esc closes it and a held Alt does not reopen it", context.computeOnClient(mc -> mc.gui.screen() == null));
		context.getInput().releaseAlt();
		context.waitTicks(3);

		// Alt+数字: 閉じていたなら離すと閉じる
		context.getInput().holdAlt();
		context.waitTicks(4);
		context.getInput().pressKey(InputConstants.KEY_1);
		context.waitTicks(3);
		check("toggle: Alt+1 switches the mode", config.modeOn(first) != firstOn && cursorScreen(context));
		context.getInput().releaseAlt();
		context.waitTicks(4);
		check("toggle: Alt+1 from closed ends closed", !cursorScreen(context));

		// 開いていたなら離しても開いたまま。Alt を押していない数字は何もしない
		tapAlt(context);
		context.getInput().pressKey(InputConstants.KEY_1);
		context.waitTicks(3);
		check("toggle: a digit without Alt does not switch the mode", config.modeOn(first) != firstOn && cursorScreen(context));
		context.getInput().holdAlt();
		context.waitTicks(3);
		context.getInput().pressKey(InputConstants.KEY_1);
		context.waitTicks(3);
		context.getInput().releaseAlt();
		context.waitTicks(4);
		check("toggle: Alt+1 while open stays open", config.modeOn(first) == firstOn && cursorScreen(context));

		// 停止が解けると閉じ、停止し直しても開かない
		context.getInput().pressKey(InputConstants.KEY_M);
		context.waitTicks(6);
		check("toggle: resuming closes it", !server.computeOnServer(s -> s.tickRateManager().isFrozen()) && !cursorScreen(context));
		server.runCommand("treel freeze");
		context.waitTicks(5);
		check("toggle: it does not come back after freezing again", !cursorScreen(context));

		// 別の画面が開いているときに押しても、後から開かない
		context.getInput().pressKey(InputConstants.KEY_N);
		context.waitTicks(4);
		tapAlt(context);
		check("toggle: Alt does not replace another screen", context.computeOnClient(mc -> mc.gui.screen() instanceof TimelineScreen));
		context.getInput().pressKey(InputConstants.KEY_N);
		context.waitTicks(4);
		check("toggle: nothing opens after the other screen closes", context.computeOnClient(mc -> mc.gui.screen() == null));

		// ⚙ から設定画面を開いて閉じたら、ゲームに戻る（Alt を押したままでも開き直さない）
		context.getInput().holdAlt();
		context.waitTicks(4);
		click(context, "SETTINGS");
		check("toggle: the gear opens the settings screen", context.computeOnClient(SettingsProbe::isOpen));
		context.getInput().pressKey(InputConstants.KEY_ESCAPE);
		context.waitTicks(5);
		repeatAlt(context);
		check("toggle: closing the settings returns to the game", context.computeOnClient(mc -> mc.gui.screen() == null));
		context.getInput().releaseAlt();
		context.waitTicks(4);
		check("toggle: releasing Alt afterwards opens nothing", context.computeOnClient(mc -> mc.gui.screen() == null));

		// ウィンドウのフォーカスが外れたら閉じる
		setFocused(context, true);
		tapAlt(context);
		check("toggle: open before losing focus", cursorScreen(context));
		setFocused(context, false);
		context.waitTicks(3);
		check("toggle: losing focus closes it", !cursorScreen(context));
		setFocused(context, true);
		context.runOnClient(mc -> mc.gui.setScreen(null));
		context.waitTicks(3);

		// マウスのボタン（中）に割り当てた場合
		bindCursor(context, InputConstants.Type.MOUSE.getOrCreate(MIDDLE));
		context.getInput().holdMouse(MIDDLE);
		context.waitTicks(4);
		context.getInput().releaseMouse(MIDDLE);
		context.waitTicks(4);
		check("toggle (mouse button): opens and stays open", cursorScreen(context));
		context.getInput().pressMouse(MIDDLE);
		context.waitTicks(4);
		check("toggle (mouse button): the second press closes it", !cursorScreen(context));
		config.setCursorMode(CursorMode.HOLD);
		context.getInput().holdMouse(MIDDLE);
		context.waitTicks(4);
		check("hold (mouse button): open while held", cursorScreen(context));
		context.getInput().releaseMouse(MIDDLE);
		context.waitTicks(4);
		check("hold (mouse button): release closes it", !cursorScreen(context));
		bindCursor(context, null);

		// 案内の文言（英語・320x240）と設定画面（日英・320x240）の撮影
		config.setCursorMode(CursorMode.TOGGLE);
		context.getInput().resizeWindow(640, 480);
		GameTestSupport.setGuiScale(context, 2);
		for (String lang : new String[] {"en_us", "ja_jp"}) {
			GameTestSupport.setLanguage(context, lang);
			context.takeScreenshot("43_toggle_idle_320_" + lang);
			tapAlt(context);
			check("toggle: open for the screenshot " + lang, cursorScreen(context));
			context.takeScreenshot("44_toggle_live_320_" + lang);
			tapAlt(context);
			context.runOnClient(SettingsProbe::open);
			context.waitTicks(4);
			int[] done = context.computeOnClient(mc -> SettingsProbe.button(mc, "DONE"));
			int guiH = context.computeOnClient(mc -> mc.getWindow().getGuiScaledHeight());
			check("settings fit in 320x240 (" + lang + "): done bottom " + (done[1] + done[3]) + " / " + guiH,
					guiH == 240 && done[1] + done[3] <= guiH);
			context.takeScreenshot("45_settings_320_" + lang);
			context.getInput().pressKey(InputConstants.KEY_ESCAPE);
			context.waitTicks(4);
		}
		GameTestSupport.setGuiScale(context, 0);
		context.getInput().resizeWindow(854, 480);
		context.waitTicks(4);

		// 押している間に戻すと、今までどおり
		config.setCursorMode(CursorMode.HOLD);
		context.getInput().holdAlt();
		context.waitTicks(4);
		check("back to hold: open while held", cursorScreen(context));
		context.getInput().releaseAlt();
		context.waitTicks(4);
		check("back to hold: release closes it", !cursorScreen(context));
		config.setMode(first, firstOn);
	}

	// ---- バーの一番下の段の案内の文と、時間の帯の説明 ----

	private void bottomRow(ClientGameTestContext context, TestServerContext server) {
		StepConfig config = StepConfig.get();

		// カーソルを出すキーがマウスのボタン（中）の場合。「Alt+数字」の説明は、割り当てたキーの名前で出る
		bindCursor(context, InputConstants.Type.MOUSE.getOrCreate(MIDDLE));
		String keyName = context.computeOnClient(mc -> InputConstants.Type.MOUSE.getOrCreate(MIDDLE).getDisplayName().getString());
		String tip = context.computeOnClient(mc -> PlaybackBarProbe.chipTooltip(1));
		check("mode tooltip names the bound key: " + tip, tip.contains(keyName + "+1") && !tip.contains("Alt"));
		bindCursor(context, null);

		// バーに出さない記録の数と最新の tick は、時間の帯の説明に出る
		StatusPayload status = status(context);
		List<String> lines = context.computeOnClient(mc -> PlaybackBarProbe.trackTooltip());
		check("the track tooltip has the record count and the latest tick " + lines,
				lines.stream().anyMatch(l -> l.contains(status.recorded() + "/" + status.capacity()))
						&& lines.stream().anyMatch(l -> l.endsWith(" " + status.tip())));

		// 案内の文が、日英の 4 通りでバーに収まる。撮影
		for (String lang : new String[] {"en_us", "ja_jp"}) {
			GameTestSupport.setLanguage(context, lang);
			for (boolean toggle : new boolean[] {false, true}) {
				for (boolean live : new boolean[] {false, true}) {
					int space = context.computeOnClient(mc -> PlaybackBarProbe.hintSpace(mc, live, toggle));
					int width = context.computeOnClient(mc -> PlaybackBarProbe.bar(mc)[2]);
					check("hint fits " + lang + " toggle=" + toggle + " live=" + live + ": space " + space + ", bar width " + width, space >= 0);
				}
				config.setCursorMode(toggle ? CursorMode.TOGGLE : CursorMode.HOLD);
				String name = "47_cursor_" + (toggle ? "toggle" : "hold");
				context.takeScreenshot(name + "_idle_" + lang);
				context.getInput().holdAlt();
				context.waitTicks(4);
				int[] track = context.computeOnClient(PlaybackBarProbe::track);
				moveCursor(context, track[0] + track[2] / 2.0, track[1] + track[3] / 2.0);
				context.waitTicks(3);
				context.takeScreenshot(name + "_live_" + lang);
				context.getInput().releaseAlt();
				context.waitTicks(4);
				if (toggle) {
					tapAlt(context);
				}
				check("closed after the screenshot " + lang, !cursorScreen(context));
			}
		}
		config.setCursorMode(CursorMode.HOLD);
	}

	private static void tapAlt(ClientGameTestContext context) {
		context.getInput().pressKey(InputConstants.KEY_LALT);
		context.waitTicks(4);
	}

	/** キーリピートで vanilla が数える押下回数を足す（テストの入力はリピートを出さないので）。 */
	private static void repeatAlt(ClientGameTestContext context) {
		context.runOnClient(mc -> KeyMapping.click(InputConstants.Type.KEYBOARD.getOrCreate(InputConstants.KEY_LALT)));
		context.waitTicks(3);
	}

	/** ウィンドウのフォーカスの出入り（gametest は onFocus を止めているので、フィールドをリフレクションで直接書く）。 */
	private static void setFocused(ClientGameTestContext context, boolean focused) {
		context.runOnClient(mc -> {
			try {
				var field = mc.getWindow().getClass().getDeclaredField("focused");
				field.setAccessible(true);
				field.setBoolean(mc.getWindow(), focused);
			} catch (ReflectiveOperationException e) {
				throw new AssertionError(e);
			}
		});
		context.waitTicks(3);
	}

	/** カーソルを出すキーの割り当てを変える（null で既定に戻す）。 */
	private static void bindCursor(ClientGameTestContext context, InputConstants.Key key) {
		context.runOnClient(mc -> {
			for (KeyMapping mapping : mc.options.keyMappings) {
				if (mapping.getName().equals("key.tickreel.cursor")) {
					mapping.setKey(key != null ? key : mapping.getDefaultKey());
				}
			}
			KeyMapping.resetMapping();
		});
		context.waitTicks(3);
	}

	// ---- トラックのクリック・ドラッグ ----

	private void track(ClientGameTestContext context, TestServerContext server) {
		context.getInput().holdAlt();
		context.waitTicks(4);
		check("cursor screen open for the track checks", cursorScreen(context));
		StatusPayload st = status(context);
		long oldest = st.oldest();
		long tip = st.tip();
		long viewEnd = PlaybackBarMath.viewEnd(oldest, tip);
		int[] tr = context.computeOnClient(PlaybackBarProbe::track);

		// クリック: その位置の tick へ（SEEK）
		long mid = oldest + (tip - oldest) / 2;
		double midX = tr[0] + PlaybackBarMath.pixel(mid, oldest, viewEnd, tr[2]);
		long expectMid = PlaybackBarMath.tickAt(midX - tr[0], tr[2], oldest, viewEnd);
		int sends0 = PlaybackBarProbe.seekSends();
		moveCursor(context, midX, tr[1] + tr[3] / 2.0);
		context.getInput().pressMouse(LEFT);
		context.waitTicks(4);
		check("click on the track seeks there (" + expectMid + ")", tick(server) == expectMid);
		check("a click sends exactly one SEEK", PlaybackBarProbe.seekSends() - sends0 == 1);
		context.takeScreenshot("33_bar_track_click");

		// ドラッグ（記録の範囲内）: 押したまま動かすと、離す前でも目標へ動く
		double x1 = tr[0] + PlaybackBarMath.pixel(oldest + (tip - oldest) / 4, oldest, viewEnd, tr[2]);
		long expect1 = PlaybackBarMath.tickAt(x1 - tr[0], tr[2], oldest, viewEnd);
		double y = tr[1] + tr[3] / 2.0;
		moveCursor(context, midX, y);
		context.getInput().holdMouse(LEFT);
		context.waitTicks(3);
		int sendsDrag0 = PlaybackBarProbe.seekSends();
		int steps = 12;
		for (int i = 1; i <= steps; i++) {
			moveCursor(context, midX + (x1 - midX) * i / steps, y);
		}
		context.waitTicks(3);
		check("dragging inside the record moves before release (" + expect1 + ")", tick(server) == expect1);
		int dragSends = PlaybackBarProbe.seekSends() - sendsDrag0;
		System.out.println(TAG + "SEEK sends while dragging 12 moves: " + dragSends);
		check("drag sends are throttled (at most one per tick)", dragSends >= 1 && dragSends <= steps + 3);
		context.getInput().releaseMouse(LEFT);
		context.waitTicks(4);
		check("release keeps the target", tick(server) == expect1);

		// 先端より右へのドラッグ: ドラッグ中は計算しない（目標だけ見せる）。離したときに計算する
		long tipBefore = tip(server);
		long gameTimeBefore = gameTime(server);
		double xr = tr[0] + tr[2] - 3;
		long beyond = PlaybackBarMath.tickAt(xr - tr[0], tr[2], oldest, viewEnd);
		check("the right end of the track is beyond the tip", beyond > tipBefore);
		moveCursor(context, x1, y);
		context.getInput().holdMouse(LEFT);
		context.waitTicks(3);
		moveCursor(context, xr, y);
		context.waitTicks(5);
		check("dragging beyond the tip does not compute", tip(server) == tipBefore && gameTime(server) == gameTimeBefore);
		check("the knob stays inside the record while dragging beyond", tick(server) <= tipBefore);
		context.takeScreenshot("34_bar_drag_ghost");
		context.getInput().releaseMouse(LEFT);
		waitUntil(context, () -> tip(server) >= beyond && !server.computeOnServer(s -> s.tickRateManager().isSteppingForward()), 300);
		context.waitTicks(5);
		check("release beyond the tip computes up to the target (" + beyond + ")", tick(server) == beyond && tip(server) == beyond);
		check("game time advanced by the computed ticks", gameTime(server) - gameTimeBefore == beyond - tipBefore);
		context.takeScreenshot("35_bar_after_compute");

		context.getInput().releaseAlt();
		context.waitTicks(4);
	}

	// ---- ボタン ----

	private void buttons(ClientGameTestContext context, TestServerContext server) {
		context.getInput().holdAlt();
		context.waitTicks(4);
		check("cursor screen open for the button checks", cursorScreen(context));

		// ⏮ / ⏭
		click(context, "FIRST");
		check("FIRST seeks to the oldest", tick(server) == oldest(server));
		click(context, "LAST");
		check("LAST seeks to the tip", tick(server) == tip(server));

		// ◀◀（逆再生）。同じ向きでもう一度で一時停止
		click(context, "REVERSE");
		check("REVERSE starts reverse playback", mode(server) == PlaybackClock.Mode.REVERSE);
		context.takeScreenshot("36_bar_reverse_button");
		click(context, "REVERSE");
		check("REVERSE again pauses", mode(server) == PlaybackClock.Mode.STOPPED);

		// ▶▶（再生）。記録の範囲内はなぞり、もう一度で一時停止
		click(context, "FIRST");
		click(context, "PLAY");
		check("PLAY starts forward playback", mode(server) == PlaybackClock.Mode.FORWARD && tick(server) > oldest(server));
		click(context, "PLAY");
		check("PLAY again pauses", mode(server) == PlaybackClock.Mode.STOPPED);

		// 先端から再生 = 計算しながら。⏸ で止める
		click(context, "LAST");
		long gt = gameTime(server);
		click(context, "PLAY");
		context.waitTicks(20);
		check("PLAY at the tip computes while playing", mode(server) == PlaybackClock.Mode.FORWARD && gameTime(server) > gt);
		click(context, "PAUSE");
		check("PAUSE stops the clock", mode(server) == PlaybackClock.Mode.STOPPED);

		// ◀| |▶（±1、Shift で 10）
		long t = tick(server);
		click(context, "BACK");
		check("BACK goes back 1 tick", tick(server) == t - 1);
		click(context, "FORWARD");
		check("FORWARD goes forward 1 tick", tick(server) == t);
		context.getInput().holdShift();
		click(context, "BACK");
		check("Shift+BACK goes back 10 ticks", tick(server) == t - 10);
		click(context, "FORWARD");
		check("Shift+FORWARD goes forward 10 ticks", tick(server) == t);
		context.getInput().releaseShift();
		context.waitTicks(2);

		// 速度 − +
		int speed = speed(server);
		click(context, "SPEED_UP");
		check("SPEED_UP raises the speed index", speed(server) == speed + 1);
		click(context, "SPEED_DOWN");
		check("SPEED_DOWN lowers the speed index", speed(server) == speed);

		// ⑂ 分岐（戻した状態で。先端では押せない）
		click(context, "BACK");
		click(context, "BACK");
		check("went back 2 ticks", rewound(server) == 2);
		click(context, "BRANCH");
		check("BRANCH discards the future", rewound(server) == 0 && tip(server) == tick(server));

		// ▭ 小さくする（設定に残る）
		check("bar is not compact at first", !StepConfig.get().compactBar());
		click(context, "COMPACT");
		check("COMPACT makes the bar smaller and saves it", StepConfig.get().compactBar()
				&& context.computeOnClient(PlaybackBarProbe::track) == null);
		context.takeScreenshot("37_bar_compact");
		hover(context, "PLAY");
		context.waitTicks(3);
		context.takeScreenshot("38_bar_compact_hover");
		click(context, "BACK");
		check("buttons still work in the compact bar", rewound(server) == 1);
		click(context, "COMPACT");
		check("COMPACT again restores the bar", !StepConfig.get().compactBar() && context.computeOnClient(PlaybackBarProbe::track) != null);

		// 再開（M と同じ）。停止が解けると、Alt を押したままでも画面は閉じる
		click(context, "RESUME");
		context.waitTicks(6);
		check("RESUME unfreezes the world", !server.computeOnServer(s -> s.tickRateManager().isFrozen()));
		check("the cursor screen closes when the bar is hidden", !cursorScreen(context));
		context.getInput().releaseAlt();
		context.waitTicks(4);
		context.takeScreenshot("39_bar_resumed_pill");
		// 戻す（以降の確認のため、また停止する）
		server.runCommand("treel freeze");
		context.waitTicks(5);
		check("frozen again", server.computeOnServer(s -> s.tickRateManager().isFrozen()));
	}

	// ---- アクションバーとの重なり ----

	private void actionBarOverlap(ClientGameTestContext context, TestServerContext server) {
		// 長いアクションバー（再生のメッセージ）を出して、バーに隠れていないところを撮る
		context.getInput().pressKey(InputConstants.KEY_RBRACKET);
		context.waitTicks(4);
		context.takeScreenshot("40_bar_actionbar_clear");
		context.getInput().pressKey(InputConstants.KEY_RBRACKET);
		context.waitTicks(3);
		int[] bar = context.computeOnClient(PlaybackBarProbe::bar);
		int guiH = context.computeOnClient(mc -> mc.getWindow().getGuiScaledHeight());
		// アクションバーの文字は下から 61〜74 px。バーの下端はその上にある（隅に寄せたまま持ち上がっているとき）
		System.out.println(TAG + "bar bounds " + java.util.Arrays.toString(bar) + " guiH " + guiH);
		check("the bar is above the action bar text", bar[1] + bar[3] <= guiH - 74 || bar[1] + bar[3] >= guiH - 6);
	}

	// ---- タイムライン画面（N）のスライダー ----

	private void timelineSlider(ClientGameTestContext context, TestServerContext server) {
		// スライダーの確認は TickReelRewindTest（離したときに SEEK を送る）。ここでは画面を開いて閉じるだけ
		context.getInput().pressKey(InputConstants.KEY_N);
		context.waitTicks(4);
		check("timeline screen opens", context.computeOnClient(mc -> mc.gui.screen() instanceof TimelineScreen));
		int sends0 = PlaybackBarProbe.seekSends();
		long t = tick(server);
		long target = Math.max(oldest(server), t - 5);
		context.runOnClient(mc -> ((TimelineScreen) mc.gui.screen()).requestTick(target));
		context.waitTicks(5);
		check("the timeline sends one SEEK and reaches the tick", PlaybackBarProbe.seekSends() - sends0 == 1 && tick(server) == target);
		context.getInput().pressKey(InputConstants.KEY_N);
		context.waitTicks(3);
	}

	// ---- 補助 ----

	private static boolean cursorScreen(ClientGameTestContext context) {
		return context.computeOnClient(PlaybackBarProbe::cursorScreenOpen);
	}

	private static StatusPayload status(ClientGameTestContext context) {
		return context.computeOnClient(mc -> StepClientState.status());
	}

	/** カーソルを GUI 座標へ動かして 1 tick 待つ。 */
	private static void moveCursor(ClientGameTestContext context, double guiX, double guiY) {
		double scale = context.computeOnClient(mc -> (double) mc.getWindow().getGuiScale());
		context.getInput().setCursorPos(guiX * scale, guiY * scale);
		context.waitTick();
	}

	private static void hover(ClientGameTestContext context, String button) {
		int[] r = context.computeOnClient(mc -> PlaybackBarProbe.button(mc, button));
		moveCursor(context, r[0] + r[2] / 2.0, r[1] + r[3] / 2.0);
	}

	private static void click(ClientGameTestContext context, String button) {
		hover(context, button);
		context.getInput().pressMouse(LEFT);
		context.waitTicks(4);
	}

	private static void waitUntil(ClientGameTestContext context, BooleanSupplier condition, int maxTicks) {
		for (int i = 0; i < maxTicks; i++) {
			if (condition.getAsBoolean()) {
				return;
			}
			context.waitTick();
		}
		throw new AssertionError("timed out waiting for a condition");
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
