package io.github.tep3idev.tickreel.client;

import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.multiplayer.ClientLevel;

import io.github.tep3idev.tickreel.BarCorner;
import io.github.tep3idev.tickreel.PowerPayload;
import io.github.tep3idev.tickreel.TickReel;
import io.github.tep3idev.tickreel.StatusPayload;
import io.github.tep3idev.tickreel.StepConfig;
import io.github.tep3idev.tickreel.TickEventsPayload;

/**
 * 画面の端の HUD。停止中は再生バー（{@link PlaybackBar}）、停止していないときは小さな「● 記録中」だけを出す。
 * 置く隅は設定（config/tickreel.json の barCorner、`/treel config corner`）。
 * 停止の状態は vanilla がサーバーから同期しているクライアント側の値（ClientLevel#tickRateManager().isFrozen()）、
 * 記録の位置・再生の状態はサーバーから届く StatusPayload を読む（届いていなければ、停止中は最小の表示、停止していなければ何も出さない）。
 */
public final class StepHud {
	private StepHud() {
	}

	public static void register() {
		HudElementRegistry.addLast(TickReel.id("hud"), StepHud::render);
	}

	private static void render(GuiGraphicsExtractor graphics) {
		Minecraft mc = Minecraft.getInstance();
		ClientLevel level = mc.level;
		if (level == null) {
			return;
		}
		// F1 で HUD を消しているとき、F3 のデバッグ画面を開いているときは描かない
		if (mc.gui.hud.isHidden() || mc.gui.hud.getDebugOverlay().showDebugScreen()) {
			return;
		}
		Font font = mc.font;
		StatusPayload status = StepClientState.status();
		BarCorner corner = StepConfig.get().barCorner();
		int guiW = graphics.guiWidth();
		int guiH = graphics.guiHeight();
		// チートシートは自分でバーを描く（下にも出すと二重に見える）。ログは、説明の一覧が上にかぶるとき以外は出す
		boolean cheatSheet = mc.gui.screen() instanceof CheatSheetScreen;
		if (!level.tickRateManager().isFrozen()) {
			if (status != null && !cheatSheet) {
				PlaybackBar.drawPill(graphics, font, corner, guiW, guiH);
			}
			return;
		}
		if (status == null) {
			if (!cheatSheet) {
				PlaybackBar.drawMinimal(graphics, font, corner, guiW, guiH, level.getGameTime());
			}
			return;
		}
		PlaybackBar.Interaction interaction = PlaybackBarScreen.interaction();
		if (!cheatSheet) {
			PlaybackBar.drawBar(graphics, font, PlaybackBar.layout(font, corner, StepConfig.get().compactBar(), guiW, guiH),
					PlaybackBar.State.of(status), interaction);
		}
		TickEventsPayload events = currentEvents(mc);
		if (events != null && !(mc.gui.screen() instanceof CheatSheetScreen sheet && sheet.listShown())) {
			TickLog.draw(graphics, font, logLayout(font, guiW, guiH, events), events, TickLog.rows(events), interaction.live());
		}
	}

	/**
	 * 見ている tick の 1 tick 内の出来事（サーバーから停止中に届いたもの）。バーが出ていないとき、まだ届いていないとき、
	 * 古い payload（いまの tick と合わないもの）のときは null。世界の表示・ログはこれがあるときだけ描く。
	 */
	static TickEventsPayload currentEvents(Minecraft mc) {
		StatusPayload status = StepClientState.status();
		TickEventsPayload events = StepClientState.events();
		if (status == null || events == null || events.tick() != status.tick() || !barVisible(mc)) {
			return null;
		}
		return events;
	}

	/**
	 * 見ている tick の通電・方向のデータ（段 7。サーバーから停止中に届いたもの）。{@link #currentEvents} と同じ条件
	 * （バーが出ていない・まだ届いていない・古い payload のときは null）。
	 */
	static PowerPayload currentPower(Minecraft mc) {
		StatusPayload status = StepClientState.status();
		PowerPayload power = StepClientState.power();
		if (status == null || power == null || power.tick() != status.tick() || !barVisible(mc)) {
			return null;
		}
		return power;
	}

	/** ログの配置（バーと反対側の隅。バーに重なるときは上下へ逃がす）。HUD の描画と Alt 中のマウス操作の当たり判定が同じものを使う。 */
	static TickLog.Layout logLayout(Font font, int guiW, int guiH, TickEventsPayload events) {
		// チートシートは、小さくしたバーの設定でも普通のバーを出すので、ログもそれを避ける
		boolean compact = StepConfig.get().compactBar()
				&& !(Minecraft.getInstance().gui.screen() instanceof CheatSheetScreen);
		PlaybackBar.Layout bar = PlaybackBar.layout(font, StepConfig.get().barCorner(), compact, guiW, guiH);
		return TickLog.layout(font, StepConfig.get().barCorner(), guiW, guiH, bar.bar(), TickLog.rows(events).size(),
				StepConfig.get().logFolded());
	}

	/**
	 * 再生バーが出ているか（停止中で、記録の状況が届いていて、F1・F3 で隠していない）。
	 * Alt を押している間のマウス操作（{@link PlaybackBarScreen}）はこのときだけ開く。
	 */
	static boolean barVisible(Minecraft mc) {
		return mc.level != null && mc.player != null && !mc.gui.hud.isHidden() && !mc.gui.hud.getDebugOverlay().showDebugScreen()
				&& mc.level.tickRateManager().isFrozen() && StepClientState.status() != null;
	}
}
