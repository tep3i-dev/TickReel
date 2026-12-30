package io.github.tep3idev.tickreel.client;

import java.util.List;
import java.util.Map;
import java.util.Set;

import net.minecraft.client.Minecraft;

/**
 * gametest がチートシートの画面を確かめるための入口（ゲーム本体は使わない）。
 * 位置は GUI 座標（x, y, 幅, 高さ）。チートシートが開いていなければ false（{@link #isOpen} 以外は呼ばない）。
 */
public final class CheatSheetProbe {
	private CheatSheetProbe() {
	}

	private static CheatSheetScreen screen(Minecraft mc) {
		return mc.gui.screen() instanceof CheatSheetScreen screen ? screen : null;
	}

	/** 開く（戻る画面なし = 閉じたらゲームに戻る）。 */
	public static void open(Minecraft mc) {
		mc.gui.setScreen(new CheatSheetScreen(null));
	}

	public static boolean isOpen(Minecraft mc) {
		return screen(mc) != null;
	}

	/** いまのページ（1 = 操作、2 = 表示の意味）。 */
	public static int page(Minecraft mc) {
		return screen(mc).page();
	}

	/** 説明の置き方（aligned・flow・stacked）。 */
	public static String arrangement(Minecraft mc) {
		return screen(mc).arrangement();
	}

	/**
	 * 名前を付けた矩形。ボタンは tab.controls・tab.overlays・keys・close、バーは bar と bar.部分、説明は note.項目、
	 * キーの表示は kbd.項目.部分、世界の表示とログの札は tag.order・tag.schedule・tag.log、カードは card.モード、
	 * ほかに detail（詳しい説明）と log（出来事のログ）。
	 */
	public static Map<String, int[]> boxes(Minecraft mc) {
		return screen(mc).boxes();
	}

	/** スクロールする中身の名前。 */
	public static Set<String> scrolled(Minecraft mc) {
		return screen(mc).scrolledNames();
	}

	/** スクロールする範囲（x, y, 幅, 高さ, スクロールできる量）。 */
	public static int[] scrollArea(Minecraft mc) {
		return screen(mc).scrollArea();
	}

	public static String selected(Minecraft mc) {
		return screen(mc).selected();
	}

	/** 光っている部品の名前。 */
	public static Set<String> lit(Minecraft mc) {
		return screen(mc).litNames();
	}

	/** 出しているキー（部分 → 表示）。 */
	public static Map<String, String> keyTexts(Minecraft mc) {
		return screen(mc).keyTexts();
	}

	/** 詳しい説明の文字。 */
	public static String detailText(Minecraft mc) {
		return screen(mc).detailText();
	}

	/** 線でつないでいる札。 */
	public static Set<String> linedTags(Minecraft mc) {
		return screen(mc).linedTags();
	}

	/** 文字がはみ出しているカード。 */
	public static List<String> cardProblems(Minecraft mc) {
		return screen(mc).cardProblems();
	}
}
