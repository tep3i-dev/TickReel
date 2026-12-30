package io.github.tep3idev.tickreel.client;

import java.util.List;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;

import io.github.tep3idev.tickreel.DisplayMode;
import io.github.tep3idev.tickreel.SettingsMath.Field;

/**
 * gametest が設定画面を確かめるための入口（ゲーム本体は使わない）。
 * 位置は GUI 座標（x, y, 幅, 高さ）。設定画面が開いていなければ null / false。
 * 部品の名前は TAB_RECORD・TAB_VIEW・TAB_KEYS・RESET・DONE と、開いているタブの中身
 * （記録: RADIUS・HISTORY・MEMORY。表示: CORNER_隅の定数名・COMPACT・LOG・CURSOR_HOLD・CURSOR_TOGGLE・{@link DisplayMode} の定数名。
 * キー操作: KEY_名前・RESET_名前）。
 */
public final class SettingsProbe {
	private SettingsProbe() {
	}

	private static SettingsScreen screen(Minecraft mc) {
		return mc.gui.screen() instanceof SettingsScreen screen ? screen : null;
	}

	/** 設定画面の記録のタブを開く（バーの ⚙ を押さずに。戻る画面なし = 閉じたらゲームに戻る）。 */
	public static void open(Minecraft mc) {
		open(mc, "RECORD");
	}

	/** tab（RECORD・VIEW・KEYS）を開いた設定画面を出す。 */
	public static void open(Minecraft mc, String tab) {
		mc.gui.setScreen(new SettingsScreen(null, SettingsScreen.Tab.valueOf(tab)));
	}

	/** 設定画面が開いているか。 */
	public static boolean isOpen(Minecraft mc) {
		return screen(mc) != null;
	}

	/** 開いているタブ（RECORD・VIEW・KEYS）。 */
	public static String tab(Minecraft mc) {
		SettingsScreen s = screen(mc);
		return s == null ? null : s.tab().name();
	}

	/** 入力欄の文字。名前は {@link Field} の定数名（RADIUS, HISTORY, MEMORY）。タブを移っていても読める。 */
	public static String fieldText(Minecraft mc, String name) {
		SettingsScreen s = screen(mc);
		return s == null ? null : s.value(Field.valueOf(name));
	}

	/** 部品の位置。開いているタブに無ければ null。 */
	public static int[] button(Minecraft mc, String name) {
		SettingsScreen s = screen(mc);
		return s == null ? null : SettingsScreen.bounds(s.part(name));
	}

	/** その部品が見えるところまでスクロールする。 */
	public static void reveal(Minecraft mc, String name) {
		screen(mc).reveal(name);
	}

	/** 開いている画面の部品の名前。 */
	public static List<String> names(Minecraft mc) {
		return screen(mc).partNames();
	}

	/** 中身の見えている範囲（x, y, 幅, 高さ）と、スクロールできる量。 */
	public static int[] panelArea(Minecraft mc) {
		return screen(mc).panelArea();
	}

	/** 文字がボタンに収まっていない部品の名前。 */
	public static List<String> clipped(Minecraft mc) {
		SettingsScreen s = screen(mc);
		return s.partNames().stream().filter(name -> {
			AbstractWidget widget = s.part(name);
			return widget instanceof ConfigWidgets.Base base && !base.fits();
		}).toList();
	}
}
