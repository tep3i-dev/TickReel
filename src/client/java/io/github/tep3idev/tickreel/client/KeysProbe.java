package io.github.tep3idev.tickreel.client;

import java.util.List;

import net.minecraft.client.Minecraft;
import net.minecraft.client.input.KeyEvent;

/**
 * gametest が設定画面の「キー操作」のタブを確かめるための入口（ゲーム本体は使わない）。
 * 位置は GUI 座標（x, y, 幅, 高さ）。行の名前は "key.tickreel." の後ろ。キー操作のタブが開いていなければ null / false。
 */
public final class KeysProbe {
	private KeysProbe() {
	}

	private static SettingsScreen screen(Minecraft mc) {
		return mc.gui.screen() instanceof SettingsScreen screen && screen.tab() == SettingsScreen.Tab.KEYS ? screen : null;
	}

	public static boolean isOpen(Minecraft mc) {
		return screen(mc) != null;
	}

	/** 行の名前（翻訳キー）の一覧（並びの順）。 */
	public static List<String> rows(Minecraft mc) {
		return screen(mc).partNames().stream().filter(name -> name.startsWith("KEY_"))
				.map(name -> "key.tickreel." + name.substring("KEY_".length())).toList();
	}

	/** その行を画面の中にスクロールする。 */
	public static void reveal(Minecraft mc, String name) {
		screen(mc).reveal("KEY_" + name);
	}

	private static ConfigWidgets.KeyButton key(Minecraft mc, String name) {
		return (ConfigWidgets.KeyButton) screen(mc).part("KEY_" + name);
	}

	public static int[] changeButton(Minecraft mc, String name) {
		return SettingsScreen.bounds(key(mc, name));
	}

	public static int[] resetButton(Minecraft mc, String name) {
		return SettingsScreen.bounds(screen(mc).part("RESET_" + name));
	}

	public static boolean resetActive(Minecraft mc, String name) {
		return screen(mc).part("RESET_" + name).active;
	}

	/** いまのキーのボタンの文字。 */
	public static String keyText(Minecraft mc, String name) {
		return key(mc, name).shownText().getString();
	}

	/** いまのキーのボタンが赤か（重なりの表示）。 */
	public static boolean keyIsRed(Minecraft mc, String name) {
		return key(mc, name).red();
	}

	/** 重なっている相手の名前（行の下に出すもの）。重なっていなければ null。 */
	public static String collisionText(Minecraft mc, String name) {
		return screen(mc).collisionText(name);
	}

	/** キーの押しっぱなし（repeat）を画面に届ける（gametest の入力では作れないので、直接呼ぶ）。 */
	public static void repeatKey(Minecraft mc, int code) {
		screen(mc).keyPressed(new KeyEvent(code, 0, 0, true));
	}

	/** スクロール位置。 */
	public static int scroll(Minecraft mc) {
		return screen(mc).scroll();
	}

	/** フォーカスのある部品の名前（KEY_名前 など）。無ければ null。 */
	public static String focused(Minecraft mc) {
		return screen(mc).focusedName();
	}

	/** 一覧の上端・下端・スクロールできる量。 */
	public static int[] listArea(Minecraft mc) {
		int[] area = screen(mc).panelArea();
		return new int[] {area[1], area[1] + area[3], area[4]};
	}

	/** 下の帯の「初期値に戻す」（キー操作のタブでは、TickReel のキーをすべて初期値にする）。 */
	public static int[] resetAllButton(Minecraft mc) {
		return SettingsScreen.bounds(screen(mc).part("RESET"));
	}

	public static int[] doneButton(Minecraft mc) {
		return SettingsScreen.bounds(screen(mc).part("DONE"));
	}
}
