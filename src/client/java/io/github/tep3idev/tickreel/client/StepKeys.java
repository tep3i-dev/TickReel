package io.github.tep3idev.tickreel.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

import io.github.tep3idev.tickreel.PlaybackBarMath;
import io.github.tep3idev.tickreel.PlaybackClock;
import io.github.tep3idev.tickreel.TickReel;
import io.github.tep3idev.tickreel.StatusPayload;
import io.github.tep3idev.tickreel.StepAction;
import io.github.tep3idev.tickreel.StepPayload;

/**
 * M = 停止/再開、. (ピリオド) = 1 tick 進む、, (カンマ) = 1 tick 戻る（Shift を押していれば 10 tick）、N = タイムライン画面。
 * [ = 逆再生、] = 再生（再生中にもう一度で一時停止）、- = 速度を下げる、= = 速度を上げる、Home / End = 記録の一番古い位置 / 先端へ、
 * Shift+B = 分岐（ここから計算し直す）。K = 設定画面を開く。I = チートシートを開く（もう一度で閉じる）。コントロール設定で変えられる。
 * 押したらサーバーへ payload を送り、サーバー側で tick manager・再生の時計を操作する（権限・停止中かの確認も結果のアクションバーもサーバー側）。
 */
public final class StepKeys {
	private static final KeyMapping.Category CATEGORY = KeyMapping.Category.register(TickReel.id("main"));

	private static KeyMapping toggleFreeze;
	private static KeyMapping stepForward;
	private static KeyMapping stepBack;
	private static KeyMapping timeline;
	private static KeyMapping reverse;
	private static KeyMapping play;
	private static KeyMapping speedDown;
	private static KeyMapping speedUp;
	private static KeyMapping seekFirst;
	private static KeyMapping seekLast;
	private static KeyMapping branch;
	private static KeyMapping cursor;
	private static KeyMapping openSettings;
	private static KeyMapping openHelp;
	/** チートシートをキーで閉じた。キーを離すまで、キーリピートで開き直さない。 */
	private static boolean helpClosedByKey;

	/** 速度のキーを押してから、サーバーの値が届くまで待つ間（クライアント tick）。 */
	private static final int PENDING_TICKS = 10;
	private static long tickCount;
	private static int seekSends;
	private static int pendingSpeed;
	private static long pendingSpeedUntil;

	private StepKeys() {
	}

	public static void register() {
		toggleFreeze = key("toggle_freeze", InputConstants.KEY_M);
		stepForward = key("step_forward", InputConstants.KEY_PERIOD);
		stepBack = key("step_back", InputConstants.KEY_COMMA);
		timeline = key("timeline", InputConstants.KEY_N);
		reverse = key("reverse", InputConstants.KEY_LBRACKET);
		play = key("play", InputConstants.KEY_RBRACKET);
		speedDown = key("speed_down", InputConstants.KEY_MINUS);
		speedUp = key("speed_up", InputConstants.KEY_EQUALS);
		seekFirst = key("seek_first", InputConstants.KEY_HOME);
		seekLast = key("seek_last", InputConstants.KEY_END);
		branch = key("branch", InputConstants.KEY_B);
		cursor = key("cursor", InputConstants.KEY_LALT);
		openSettings = key("open_settings", InputConstants.KEY_K);
		openHelp = key("open_help", InputConstants.KEY_I);
		ClientTickEvents.END_CLIENT_TICK.register(StepKeys::onTick);
	}

	/** このモッドのキー（コントロール設定に出るもの）すべて。「キー操作」の画面もこの順に並べる。 */
	static KeyMapping[] own() {
		return new KeyMapping[] {toggleFreeze, stepForward, stepBack, timeline, reverse, play, speedDown, speedUp, seekFirst, seekLast,
				branch, cursor, openSettings, openHelp};
	}

	/** 設定画面を開くキー。 */
	static KeyMapping openSettingsKey() {
		return openSettings;
	}

	/** チートシートを開くキー（チートシートの中で押すと閉じる）。 */
	static KeyMapping openHelpKey() {
		return openHelp;
	}

	static Component openHelpKeyName() {
		return keyName(openHelp);
	}

	/** チートシートがキーで閉じられた。 */
	static void helpClosedByKey() {
		helpClosedByKey = true;
	}

	/**
	 * 再生バーのカーソル画面（{@link PlaybackBarScreen}）が開いている間、画面が受けたこのモッドのキーを、画面が無いときと同じ扱いにする
	 * （押した回数を数える。実際の処理は次の onTick）。画面を開くと vanilla は全キーを離した状態にして、キーの処理も止めるため。
	 * @return このモッドのキーとして扱った
	 */
	static boolean forwardPress(InputConstants.Key key, boolean repeat) {
		boolean handled = false;
		for (KeyMapping mapping : own()) {
			if (mapping != null && mapping.matches(key)) {
				handled = true;
			}
		}
		if (handled) {
			if (!repeat) {
				KeyMapping.click(key);
			}
			KeyMapping.set(key, true);
		}
		return handled;
	}

	static boolean forwardRelease(InputConstants.Key key) {
		for (KeyMapping mapping : own()) {
			if (mapping != null && mapping.matches(key)) {
				KeyMapping.set(key, false);
				return true;
			}
		}
		return false;
	}

	/** カーソルを出すキー（押している間だけ）。 */
	static KeyMapping cursorKey() {
		return cursor;
	}

	/** キーの表示名（コントロール設定で割り当てたとおり。tooltip・案内の文言用）。 */
	static Component keyName(KeyMapping mapping) {
		return mapping.getTranslatedKeyMessage();
	}

	static Component reverseKeyName() {
		return keyName(reverse);
	}

	static Component playKeyName() {
		return keyName(play);
	}

	static Component stepBackKeyName() {
		return keyName(stepBack);
	}

	static Component stepForwardKeyName() {
		return keyName(stepForward);
	}

	static Component speedKeyNames() {
		return Component.literal(speedDown.getTranslatedKeyMessage().getString() + " / " + speedUp.getTranslatedKeyMessage().getString());
	}

	static Component seekFirstKeyName() {
		return keyName(seekFirst);
	}

	static Component seekLastKeyName() {
		return keyName(seekLast);
	}

	static Component branchKeyName() {
		return Component.literal("Shift+" + branch.getTranslatedKeyMessage().getString());
	}

	static Component toggleKeyName() {
		return keyName(toggleFreeze);
	}

	private static KeyMapping key(String name, int code) {
		return KeyMappingHelper.registerKeyMapping(new KeyMapping("key.tickreel." + name, code, CATEGORY));
	}

	private static void onTick(Minecraft mc) {
		tickCount++;
		while (toggleFreeze.consumeClick()) {
			send(mc, StepAction.TOGGLE_FREEZE);
		}
		while (stepForward.consumeClick()) {
			send(mc, StepAction.STEP_FORWARD, PlaybackBarMath.stepCount(mc.hasShiftDown()));
		}
		while (stepBack.consumeClick()) {
			send(mc, StepAction.STEP_BACK, PlaybackBarMath.stepCount(mc.hasShiftDown()));
		}
		while (timeline.consumeClick()) {
			if (mc.player != null && mc.gui.screen() == null) {
				mc.gui.setScreen(new TimelineScreen());
			}
		}
		while (reverse.consumeClick()) {
			toggleClock(mc, StepAction.REVERSE, PlaybackClock.Mode.REVERSE);
		}
		while (play.consumeClick()) {
			toggleClock(mc, StepAction.PLAY, PlaybackClock.Mode.FORWARD);
		}
		while (speedDown.consumeClick()) {
			shiftSpeed(mc, -1);
		}
		while (speedUp.consumeClick()) {
			shiftSpeed(mc, 1);
		}
		while (seekFirst.consumeClick()) {
			seek(mc, true);
		}
		while (seekLast.consumeClick()) {
			seek(mc, false);
		}
		while (branch.consumeClick()) {
			// B だけでは何もしない（Shift を押しながら）。判定はキーの処理の中で行う
			if (mc.hasShiftDown()) {
				send(mc, StepAction.BRANCH);
			}
		}
		while (openSettings.consumeClick()) {
			if (mc.player == null) {
				continue;
			}
			// カーソル画面からは ⚙ と同じ扱い（Alt を押したままでも、閉じたあと開き直さない）
			if (mc.gui.screen() instanceof PlaybackBarScreen bar) {
				bar.openSettings();
			} else if (mc.gui.screen() == null) {
				mc.gui.setScreen(new SettingsScreen(null));
			}
		}
		while (openHelp.consumeClick()) {
			if (mc.player == null || helpClosedByKey) {
				continue;
			}
			if (mc.gui.screen() instanceof PlaybackBarScreen bar) {
				bar.openHelp();
			} else if (mc.gui.screen() == null) {
				mc.gui.setScreen(new CheatSheetScreen(null));
			}
		}
		// 画面を閉じた直後の KeyMapping は押されていない扱いになるので、実際のキーの状態を見る
		if (helpClosedByKey && !isDown(openHelp)) {
			helpClosedByKey = false;
		}
	}

	/** キーボードに割り当てたキーは実際の状態、ほか（マウス）は KeyMapping の状態。 */
	private static boolean isDown(KeyMapping mapping) {
		InputConstants.Key bound = KeyMappingHelper.getBoundKeyOf(mapping);
		if (bound.getType() == InputConstants.Type.KEYBOARD && !mapping.isUnbound()) {
			return InputConstants.isKeyDown(bound.getValue());
		}
		return mapping.isDown();
	}

	/** 再生・逆再生のキー。いま同じ向きで動いていれば一時停止、そうでなければ始める（停止中でなければサーバーが知らせる）。 */
	static void toggleClock(Minecraft mc, StepAction start, PlaybackClock.Mode mode) {
		StatusPayload status = StepClientState.status();
		boolean running = status != null && PlaybackClock.Mode.fromId(status.mode()) == mode;
		send(mc, running ? StepAction.PAUSE : start);
	}

	/**
	 * 速度の段階を 1 つ動かす（端で止まる）。段階はサーバーの値（StatusPayload）から数える。
	 * 送った直後は StatusPayload がまだ古いので、短い間は送った値を基準にする（続けて押しても 1 つずつ動く）。
	 */
	static void shiftSpeed(Minecraft mc, int delta) {
		StatusPayload status = StepClientState.status();
		if (status == null) {
			return;
		}
		int base = tickCount < pendingSpeedUntil ? pendingSpeed : status.speedIndex();
		int index = PlaybackBarMath.shiftSpeed(base, delta);
		pendingSpeed = index;
		pendingSpeedUntil = tickCount + PENDING_TICKS;
		send(mc, StepAction.SET_SPEED, index);
	}

	/** Home / End: 記録の一番古い位置 / 先端へ（SEEK）。 */
	static void seek(Minecraft mc, boolean oldest) {
		StatusPayload status = StepClientState.status();
		if (status != null) {
			seekTo(mc, oldest ? status.oldest() : status.tip());
		}
	}

	/** 目標の論理 tick へ動く（SEEK）。範囲内はなぞる・戻す、先端より先は先端までなぞってから実際に計算する（サーバー側で決まる）。 */
	static void seekTo(Minecraft mc, long target) {
		if (mc.player != null && ClientPlayNetworking.canSend(StepPayload.TYPE)) {
			seekSends++;
			ClientPlayNetworking.send(StepPayload.seek(target));
		}
	}

	/** SEEK を送った回数（gametest の確認用）。 */
	static int seekSends() {
		return seekSends;
	}

	/** タイムライン画面を開閉するキー（画面の中で押すと閉じる）。 */
	static KeyMapping timelineKey() {
		return timeline;
	}

	private static void send(Minecraft mc, StepAction action) {
		send(mc, action, 1);
	}

	/** サーバーへ操作を送る（権限の確認・結果のアクションバーはサーバー側）。 */
	static void send(Minecraft mc, StepAction action, int count) {
		if (mc.player == null || !ClientPlayNetworking.canSend(StepPayload.TYPE)) {
			return;
		}
		ClientPlayNetworking.send(StepPayload.of(action, count));
	}
}
