package io.github.tep3idev.tickreel.gametest;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.core.BlockPos;

import io.github.tep3idev.tickreel.BarCorner;
import io.github.tep3idev.tickreel.CursorMode;
import io.github.tep3idev.tickreel.DisplayMode;
import io.github.tep3idev.tickreel.StepConfig;
import io.github.tep3idev.tickreel.TextWrap;
import io.github.tep3idev.tickreel.client.CheatSheetProbe;
import io.github.tep3idev.tickreel.client.OverlayProbe;
import io.github.tep3idev.tickreel.client.PlaybackBarProbe;
import io.github.tep3idev.tickreel.client.SettingsProbe;

/**
 * チートシートの画面の確認（./gradlew runClientGameTest -Pgametest=CheatSheet）。
 * バーの「?」と開くキーでの開閉、ボタンと説明のどちらを押しても対応する所が光って、もう一度で戻ること、押しても tick・記録・設定が
 * 変わらないこと、「キーを変える」から戻れること、キーの表示がいまの割り当てになること、4 つの隅と普通・小さいバーの設定、
 * 320x240・427x240・480x270・640x360・960x540（GUI 座標）の日英で、部品が重ならずはみ出さないこと。
 * 結果は "[tickreel-help]" で始まる行。PNG は build/run/clientGameTest/screenshots/ に出る。
 */
public class TickReelCheatSheetTest implements FabricClientGameTest {
	/** ウィンドウの大きさ（GUI 倍率 2 なので、GUI 座標は半分）。 */
	private static final int[][] WINDOWS = {{640, 480}, {854, 480}, {960, 540}, {1280, 720}, {1920, 1080}};

	private final GameTestSupport support = new GameTestSupport("[tickreel-help] ");

	@Override
	public void runTest(ClientGameTestContext context) {
		GameTestSupport.setLanguage(context, "ja_jp");
		int guiScale = context.computeOnClient(mc -> mc.options.guiScale().get());
		StepConfig config = StepConfig.get();
		config.setCompactBar(false);
		config.setCursorMode(CursorMode.HOLD);
		config.setBarCorner(BarCorner.BOTTOM_RIGHT);
		config.setLogFolded(false);
		defaultModes();
		resetKeys(context);
		try (TestSingleplayerContext world = context.worldBuilder().create()) {
			TestServerContext server = world.getServer();
			scene(context, server);

			untouched(context, server);
			barButton(context);
			openKey(context);
			barRoom(context);
			picking(context, server);
			keysButton(context);
			keyNames(context);
			layouts(context);
			corners(context);
			System.out.println("[tickreel-help] ALL CHECKS PASSED");
		} finally {
			context.runOnClient(mc -> mc.gui.setScreen(null));
			resetKeys(context);
			context.getInput().resizeWindow(854, 480);
			GameTestSupport.setGuiScale(context, guiScale);
			config.setCursorMode(CursorMode.HOLD);
			config.setBarCorner(BarCorner.BOTTOM_RIGHT);
			config.setCompactBar(false);
			defaultModes();
		}
	}

	/** README の画像と同じ、3x3 のピストンドアが開く途中で止める（変わった順番と残り tick の表示が出る）。 */
	private void scene(ClientGameTestContext context, TestServerContext server) {
		GameTestSupport.prepareWorld(context, server);
		server.runCommand("gamemode spectator @p");
		server.runCommand("gamerule random_tick_speed 0");
		// 原点 (0, 0, 0) の回路を南（裏）の斜め上から見る（tp は足の位置）
		server.runCommand("tp @p 3.5 3.18 8.5 180 6");
		context.waitTicks(40);
		DemoCircuits.Door door = StudyCircuits.buildSacred3x3(context, server, BlockPos.ZERO);
		context.waitTicks(20);
		server.runCommand("treel freeze");
		context.waitTicks(5);
		GameTestSupport.stepOne(context, server);
		DemoCircuits.pullLever(server, door);
		context.waitTicks(2);
		for (int i = 0; i < 17; i++) {
			GameTestSupport.stepOne(context, server);
		}
		context.waitTicks(8);
		support.verify("changes and countdowns are drawn",
				context.computeOnClient(mc -> OverlayProbe.drawn("ORDER") > 0 && OverlayProbe.drawn("SCHEDULE") > 0));
	}

	/** 開いているだけでは、tick も記録も変わらない。閉じるボタンと Esc で閉じる。 */
	private void untouched(ClientGameTestContext context, TestServerContext server) {
		long tick = GameTestSupport.tick(server);
		long tip = GameTestSupport.tip(server);
		long time = GameTestSupport.gameTime(server);
		open(context);
		context.waitTicks(20);
		support.check("tick, tip and game time stay while it is open", GameTestSupport.tick(server) == tick
				&& GameTestSupport.tip(server) == tip && GameTestSupport.gameTime(server) == time);
		clickBox(context, "close");
		support.check("the Close button closes it", context.computeOnClient(mc -> mc.gui.screen() == null));
		open(context);
		context.getInput().pressKey(InputConstants.KEY_ESCAPE);
		context.waitTicks(3);
		support.check("Esc closes it", context.computeOnClient(mc -> mc.gui.screen() == null));
	}

	/** 再生バーの「?」（小さくしたバーにもある）。カーソル操作中に押すと開き、閉じてもキーを押したままでは開き直さない。 */
	private void barButton(ClientGameTestContext context) {
		for (boolean compact : new boolean[] {false, true}) {
			StepConfig.get().setCompactBar(compact);
			String where = compact ? "compact bar" : "full bar";
			context.getInput().holdAlt();
			context.waitTicks(4);
			support.verify("the cursor screen is open", context.computeOnClient(PlaybackBarProbe::cursorScreenOpen));
			int[] help = context.computeOnClient(mc -> PlaybackBarProbe.button(mc, "HELP"));
			moveCursor(context, help[0] + help[2] / 2.0, help[1] + help[3] / 2.0);
			context.waitTicks(3);
			GameTestSupport.shot(context, "83_help_button_" + (compact ? "compact" : "full"));
			click(context, help);
			support.check(where + ": the ? button opens the cheat sheet", context.computeOnClient(CheatSheetProbe::isOpen));
			context.getInput().pressKey(InputConstants.KEY_ESCAPE);
			context.waitTicks(5);
			support.check(where + ": it stays closed while Alt is still held",
					context.computeOnClient(mc -> mc.gui.screen() == null));
			context.getInput().releaseAlt();
			context.waitTicks(3);
		}
		StepConfig.get().setCompactBar(false);

		StepConfig.get().setCursorMode(CursorMode.TOGGLE);
		context.getInput().pressKey(InputConstants.KEY_LALT);
		context.waitTicks(4);
		support.verify("the cursor screen is open", context.computeOnClient(PlaybackBarProbe::cursorScreenOpen));
		click(context, context.computeOnClient(mc -> PlaybackBarProbe.button(mc, "HELP")));
		support.check("toggle: the ? button opens the cheat sheet", context.computeOnClient(CheatSheetProbe::isOpen));
		context.getInput().pressKey(InputConstants.KEY_ESCAPE);
		context.waitTicks(5);
		support.check("toggle: Esc closes it", context.computeOnClient(mc -> mc.gui.screen() == null));
		StepConfig.get().setCursorMode(CursorMode.HOLD);
	}

	/** 開くキー（初期値 I）で開き、同じキーで閉じる。 */
	private void openKey(ClientGameTestContext context) {
		context.getInput().pressKey(InputConstants.KEY_I);
		context.waitTicks(4);
		support.check("I opens the cheat sheet", context.computeOnClient(CheatSheetProbe::isOpen));
		context.getInput().holdKey(InputConstants.KEY_I);
		context.waitTicks(5);
		support.check("I closes it, and it stays closed while I is held", context.computeOnClient(mc -> mc.gui.screen() == null));
		context.getInput().releaseKey(InputConstants.KEY_I);
		context.waitTicks(3);
		context.getInput().pressKey(InputConstants.KEY_I);
		context.waitTicks(4);
		support.check("I opens it again", context.computeOnClient(CheatSheetProbe::isOpen));
		context.getInput().pressKey(InputConstants.KEY_I);
		context.waitTicks(4);

		context.getInput().holdAlt();
		context.waitTicks(4);
		context.getInput().pressKey(InputConstants.KEY_I);
		context.waitTicks(4);
		support.check("I opens it from the cursor screen", context.computeOnClient(CheatSheetProbe::isOpen));
		context.getInput().pressKey(InputConstants.KEY_I);
		context.waitTicks(5);
		support.check("it stays closed while Alt is still held", context.computeOnClient(mc -> mc.gui.screen() == null));
		context.getInput().releaseAlt();
		context.waitTicks(3);
	}

	/** 「?」を足しても、バーのボタンは重ならずバーの中に収まる。 */
	private void barRoom(ClientGameTestContext context) {
		String[] buttons = {"FIRST", "REVERSE", "BACK", "PAUSE", "FORWARD", "PLAY", "LAST", "SPEED_DOWN", "SPEED_UP", "BRANCH",
				"HELP", "RESUME", "SETTINGS", "COMPACT"};
		for (String lang : new String[] {"en_us", "ja_jp"}) {
			GameTestSupport.setLanguage(context, lang);
			for (int[] window : WINDOWS) {
				resize(context, window);
				for (boolean compact : new boolean[] {false, true}) {
					StepConfig.get().setCompactBar(compact);
					int[] bar = context.computeOnClient(PlaybackBarProbe::bar);
					Map<String, int[]> rects = new LinkedHashMap<>();
					for (String name : buttons) {
						int[] r = context.computeOnClient(mc -> PlaybackBarProbe.button(mc, name));
						if (r != null) {
							rects.put(name, r);
						}
					}
					List<String> problems = new ArrayList<>(overlapping(rects));
					rects.forEach((name, r) -> {
						if (r[0] < bar[0] || r[0] + r[2] > bar[0] + bar[2]) {
							problems.add(name + " is outside the bar");
						}
					});
					support.check(window[0] / 2 + "x" + window[1] / 2 + (compact ? " compact " : " full ") + lang
							+ ": the bar buttons do not overlap " + problems, rects.containsKey("HELP") && problems.isEmpty());
				}
			}
		}
		StepConfig.get().setCompactBar(false);
	}

	/** ボタンと説明のどちらを押しても対応する所が光り、もう一度で戻る。実際の操作はしない。 */
	private void picking(ClientGameTestContext context, TestServerContext server) {
		GameTestSupport.setLanguage(context, "ja_jp");
		resize(context, new int[] {1920, 1080});
		long tick = GameTestSupport.tick(server);
		long tip = GameTestSupport.tip(server);
		long time = GameTestSupport.gameTime(server);
		List<Boolean> modes = modes();
		open(context);
		support.check("the explanations sit beside the bar at 960x540",
				"aligned".equals(context.computeOnClient(CheatSheetProbe::arrangement)));
		Map<String, int[]> boxes = context.computeOnClient(CheatSheetProbe::boxes);
		GameTestSupport.shot(context, "80_help_nothing");
		support.check("tags for the order, the countdown and the log are placed "
				+ boxes.keySet().stream().filter(n -> n.startsWith("tag.")).toList(),
				boxes.keySet().containsAll(List.of("tag.order", "tag.schedule", "tag.log")));
		Set<String> lined = context.computeOnClient(CheatSheetProbe::linedTags);
		support.check("the order and countdown tags point at the blocks " + lined,
				lined.containsAll(List.of("tag.order", "tag.schedule")));
		support.check("nothing is lit at first", context.computeOnClient(CheatSheetProbe::lit).isEmpty());

		List<String> wrong = new ArrayList<>();
		List<String> targets = boxes.keySet().stream().filter(n -> n.startsWith("note.") || n.startsWith("bar.")
				|| n.startsWith("tag.") || n.startsWith("kbd.")).toList();
		for (String name : targets) {
			clickBox(context, name);
			Set<String> lit = context.computeOnClient(CheatSheetProbe::lit);
			String selected = context.computeOnClient(CheatSheetProbe::selected);
			boolean expected = selected != null && lit.stream().anyMatch(n -> n.startsWith("bar."))
					// ログと tick を選ぶ画面は、バーに部分が無い
					== !name.matches(".*\\.(log|jump)")
					&& (name.startsWith("kbd.") ? lit.contains("note." + name.split("\\.")[1]) : lit.contains(name));
			clickBox(context, name);
			if (!expected || context.computeOnClient(CheatSheetProbe::selected) != null
					|| !context.computeOnClient(CheatSheetProbe::lit).isEmpty()) {
				wrong.add(name + " -> " + selected + " " + lit);
			}
		}
		support.check("clicking each of " + targets.size() + " parts lights it, and clicking again reverts " + wrong,
				wrong.isEmpty());

		lights(context, "note.step", "bar.back", "bar.forward", "note.step");
		lights(context, "bar.back", "bar.back", "note.step", "kbd.step.back");
		lights(context, "kbd.ends.last", "bar.last", "note.ends", "kbd.ends.last");
		lights(context, "note.modes", "bar.power", "bar.facing", "note.modes", "tag.order");
		lights(context, "bar.order", "bar.order", "note.modes", "tag.order");
		lights(context, "tag.log", "tag.log");

		clickBox(context, "bar.resume");
		support.check("the detail line names the picked button",
				context.computeOnClient(CheatSheetProbe::detailText).contains(translated(context, "tickreel.help.resume.title")));
		GameTestSupport.shot(context, "80_help_picked_resume");
		click(context, new int[] {2, 270, 2, 2});
		support.check("clicking an empty spot reverts", context.computeOnClient(CheatSheetProbe::selected) == null);
		clickBox(context, "bar.back");
		GameTestSupport.shot(context, "80_help_picked_step");

		// 2 ページ目
		clickBox(context, "tab.overlays");
		support.check("the second page opens with nothing picked", context.computeOnClient(CheatSheetProbe::page) == 2
				&& context.computeOnClient(CheatSheetProbe::selected) == null);
		GameTestSupport.shot(context, "80_help_page2");
		lights(context, "card.order", "card.order", "bar.order");
		lights(context, "bar.power", "card.power", "bar.power");
		clickBox(context, "card.schedule");
		GameTestSupport.shot(context, "80_help_page2_picked");
		clickBox(context, "card.schedule");
		support.check("clicking the card again reverts", context.computeOnClient(CheatSheetProbe::selected) == null);

		// キーボードでも選べる
		for (int i = 0; i < 6; i++) {
			context.getInput().pressKey(InputConstants.KEY_TAB);
			context.waitTicks(1);
		}
		context.getInput().pressKey(InputConstants.KEY_RETURN);
		context.waitTicks(3);
		support.check("Tab and Enter pick a part", context.computeOnClient(CheatSheetProbe::selected) != null);
		clickBox(context, "tab.controls");
		support.check("back to the first page", context.computeOnClient(CheatSheetProbe::page) == 1);

		support.check("picking moves no tick and changes no setting", GameTestSupport.tick(server) == tick
				&& GameTestSupport.tip(server) == tip && GameTestSupport.gameTime(server) == time
				&& modes.equals(modes()) && !StepConfig.get().compactBar() && !StepConfig.get().logFolded()
				&& context.computeOnClient(CheatSheetProbe::isOpen));
		close(context);
	}

	/** name を押すと expected がすべて光り、もう一度押すと消える。 */
	private void lights(ClientGameTestContext context, String name, String... expected) {
		clickBox(context, name);
		Set<String> lit = context.computeOnClient(CheatSheetProbe::lit);
		clickBox(context, name);
		support.check(name + " lights " + List.of(expected) + " (lit " + lit + ")", lit.containsAll(List.of(expected))
				&& context.computeOnClient(CheatSheetProbe::lit).isEmpty());
	}

	/** 「キーを変える」は設定のキーのタブを開き、閉じるとチートシートに戻る。 */
	private void keysButton(ClientGameTestContext context) {
		open(context);
		clickBox(context, "keys");
		support.check("Change keys opens the settings", context.computeOnClient(SettingsProbe::isOpen));
		GameTestSupport.shot(context, "84_help_change_keys");
		context.getInput().pressKey(InputConstants.KEY_ESCAPE);
		context.waitTicks(3);
		support.check("closing the settings returns to the cheat sheet", context.computeOnClient(CheatSheetProbe::isOpen));
		close(context);
		support.check("and it closes back to the game", context.computeOnClient(mc -> mc.gui.screen() == null));
	}

	/** キーの表示はいまの割り当て。割り当てなしも分かる。 */
	private void keyNames(ClientGameTestContext context) {
		resize(context, new int[] {1920, 1080});
		open(context);
		Map<String, String> shown = context.computeOnClient(CheatSheetProbe::keyTexts);
		List<String> missing = context.computeOnClient(mc -> java.util.Arrays.stream(mc.options.keyMappings)
				.filter(m -> m.getName().startsWith("key.tickreel."))
				.filter(m -> shown.values().stream().noneMatch(t -> t.endsWith(m.getTranslatedKeyMessage().getString())))
				.map(KeyMapping::getName).toList());
		support.check("every TickReel key is on the sheet " + missing, missing.isEmpty());
		support.check("redo is shown with Shift", "Shift+B".equals(shown.get("branch")));
		close(context);

		context.runOnClient(mc -> {
			for (KeyMapping mapping : mc.options.keyMappings) {
				if (mapping.getName().equals("key.tickreel.toggle_freeze")) {
					mapping.setKey(InputConstants.Type.KEYBOARD.getOrCreate(InputConstants.KEY_U));
				} else if (mapping.getName().equals("key.tickreel.open_help")
						|| mapping.getName().equals("key.tickreel.branch") || mapping.getName().equals("key.tickreel.cursor")) {
					mapping.setKey(InputConstants.UNKNOWN);
				}
			}
			KeyMapping.resetMapping();
		});
		open(context);
		Map<String, String> changed = context.computeOnClient(CheatSheetProbe::keyTexts);
		String unbound = context.computeOnClient(mc -> I18n.get("key.keyboard.unknown"));
		support.check("a new key is shown", "U".equals(changed.get("resume")));
		support.check("unbound keys say so (" + unbound + ")", unbound.equals(changed.get("branch"))
				&& unbound.equals(changed.get("cursor")) && unbound.equals(changed.get("help")));
		moveCursor(context, 0, 0);
		GameTestSupport.shot(context, "82_help_rebound");
		clickBox(context, "note.modes");
		support.check("without a cursor key, the overlays are switched in the settings",
				context.computeOnClient(CheatSheetProbe::detailText).contains(
						TextWrap.strip(translated(context, "tickreel.help.modes.text_unbound"))));
		close(context);

		context.runOnClient(mc -> {
			for (KeyMapping mapping : mc.options.keyMappings) {
				if (mapping.getName().equals("key.tickreel.open_help")) {
					mapping.setKey(InputConstants.Type.KEYBOARD.getOrCreate(InputConstants.KEY_Y));
				}
			}
			KeyMapping.resetMapping();
		});
		context.getInput().pressKey(InputConstants.KEY_I);
		context.waitTicks(4);
		support.check("after rebinding, I does not open it", context.computeOnClient(mc -> mc.gui.screen() == null));
		context.getInput().pressKey(InputConstants.KEY_Y);
		context.waitTicks(4);
		support.check("after rebinding, the new key opens it", context.computeOnClient(CheatSheetProbe::isOpen)
				&& "Y".equals(context.computeOnClient(CheatSheetProbe::keyTexts).get("help")));
		context.getInput().pressKey(InputConstants.KEY_Y);
		context.waitTicks(4);
		support.check("after rebinding, the new key closes it", context.computeOnClient(mc -> mc.gui.screen() == null));
		resetKeys(context);
	}

	/** 大きさ・言語・普通と小さいバーの設定ごとに、両方のページの配置を確かめる。 */
	private void layouts(ClientGameTestContext context) {
		for (String lang : new String[] {"en_us", "ja_jp"}) {
			GameTestSupport.setLanguage(context, lang);
			for (int[] window : WINDOWS) {
				resize(context, window);
				String where = window[0] / 2 + "x" + window[1] / 2 + "_" + lang;
				for (boolean compact : new boolean[] {false, true}) {
					StepConfig.get().setCompactBar(compact);
					layout(context, where + (compact ? "_compact" : ""));
				}
				StepConfig.get().setCompactBar(false);
			}
		}
		// 押すたびに切り替える設定と、ログをたたんでいるとき
		StepConfig.get().setCursorMode(CursorMode.TOGGLE);
		StepConfig.get().setLogFolded(true);
		resize(context, new int[] {1920, 1080});
		layout(context, "960x540_toggle_folded");
		StepConfig.get().setCursorMode(CursorMode.HOLD);
		StepConfig.get().setLogFolded(false);
	}

	private void layout(ClientGameTestContext context, String where) {
		open(context);
		moveCursor(context, 0, 0);
		int[] bar = context.computeOnClient(CheatSheetProbe::boxes).get("bar");
		support.check(where + ": the sheet shows the full-size bar (" + bar[2] + "x" + bar[3] + ")", bar[3] > 90);
		page(context, where + "_p1");
		if (where.startsWith("480x270") || where.startsWith("427x240")) {
			barRowsVisible(context, where);
		}
		// 長い説明を選んでも、詳しい説明の行がほかに重ならない
		for (String name : new String[] {"bar.resume", "bar.cursor", "bar.branch", "bar.compact"}) {
			clickBox(context, name);
			moveCursor(context, 0, 0);
			List<String> problems = geometry(context);
			support.check(where + ": the detail of " + name + " fits " + problems, problems.isEmpty());
			if (name.equals("bar.resume")) {
				GameTestSupport.shot(context, "81_help_" + where + "_p1_picked");
			}
			clickBox(context, name);
		}
		clickBox(context, "tab.overlays");
		moveCursor(context, 0, 0);
		List<String> cards = context.computeOnClient(CheatSheetProbe::boxes).keySet().stream()
				.filter(n -> n.startsWith("card.")).toList();
		List<String> spill = context.computeOnClient(CheatSheetProbe::cardProblems);
		support.check(where + ": " + cards.size() + " cards hold their texts " + spill, cards.size() == 8 && spill.isEmpty());
		page(context, where + "_p2");
		close(context);
	}

	/** 縦の一覧でも、バーの 5 段の説明（世界の表示とログ以外）はスクロールせずに全部見える。 */
	private void barRowsVisible(ClientGameTestContext context, String where) {
		int[] area = context.computeOnClient(CheatSheetProbe::scrollArea);
		Map<String, int[]> notes = new LinkedHashMap<>(context.computeOnClient(CheatSheetProbe::boxes));
		notes.keySet().removeIf(n -> !n.startsWith("note.") || n.matches("note\\.(order|schedule|log)"));
		List<String> hidden = notes.entrySet().stream()
				.filter(e -> e.getValue()[1] < area[1] || e.getValue()[1] + e.getValue()[3] > area[1] + area[3])
				.map(Map.Entry::getKey).toList();
		support.check(where + ": all " + notes.size() + " notes of the bar rows are visible without scrolling " + hidden,
				"stacked".equals(context.computeOnClient(CheatSheetProbe::arrangement)) && notes.size() == 12
						&& hidden.isEmpty());
	}

	/** 重なりとはみ出しを確かめて撮る。スクロールするときは最後まで届くことも。 */
	private void page(ClientGameTestContext context, String where) {
		String arrangement = context.computeOnClient(CheatSheetProbe::arrangement);
		List<String> problems = geometry(context);
		support.check(where + " (" + arrangement + "): nothing overlaps or sticks out " + problems, problems.isEmpty());
		GameTestSupport.shot(context, "81_help_" + where);
		int[] area = context.computeOnClient(CheatSheetProbe::scrollArea);
		if (area[4] == 0) {
			return;
		}
		moveCursor(context, area[0] + area[2] / 2.0, area[1] + area[3] / 2.0);
		for (int i = 0; i < area[4] / 18 + 2; i++) {
			context.getInput().scroll(-1);
		}
		context.waitTicks(3);
		Set<String> scrolled = context.computeOnClient(CheatSheetProbe::scrolled);
		int bottom = context.computeOnClient(CheatSheetProbe::boxes).entrySet().stream()
				.filter(e -> scrolled.contains(e.getKey())).mapToInt(e -> e.getValue()[1] + e.getValue()[3]).max().orElseThrow();
		support.check(where + ": the wheel reaches the last item (" + bottom + " <= " + (area[1] + area[3]) + ")",
				bottom <= area[1] + area[3]);
		moveCursor(context, 0, 0);
		GameTestSupport.shot(context, "81_help_" + where + "_bottom");
		for (int i = 0; i < area[4] / 18 + 2; i++) {
			moveCursor(context, area[0] + area[2] / 2.0, area[1] + area[3] / 2.0);
			context.getInput().scroll(1);
		}
		context.waitTicks(3);
		moveCursor(context, 0, 0);
	}

	/**
	 * 重なりとはみ出し。固定の部品（ボタン・バー・横の説明・札・詳しい説明・ログ）どうし、スクロールする中身どうし、
	 * スクロールの範囲と固定の部品が重ならないこと。キーの表示は説明の中、バーの部分はバーの中。
	 */
	private List<String> geometry(ClientGameTestContext context) {
		int guiW = context.computeOnClient(mc -> mc.getWindow().getGuiScaledWidth());
		int guiH = context.computeOnClient(mc -> mc.getWindow().getGuiScaledHeight());
		String arrangement = context.computeOnClient(CheatSheetProbe::arrangement);
		int page = context.computeOnClient(CheatSheetProbe::page);
		Map<String, int[]> boxes = context.computeOnClient(CheatSheetProbe::boxes);
		Set<String> scrolled = context.computeOnClient(CheatSheetProbe::scrolled);
		int[] area = context.computeOnClient(CheatSheetProbe::scrollArea);
		List<String> problems = new ArrayList<>();

		Map<String, int[]> fixed = new LinkedHashMap<>();
		Map<String, int[]> moving = new LinkedHashMap<>();
		boxes.forEach((name, b) -> {
			boolean inScroll = scrolled.contains(name);
			if (b[0] < 0 || b[0] + b[2] > guiW || !inScroll && (b[1] < 0 || b[1] + b[3] > guiH)) {
				problems.add(name + " is off the screen");
			}
			if (inScroll && (b[0] < area[0] || b[0] + b[2] > area[0] + area[2])) {
				problems.add(name + " is wider than the list");
			}
			if (name.startsWith("kbd.")) {
				int[] note = boxes.get("note." + name.split("\\.")[1]);
				if (note != null && !contains(note, b)) {
					problems.add(name + " is outside its note");
				}
			} else if (name.startsWith("bar.")) {
				if (!contains(boxes.get("bar"), b)) {
					problems.add(name + " is outside the bar");
				}
			} else if (inScroll) {
				moving.put(name, b);
			} else if (!name.equals("log") || page == 1 && !"stacked".equals(arrangement)) {
				// 表示の意味のページと縦の一覧は、ログの上に重ねて出す
				fixed.put(name, b);
			}
		});
		problems.addAll(overlapping(fixed));
		problems.addAll(overlapping(moving));
		if (area[2] > 0) {
			int[] list = {area[0], area[1], area[2], area[3]};
			if (area[1] < 0 || area[1] + area[3] > guiH || area[3] < 40) {
				problems.add("the list area is " + area[1] + "+" + area[3]);
			}
			fixed.forEach((name, b) -> {
				if (overlaps(list, b)) {
					problems.add("the list covers " + name);
				}
			});
		}
		return problems;
	}

	/** 4 つの隅: 普段のバーと同じ位置と大きさで、説明は重ならない。 */
	private void corners(ClientGameTestContext context) {
		GameTestSupport.setLanguage(context, "ja_jp");
		for (BarCorner corner : BarCorner.values()) {
			StepConfig.get().setBarCorner(corner);
			for (int[] window : new int[][] {{1920, 1080}, {1280, 720}, {854, 480}}) {
				resize(context, window);
				String where = corner.name().toLowerCase(Locale.ROOT) + "_" + window[0] / 2 + "x" + window[1] / 2;
				context.waitTicks(3);
				int[] hud = context.computeOnClient(PlaybackBarProbe::bar);
				open(context);
				moveCursor(context, 0, 0);
				int[] bar = context.computeOnClient(CheatSheetProbe::boxes).get("bar");
				if (!"stacked".equals(context.computeOnClient(CheatSheetProbe::arrangement))) {
					support.check(where + ": the bar is where the HUD draws it", java.util.Arrays.equals(hud, bar));
				}
				page(context, where + "_p1");
				clickBox(context, "bar.back");
				moveCursor(context, 0, 0);
				List<String> problems = geometry(context);
				support.check(where + ": picking keeps it tidy " + problems, problems.isEmpty());
				GameTestSupport.shot(context, "81_help_" + where + "_p1_picked");
				clickBox(context, "tab.overlays");
				moveCursor(context, 0, 0);
				page(context, where + "_p2");
				close(context);
			}
		}
		StepConfig.get().setBarCorner(BarCorner.BOTTOM_RIGHT);
	}

	// ---- 部品 ----

	private void open(ClientGameTestContext context) {
		context.runOnClient(CheatSheetProbe::open);
		context.waitTicks(3);
		support.verify("the cheat sheet is open", context.computeOnClient(CheatSheetProbe::isOpen));
	}

	private static void close(ClientGameTestContext context) {
		context.getInput().pressKey(InputConstants.KEY_ESCAPE);
		context.waitTicks(3);
	}

	/** 名前の部品を押す。スクロールの外にあれば、見える所まで回してから。 */
	private void clickBox(ClientGameTestContext context, String name) {
		int[] box = context.computeOnClient(CheatSheetProbe::boxes).get(name);
		support.verify(name + " exists", box != null);
		Set<String> scrolled = context.computeOnClient(CheatSheetProbe::scrolled);
		if (scrolled.contains(name)) {
			int[] area = context.computeOnClient(CheatSheetProbe::scrollArea);
			moveCursor(context, area[0] + area[2] / 2.0, area[1] + area[3] / 2.0);
			for (int i = 0; i < 80 && (box[1] < area[1] || box[1] + box[3] > area[1] + area[3]); i++) {
				context.getInput().scroll(box[1] < area[1] ? 1 : -1);
				context.waitTicks(1);
				box = context.computeOnClient(CheatSheetProbe::boxes).get(name);
			}
		}
		// 説明はキーの表示を避けて、左端の文の所を押す
		click(context, name.startsWith("note.") ? new int[] {box[0] + 1, box[1] + 1, 4, 6} : box);
	}

	private static void resize(ClientGameTestContext context, int[] window) {
		context.getInput().resizeWindow(window[0], window[1]);
		GameTestSupport.setGuiScale(context, 2);
	}

	private static String translated(ClientGameTestContext context, String key) {
		return context.computeOnClient(mc -> I18n.get(key));
	}

	private static List<Boolean> modes() {
		return java.util.Arrays.stream(DisplayMode.values()).map(StepConfig.get()::modeOn).toList();
	}

	private static void defaultModes() {
		for (DisplayMode mode : DisplayMode.values()) {
			StepConfig.get().setMode(mode, mode.defaultOn());
		}
	}

	private static List<String> overlapping(Map<String, int[]> rects) {
		List<String> problems = new ArrayList<>();
		List<String> names = List.copyOf(rects.keySet());
		for (int i = 0; i < names.size(); i++) {
			for (int j = i + 1; j < names.size(); j++) {
				if (overlaps(rects.get(names.get(i)), rects.get(names.get(j)))) {
					problems.add(names.get(i) + " / " + names.get(j));
				}
			}
		}
		return problems;
	}

	private static boolean contains(int[] outer, int[] b) {
		return b[0] >= outer[0] && b[1] >= outer[1] && b[0] + b[2] <= outer[0] + outer[2] && b[1] + b[3] <= outer[1] + outer[3];
	}

	private static boolean overlaps(int[] a, int[] b) {
		return a[0] < b[0] + b[2] && b[0] < a[0] + a[2] && a[1] < b[1] + b[3] && b[1] < a[1] + a[3];
	}

	private static void moveCursor(ClientGameTestContext context, double guiX, double guiY) {
		double scale = context.computeOnClient(mc -> (double) mc.getWindow().getGuiScale());
		context.getInput().setCursorPos(guiX * scale, guiY * scale);
		context.waitTick();
	}

	private static void click(ClientGameTestContext context, int[] r) {
		moveCursor(context, r[0] + r[2] / 2.0, r[1] + r[3] / 2.0);
		// 26.x のマウスの左ボタン（SDL の番号）
		context.getInput().pressMouse(1);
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
}
