package io.github.tep3idev.tickreel.client;

import com.terraformersmc.modmenu.api.ConfigScreenFactory;
import com.terraformersmc.modmenu.api.ModMenuApi;

/**
 * Mod Menu の連携（任意）。Mod Menu の一覧の TickReel の設定ボタンから設定画面を開く（閉じたら Mod Menu に戻る）。
 * Mod Menu はコンパイルだけに使う依存で、入っていなければこのクラスは読み込まれない
 * （fabric.mod.json の entrypoints "modmenu" は Mod Menu だけが読む）。
 */
public final class TickReelModMenu implements ModMenuApi {
	@Override
	public ConfigScreenFactory<?> getModConfigScreenFactory() {
		return SettingsScreen::new;
	}
}
