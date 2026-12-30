package io.github.tep3idev.tickreel.gametest;

import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.resources.language.I18n;

import io.github.tep3idev.tickreel.CursorMode;
import io.github.tep3idev.tickreel.StepConfig;
import io.github.tep3idev.tickreel.client.KeysProbe;
import io.github.tep3idev.tickreel.client.PlaybackBarProbe;
import io.github.tep3idev.tickreel.client.SettingsProbe;

/**
 * 設定画面の「キー操作」のタブと、画面の配置の確認（./gradlew runClientGameTest -Pgametest=Keys）。
 * タイトル画面・再生バー・設定画面から開いて閉じる、キーを変えてその新しいキーで停止できる、options.txt に残る、
 * 重なりの表示、割り当てなし、個別と全部の初期化、320x240 で全部の操作ができること（全タブの部品が画面内に出せる）。
 * 終わりにキーは初期値へ戻す。
 * 結果は "[tickreel-keys]" で始まる行。PNG は build/run/clientGameTest/screenshots/ に出る。
 */
public class TickReelKeysTest implements FabricClientGameTest {
	private static final String TAG = "[tickreel-keys] ";
	/** 26.x のマウスのボタン（SDL の番号） */
	private static final int LEFT = 1;
	private static final int MIDDLE = 2;

	private final GameTestSupport support = new GameTestSupport(TAG);

	@Override
	public void runTest(ClientGameTestContext context) {
		GameTestSupport.setLanguage(context, "ja_jp");
		int guiScale = context.computeOnClient(mc -> mc.options.guiScale().get());
		InputConstants.Key jumpKey = context.computeOnClient(mc ->
				net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper.getBoundKeyOf(mc.options.keyJump));
		StepConfig.get().setCompactBar(false);
		StepConfig.get().setCursorMode(CursorMode.HOLD);
		resetKeys(context);
		try {
			fromTitle(context);
			try (TestSingleplayerContext world = context.worldBuilder().create()) {
				TestServerContext server = world.getServer();
				server.runCommand("difficulty peaceful");
				context.waitTicks(20);
				server.runOnServer(s -> s.getPlayerList()
						.op(new net.minecraft.server.players.NameAndId(s.getPlayerList().getPlayers().get(0).getGameProfile())));
				context.waitTicks(5);

				fromBar(context, server);
				openByKey(context, server);
				rebind(context, server);
				collisionsAndUnbound(context);
				resets(context);
				screenshots(context, server);
				System.out.println(TAG + "ALL CHECKS PASSED");
			}
		} finally {
			context.runOnClient(mc -> {
				mc.options.keyJump.setKey(jumpKey);
				mc.gui.setScreen(null);
			});
			resetKeys(context);
			context.getInput().resizeWindow(854, 480);
			GameTestSupport.setGuiScale(context, guiScale);
			StepConfig.get().setCompactBar(false);
			StepConfig.get().setCursorMode(CursorMode.HOLD);
		}
	}

	/** タイトル画面（Mod Menu から開いた設定画面の経路。世界の外）。 */
	private void fromTitle(ClientGameTestContext context) {
		openKeys(context);
		support.check("title: the keys tab opens", context.computeOnClient(KeysProbe::isOpen));
		context.getInput().pressKey(InputConstants.KEY_ESCAPE);
		context.waitTicks(3);
		support.check("title: Esc leaves the settings", !context.computeOnClient(SettingsProbe::isOpen));
	}

	/** 再生バーの ⚙ から設定を開き、「キー操作」のタブに移って閉じる（小さいバーにもある）。 */
	private void fromBar(ClientGameTestContext context, TestServerContext server) {
		server.runCommand("treel freeze");
		context.waitTicks(5);
		for (boolean compact : new boolean[] {false, true}) {
			StepConfig.get().setCompactBar(compact);
			String where = compact ? "compact bar" : "bar";
			context.getInput().holdAlt();
			context.waitTicks(4);
			click(context, context.computeOnClient(mc -> PlaybackBarProbe.button(mc, "SETTINGS")));
			context.getInput().releaseAlt();
			context.waitTicks(3);
			tab(context, "KEYS");
			support.check(where + ": the gear leads to the keys tab", context.computeOnClient(KeysProbe::isOpen));
			List<String> rows = context.computeOnClient(KeysProbe::rows);
			List<String> registered = context.computeOnClient(mc -> java.util.Arrays.stream(mc.options.keyMappings)
					.map(KeyMapping::getName).filter(n -> n.startsWith("key.tickreel.")).toList());
			support.check(where + ": every TickReel key is listed (" + rows.size() + ")",
					rows.size() == registered.size() && rows.containsAll(registered));
			context.getInput().pressKey(InputConstants.KEY_ESCAPE);
			context.waitTicks(4);
			support.check(where + ": Esc returns to the game", context.computeOnClient(mc -> mc.gui.screen() == null));
		}
		StepConfig.get().setCompactBar(false);
		server.runCommand("tick unfreeze");
		context.waitTicks(5);
	}

	/**
	 * 設定を開くキー（K）。画面が開いていないときと、再生バーのカーソル画面（押している間・切り替え）から開く。
	 * 閉じたあとキーが押されたままにならず、画面も開き直さない。割り当てなしにすると警告が出て、K では開かない。
	 */
	private void openByKey(ClientGameTestContext context, TestServerContext server) {
		support.check("K is not a default of any other key", context.computeOnClient(mc -> java.util.Arrays
				.stream(mc.options.keyMappings)
				.filter(m -> m.getDefaultKey().equals(InputConstants.Type.KEYBOARD.getOrCreate(InputConstants.KEY_K)))
				.map(KeyMapping::getName).toList()).equals(List.of("key.tickreel.open_settings")));
		context.getInput().pressKey(InputConstants.KEY_K);
		context.waitTicks(4);
		support.check("K opens the settings in game", context.computeOnClient(SettingsProbe::isOpen));
		closeAndStay(context, "K in game");

		server.runCommand("treel freeze");
		context.waitTicks(5);
		// 押している間: Alt を押したまま K
		context.getInput().holdAlt();
		context.waitTicks(4);
		support.check("hold: the cursor screen is open", context.computeOnClient(PlaybackBarProbe::cursorScreenOpen));
		context.getInput().holdKey(InputConstants.KEY_K);
		context.waitTicks(4);
		support.check("hold: K opens the settings from the cursor screen", context.computeOnClient(SettingsProbe::isOpen));
		context.getInput().releaseKey(InputConstants.KEY_K);
		context.waitTicks(3);
		closeAndStay(context, "hold, Alt still held");
		context.getInput().releaseAlt();
		context.waitTicks(3);
		context.getInput().holdAlt();
		context.waitTicks(4);
		support.check("hold: pressing Alt again opens the cursor screen",
				context.computeOnClient(PlaybackBarProbe::cursorScreenOpen));
		context.getInput().pressKey(InputConstants.KEY_K);
		context.waitTicks(4);
		context.getInput().releaseAlt();
		context.waitTicks(3);
		support.check("hold: the settings stay after Alt is released", context.computeOnClient(SettingsProbe::isOpen));
		closeAndStay(context, "hold, Alt released");
		// ⚙ から開いたときも、Alt を押したまま閉じて開き直さない
		context.getInput().holdAlt();
		context.waitTicks(4);
		click(context, context.computeOnClient(mc -> PlaybackBarProbe.button(mc, "SETTINGS")));
		support.check("hold: the gear opens the settings", context.computeOnClient(SettingsProbe::isOpen));
		closeAndStay(context, "gear, Alt still held");
		context.getInput().releaseAlt();
		context.waitTicks(3);

		// 切り替え
		StepConfig.get().setCursorMode(CursorMode.TOGGLE);
		context.getInput().pressKey(InputConstants.KEY_LALT);
		context.waitTicks(4);
		support.check("toggle: the cursor screen is open", context.computeOnClient(PlaybackBarProbe::cursorScreenOpen));
		context.getInput().pressKey(InputConstants.KEY_K);
		context.waitTicks(4);
		support.check("toggle: K opens the settings from the cursor screen", context.computeOnClient(SettingsProbe::isOpen));
		closeAndStay(context, "toggle");
		StepConfig.get().setCursorMode(CursorMode.HOLD);
		server.runCommand("tick unfreeze");
		context.waitTicks(5);

		// 割り当てなし: 警告が増える（一覧が長くなる）。K では開かない
		openKeys(context);
		int before = context.computeOnClient(KeysProbe::listArea)[2];
		press(context, "open_settings");
		context.getInput().pressKey(InputConstants.KEY_ESCAPE);
		context.waitTicks(3);
		int after = context.computeOnClient(KeysProbe::listArea)[2];
		support.check("unbinding the open key adds a warning and scrolls to it",
				after > before && context.computeOnClient(KeysProbe::scroll) == after);
		moveCursor(context, 0, 0);
		GameTestSupport.shot(context, "75_keys_open_unbound");
		context.getInput().pressKey(InputConstants.KEY_ESCAPE);
		context.waitTicks(3);
		context.getInput().pressKey(InputConstants.KEY_K);
		context.waitTicks(4);
		support.check("unbound: K does nothing", context.computeOnClient(mc -> mc.gui.screen() == null));
		resetKeys(context);
	}

	/** Esc で閉じる。そのあと画面は開き直さず、TickReel のキーはどれも押されたままになっていない。 */
	private void closeAndStay(ClientGameTestContext context, String where) {
		context.getInput().pressKey(InputConstants.KEY_ESCAPE);
		context.waitTicks(10);
		support.check(where + ": closed and stays closed", context.computeOnClient(mc -> mc.gui.screen() == null));
		List<String> stuck = context.computeOnClient(mc -> java.util.Arrays.stream(mc.options.keyMappings)
				.filter(m -> m.getName().startsWith("key.tickreel.") && !m.getName().equals("key.tickreel.cursor") && m.isDown())
				.map(KeyMapping::getName).toList());
		support.check(where + ": no key is left down " + stuck, stuck.isEmpty());
	}

	/** キーを変える → options.txt に残り、新しいキーで停止できる。設定画面の入力途中の値は失わない。 */
	private void rebind(ClientGameTestContext context, TestServerContext server) {
		int radius = StepConfig.get().radius();
		String typed = radius == 7 ? "8" : "7";
		context.runOnClient(SettingsProbe::open);
		context.waitTicks(3);
		typeRadius(context, typed);
		support.check("typed a radius", typed.equals(context.computeOnClient(mc -> SettingsProbe.fieldText(mc, "RADIUS"))));
		tab(context, "KEYS");
		support.check("settings: the keys tab opens", context.computeOnClient(KeysProbe::isOpen));
		support.check("reset is disabled at the default", !resetActive(context, "toggle_freeze"));

		press(context, "toggle_freeze");
		support.check("waiting for a key: " + keyText(context, "toggle_freeze"),
				listening(context).equals(keyText(context, "toggle_freeze")));
		context.getInput().pressKey(InputConstants.KEY_U);
		context.waitTicks(3);
		support.check("U is assigned", "U".equals(keyText(context, "toggle_freeze")) && resetActive(context, "toggle_freeze"));
		support.check("options.txt has the new key", options().contains("key_key.tickreel.toggle_freeze:key.keyboard.u"));

		tab(context, "RECORD");
		support.check("the typed value is kept across tabs",
				typed.equals(context.computeOnClient(mc -> SettingsProbe.fieldText(mc, "RADIUS"))));
		context.getInput().pressKey(InputConstants.KEY_ESCAPE);
		context.waitTicks(4);
		support.check("Esc in the settings cancels the typed value", StepConfig.get().radius() == radius
				&& context.computeOnClient(mc -> mc.gui.screen() == null));

		support.check("running before the key checks", !frozen(server));
		context.getInput().pressKey(InputConstants.KEY_M);
		context.waitTicks(5);
		support.check("M does nothing any more", !frozen(server));
		context.getInput().pressKey(InputConstants.KEY_U);
		context.waitTicks(5);
		support.check("U freezes", frozen(server));
		context.getInput().pressKey(InputConstants.KEY_U);
		context.waitTicks(5);
		support.check("U resumes", !frozen(server));

		// 記録のタブで打った値は、ほかのタブの「完了」でも確定する
		context.runOnClient(SettingsProbe::open);
		context.waitTicks(3);
		typeRadius(context, typed);
		tab(context, "KEYS");
		click(context, context.computeOnClient(KeysProbe::doneButton));
		context.waitTicks(10);
		support.check("Done on another tab commits the typed radius", StepConfig.get().radius() == Integer.parseInt(typed)
				&& context.computeOnClient(mc -> mc.gui.screen() == null));
		server.runCommand("treel config radius " + radius);
		context.waitTicks(5);
	}

	private void collisionsAndUnbound(ClientGameTestContext context) {
		openKeys(context);

		// TickReel 同士
		press(context, "step_back");
		context.getInput().pressKey(InputConstants.KEY_PERIOD);
		context.waitTicks(3);
		support.check("same key inside TickReel: both red", isRed(context, "step_back") && isRed(context, "step_forward"));
		support.check("and names each other", name(context, "key.tickreel.step_forward").equals(collision(context, "step_back"))
				&& name(context, "key.tickreel.step_back").equals(collision(context, "step_forward")));

		// マウスのボタン。本体の「ブロックの選択」と重なる
		press(context, "timeline");
		context.getInput().pressMouse(MIDDLE);
		context.waitTicks(3);
		support.check("a mouse button can be assigned", options().contains("key_key.tickreel.timeline:key.mouse.middle"));
		String pick = name(context, "key.pickItem");
		support.check("collision with vanilla is red and named (" + collision(context, "timeline") + ")",
				isRed(context, "timeline") && collision(context, "timeline") != null && collision(context, "timeline").contains(pick));

		// 待っている間の Esc は割り当てなし。待っていないときの Esc で閉じる
		press(context, "play");
		context.getInput().pressKey(InputConstants.KEY_ESCAPE);
		context.waitTicks(3);
		support.check("Esc while waiting unbinds and keeps the screen", context.computeOnClient(KeysProbe::isOpen)
				&& name(context, "key.keyboard.unknown").equals(keyText(context, "play")));
		support.check("unbound is not a collision", !isRed(context, "play") && collision(context, "play") == null);
		support.check("options.txt has the unbound key", options().contains("key_key.tickreel.play:key.keyboard.unknown"));
		context.runOnClient(mc -> KeysProbe.reveal(mc, "step_back"));
		moveCursor(context, 0, 0);
		GameTestSupport.shot(context, "74_keys_conflict");
		context.getInput().pressKey(InputConstants.KEY_ESCAPE);
		context.waitTicks(3);
		support.check("the next Esc closes the screen", context.computeOnClient(mc -> mc.gui.screen() == null));
	}

	private void resets(ClientGameTestContext context) {
		openKeys(context);
		click(context, reveal(context, "step_back", KeysProbe::resetButton));
		support.check("single reset restores the default", options().contains("key_key.tickreel.step_back:key.keyboard.comma")
				&& !resetActive(context, "step_back") && !isRed(context, "step_back") && !isRed(context, "step_forward"));
		support.check("single reset leaves the others", options().contains("key_key.tickreel.toggle_freeze:key.keyboard.u"));

		// 全部の初期化は TickReel のキーだけ
		context.runOnClient(mc -> {
			mc.options.keyJump.setKey(InputConstants.Type.KEYBOARD.getOrCreate(InputConstants.KEY_J));
			KeyMapping.resetMapping();
		});
		click(context, context.computeOnClient(KeysProbe::resetAllButton));
		boolean allDefault = context.computeOnClient(mc -> java.util.Arrays.stream(mc.options.keyMappings)
				.filter(m -> m.getName().startsWith("key.tickreel.")).allMatch(KeyMapping::isDefault));
		support.check("reset all restores every TickReel key", allDefault
				&& options().contains("key_key.tickreel.toggle_freeze:key.keyboard.m")
				&& options().contains("key_key.tickreel.play:key.keyboard.right.bracket"));
		support.check("reset all leaves other keys alone", context.computeOnClient(mc -> !mc.options.keyJump.isDefault()));
		context.runOnClient(mc -> {
			mc.options.keyJump.setKey(mc.options.keyJump.getDefaultKey());
			KeyMapping.resetMapping();
			mc.gui.setScreen(null);
		});
		context.waitTicks(3);
	}

	/** 日英 × 通常の大きさ・320x240 の撮影と、320x240 で全部の操作ができることの確認。重なりの赤も写す。 */
	private void screenshots(ClientGameTestContext context, TestServerContext server) {
		server.runCommand("treel freeze");
		context.waitTicks(5);
		server.runCommand("treel step 5");
		context.waitTicks(20);
		for (String lang : new String[] {"en_us", "ja_jp"}) {
			GameTestSupport.setLanguage(context, lang);
			for (boolean small : new boolean[] {false, true}) {
				context.getInput().resizeWindow(small ? 640 : 854, 480);
				GameTestSupport.setGuiScale(context, 2);
				String suffix = (small ? "320_" : "") + lang;

				context.getInput().holdAlt();
				context.waitTicks(4);
				hover(context, context.computeOnClient(mc -> PlaybackBarProbe.button(mc, "SETTINGS")));
				context.waitTicks(3);
				context.takeScreenshot("70_keys_bar_" + suffix);
				context.getInput().releaseAlt();
				context.waitTicks(4);

				openKeys(context);
				press(context, "timeline");
				context.getInput().pressMouse(MIDDLE);
				context.waitTicks(3);
				hover(context, reveal(context, "timeline", KeysProbe::changeButton));
				context.waitTicks(3);
				context.takeScreenshot("71_keys_screen_" + suffix);

				int guiW = context.computeOnClient(mc -> mc.getWindow().getGuiScaledWidth());
				int guiH = context.computeOnClient(mc -> mc.getWindow().getGuiScaledHeight());
				int[] area = context.computeOnClient(KeysProbe::listArea);
				for (int[] r : List.of(context.computeOnClient(KeysProbe::resetAllButton), context.computeOnClient(KeysProbe::doneButton))) {
					support.check(suffix + ": footer button is on screen below the list", r[0] >= 0 && r[0] + r[2] <= guiW
							&& r[1] >= area[1] && r[1] + r[3] <= guiH);
				}
				// ホイールで一番下まで動かして、最後の行のボタンが一覧の中で押せる
				moveCursor(context, guiW / 2.0, (area[0] + area[1]) / 2.0);
				for (int i = 0; i < 20; i++) {
					context.getInput().scroll(-1);
				}
				context.waitTicks(3);
				List<String> rows = context.computeOnClient(KeysProbe::rows);
				String lastRow = rows.get(rows.size() - 1).substring("key.tickreel.".length());
				InputConstants.Key lastKey = context.computeOnClient(mc -> java.util.Arrays.stream(mc.options.keyMappings)
						.filter(m -> m.getName().equals("key.tickreel." + lastRow)).findFirst().orElseThrow().getDefaultKey());
				int[] last = context.computeOnClient(mc -> KeysProbe.changeButton(mc, lastRow));
				support.check(suffix + ": the last row is reachable with the wheel (" + guiW + "x" + guiH + ")",
						last[1] >= area[0] && last[1] + last[3] <= area[1] && last[0] >= 0 && last[0] + last[2] <= guiW);
				click(context, last);
				support.check(suffix + ": and it can be pressed", listening(context).equals(keyText(context, lastRow)));
				context.takeScreenshot("72_keys_screen_bottom_" + suffix);
				int scrolled = context.computeOnClient(KeysProbe::scroll);
				context.runOnClient(mc -> KeysProbe.repeatKey(mc, InputConstants.KEY_J));
				context.waitTicks(2);
				support.check(suffix + ": a key repeat is not assigned", listening(context).equals(keyText(context, lastRow)));
				context.getInput().pressKey(lastKey.getValue());
				context.waitTicks(3);
				support.check(suffix + ": scroll position and focus stay after assigning (" + scrolled + ")",
						context.computeOnClient(KeysProbe::scroll) == scrolled
								&& ("KEY_" + lastRow).equals(context.computeOnClient(KeysProbe::focused)));
				click(context, context.computeOnClient(KeysProbe::resetAllButton));
				click(context, context.computeOnClient(KeysProbe::doneButton));
				support.check(suffix + ": Done closes the screen", context.computeOnClient(mc -> mc.gui.screen() == null));

				layout(context, suffix);
			}
		}
	}

	/** 全部のタブで、タブ・板・下の帯が重ならず画面に収まり、中身はスクロールで全部届き、ボタンの文字が欠けない。撮影もする。 */
	private void layout(ClientGameTestContext context, String suffix) {
		context.runOnClient(SettingsProbe::open);
		context.waitTicks(3);
		int guiW = context.computeOnClient(mc -> mc.getWindow().getGuiScaledWidth());
		int guiH = context.computeOnClient(mc -> mc.getWindow().getGuiScaledHeight());
		for (String tab : new String[] {"RECORD", "VIEW", "KEYS"}) {
			String where = suffix + " " + tab;
			tab(context, tab);
			support.check(where + ": the tab is shown", tab.equals(context.computeOnClient(SettingsProbe::tab)));
			int[] area = context.computeOnClient(SettingsProbe::panelArea);
			List<int[]> boxes = new ArrayList<>();
			boxes.add(new int[] {area[0], area[1], area[2], area[3]});
			for (String fixed : new String[] {"TAB_RECORD", "TAB_VIEW", "TAB_KEYS", "RESET", "DONE"}) {
				boxes.add(context.computeOnClient(mc -> SettingsProbe.button(mc, fixed)));
			}
			boolean apart = true;
			for (int i = 0; i < boxes.size(); i++) {
				int[] a = boxes.get(i);
				apart &= a[0] >= 0 && a[1] >= 0 && a[0] + a[2] <= guiW && a[1] + a[3] <= guiH;
				for (int j = i + 1; j < boxes.size(); j++) {
					int[] b = boxes.get(j);
					apart &= a[0] + a[2] <= b[0] || b[0] + b[2] <= a[0] || a[1] + a[3] <= b[1] || b[1] + b[3] <= a[1];
				}
			}
			support.check(where + ": tabs, panel and footer are on screen and do not overlap (" + guiW + "x" + guiH + ")", apart);
			moveCursor(context, 0, 0);
			GameTestSupport.shot(context, "73_settings_" + tab.toLowerCase(Locale.ROOT) + "_" + suffix);

			List<String> names = context.computeOnClient(SettingsProbe::names).stream()
					.filter(n -> !n.startsWith("TAB_") && !n.equals("RESET") && !n.equals("DONE")).toList();
			List<String> outside = new ArrayList<>();
			for (String name : names) {
				context.runOnClient(mc -> SettingsProbe.reveal(mc, name));
				context.waitTick();
				int[] r = context.computeOnClient(mc -> SettingsProbe.button(mc, name));
				if (r[0] < area[0] || r[0] + r[2] > area[0] + area[2] || r[1] < area[1] || r[1] + r[3] > area[1] + area[3]) {
					outside.add(name);
				}
			}
			support.check(where + ": every part is reachable by scrolling (" + names.size() + ") " + outside, outside.isEmpty());
			List<String> clipped = context.computeOnClient(SettingsProbe::clipped);
			support.check(where + ": no button text is cut off " + clipped, clipped.isEmpty());
			if (area[4] > 0) {
				moveCursor(context, area[0] + area[2] / 2.0, area[1] + area[3] / 2.0);
				for (int i = 0; i < 40; i++) {
					context.getInput().scroll(-1);
				}
				moveCursor(context, 0, 0);
				GameTestSupport.shot(context, "73b_settings_" + tab.toLowerCase(Locale.ROOT) + "_bottom_" + suffix);
			}
		}
		context.runOnClient(mc -> mc.gui.setScreen(null));
		context.waitTicks(3);
	}

	// ---- 部品 ----

	/** 設定画面を開いて「キー操作」のタブを押す。 */
	private void openKeys(ClientGameTestContext context) {
		context.runOnClient(SettingsProbe::open);
		context.waitTicks(3);
		tab(context, "KEYS");
		support.check("keys tab is open", context.computeOnClient(KeysProbe::isOpen));
	}

	/** タブ（RECORD・VIEW・KEYS）を押す。 */
	private static void tab(ClientGameTestContext context, String tab) {
		click(context, context.computeOnClient(mc -> SettingsProbe.button(mc, "TAB_" + tab)));
	}

	/** 開いている記録のタブの「範囲の半径」の欄を押して、打ち直す。 */
	private static void typeRadius(ClientGameTestContext context, String text) {
		if (!context.computeOnClient(SettingsProbe::tab).equals("RECORD")) {
			tab(context, "RECORD");
		}
		click(context, context.computeOnClient(mc -> SettingsProbe.button(mc, "RADIUS")));
		for (int i = 0; i < 3; i++) {
			context.getInput().pressKey(InputConstants.KEY_END);
			context.getInput().pressKey(InputConstants.KEY_BACKSPACE);
		}
		context.getInput().typeChars(text);
		context.waitTicks(2);
	}

	private static String listening(ClientGameTestContext context) {
		return name(context, "tickreel.settings.keys.listening");
	}

	private interface Bounds {
		int[] of(net.minecraft.client.Minecraft mc, String name);
	}

	/** その行を画面の中にスクロールしてから、部品の位置を返す。 */
	private int[] reveal(ClientGameTestContext context, String name, Bounds bounds) {
		context.runOnClient(mc -> KeysProbe.reveal(mc, name));
		context.waitTicks(2);
		return context.computeOnClient(mc -> bounds.of(mc, name));
	}

	/** その行のキーのボタンを押す。 */
	private void press(ClientGameTestContext context, String name) {
		click(context, reveal(context, name, KeysProbe::changeButton));
	}

	private static void moveCursor(ClientGameTestContext context, double guiX, double guiY) {
		double scale = context.computeOnClient(mc -> (double) mc.getWindow().getGuiScale());
		context.getInput().setCursorPos(guiX * scale, guiY * scale);
		context.waitTick();
	}

	private static void hover(ClientGameTestContext context, int[] r) {
		moveCursor(context, r[0] + r[2] / 2.0, r[1] + r[3] / 2.0);
	}

	private static void click(ClientGameTestContext context, int[] r) {
		hover(context, r);
		context.getInput().pressMouse(LEFT);
		context.waitTicks(3);
	}

	private static void resetKeys(ClientGameTestContext context) {
		context.runOnClient(mc -> {
			for (KeyMapping mapping : mc.options.keyMappings) {
				if (mapping.getName().startsWith("key.tickreel.")) {
					mapping.setKey(mapping.getDefaultKey());
				}
			}
			KeyMapping.resetMapping();
			mc.options.save();
		});
	}

	private static String options() {
		try {
			return Files.readString(FabricLoader.getInstance().getGameDir().resolve("options.txt"));
		} catch (IOException e) {
			throw new AssertionError(e);
		}
	}

	private static boolean frozen(TestServerContext server) {
		return server.computeOnServer(s -> s.tickRateManager().isFrozen());
	}

	private static String name(ClientGameTestContext context, String key) {
		return context.computeOnClient(mc -> I18n.get(key));
	}

	private static <T> T probe(ClientGameTestContext context, Function<net.minecraft.client.Minecraft, T> fn) {
		return context.computeOnClient(fn::apply);
	}

	private static String keyText(ClientGameTestContext context, String name) {
		return probe(context, mc -> KeysProbe.keyText(mc, name));
	}

	private static boolean isRed(ClientGameTestContext context, String name) {
		return probe(context, mc -> KeysProbe.keyIsRed(mc, name));
	}

	private static String collision(ClientGameTestContext context, String name) {
		return probe(context, mc -> KeysProbe.collisionText(mc, name));
	}

	private static boolean resetActive(ClientGameTestContext context, String name) {
		return probe(context, mc -> KeysProbe.resetActive(mc, name));
	}
}
