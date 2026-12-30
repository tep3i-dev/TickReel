package io.github.tep3idev.tickreel.client;

import net.minecraft.client.Minecraft;

import io.github.tep3idev.tickreel.DisplayMode;
import io.github.tep3idev.tickreel.StepConfig;

/**
 * gametest が再生バーのマウス操作を確かめるための入口（ゲーム本体は使わない）。
 * ボタンやトラックの位置（GUI 座標: x, y, 幅, 高さ）と、Alt のカーソル画面が開いているかを返す。
 */
public final class PlaybackBarProbe {
	private PlaybackBarProbe() {
	}

	private static PlaybackBar.Layout layout(Minecraft mc) {
		return PlaybackBar.layout(mc.font, StepConfig.get().barCorner(), StepConfig.get().compactBar(),
				mc.getWindow().getGuiScaledWidth(), mc.getWindow().getGuiScaledHeight());
	}

	/** ボタンの位置。名前は {@code PlaybackBar.Button} の定数名（FIRST, REVERSE, BACK, PAUSE, FORWARD, PLAY, LAST, SPEED_DOWN, SPEED_UP, BRANCH, HELP, RESUME, SETTINGS, COMPACT）。 */
	public static int[] button(Minecraft mc, String name) {
		PlaybackBar.Rect r = layout(mc).buttons().get(PlaybackBar.Button.valueOf(name));
		return r == null ? null : new int[] {r.x(), r.y(), r.w(), r.h()};
	}

	/** 一番下の行の、案内の文を置いた残り（負なら入りきらない）。live・toggle は案内の文の種類。 */
	public static int hintSpace(Minecraft mc, boolean live, boolean toggle) {
		PlaybackBar.Layout layout = layout(mc);
		int textW = mc.font.width(PlaybackBar.hintText(live, toggle, PlaybackBarScreen.keyName()));
		return layout.hint().w() - textW;
	}

	/** 時間の帯の説明の文（1 行ずつ）。 */
	public static java.util.List<String> trackTooltip() {
		return PlaybackBarScreen.trackTooltip(StepClientState.status()).stream().map(c -> c.getString()).toList();
	}

	/** 表示モードのボタンの説明の文（番号 n のモード）。 */
	public static String chipTooltip(int number) {
		return PlaybackBarScreen.chipTooltip(DisplayMode.byNumber(number)).getString();
	}

	/** トラックの位置。小さくしているときは null。 */
	public static int[] track(Minecraft mc) {
		PlaybackBar.Rect r = layout(mc).track();
		return r == null ? null : new int[] {r.x(), r.y(), r.w(), r.h()};
	}

	/** バー全体の位置。 */
	public static int[] bar(Minecraft mc) {
		PlaybackBar.Rect r = layout(mc).bar();
		return new int[] {r.x(), r.y(), r.w(), r.h()};
	}

	/** Alt を押している間のカーソル画面が開いているか。 */
	public static boolean cursorScreenOpen(Minecraft mc) {
		return mc.gui.screen() instanceof PlaybackBarScreen;
	}

	/** SEEK を送った回数（ドラッグで送りすぎていないかの確認用）。 */
	public static int seekSends() {
		return StepKeys.seekSends();
	}
}
