package io.github.tep3idev.tickreel.client;

import java.util.ArrayList;
import java.util.List;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

import io.github.tep3idev.tickreel.CursorMode;
import io.github.tep3idev.tickreel.DisplayMode;
import io.github.tep3idev.tickreel.DragSeek;
import io.github.tep3idev.tickreel.PlaybackBarMath;
import io.github.tep3idev.tickreel.PlaybackClock;
import io.github.tep3idev.tickreel.StatusPayload;
import io.github.tep3idev.tickreel.StepAction;
import io.github.tep3idev.tickreel.StepConfig;
import io.github.tep3idev.tickreel.TickEventsPayload;

/**
 * Alt（コントロール設定の「カーソルを出す」キー）で開く、再生バーのマウス操作用の画面。
 * 開くとマウスの掴みが外れてカーソルが出る（視点は動かない）。閉じると vanilla が掴み直す。
 * 開閉は設定（{@link CursorMode}）による。押している間: 押している間だけ開く。切り替え: 押すと開き、もう一度押して離すと閉じる
 * （Esc・ウィンドウのフォーカスが外れたときも閉じる。押している間に数字で表示モードを切り替えたら、開閉は押す前のまま）。
 * 停止中でバーが出ているとき（{@link StepHud#barVisible}）だけ開き、バーそのものは HUD（{@link StepHud}）が描く。
 * この画面は入力の受け取り、押せるボタンの強調、tooltip だけを描く。
 *
 * <p>Screen 方式にした理由: マウスの掴みだけを外す方式（MouseHandler#releaseMouse）だと、画面が無いままクリックが
 * 来て vanilla が掴み直す・攻撃として扱うので、MouseHandler への Mixin が要る。Screen なら入力（クリック・ドラッグ・離す）が
 * 標準の経路で届き、チャットやインベントリなど別の画面が開いたときは vanilla が差し替える。代わりに失うもの
 * （Screen を開くと全キーが離される・キーの処理が止まる）は、開くときの {@link KeyMapping#setAll()} と、
 * 移動のキー・このモッドのキーをこの画面から転送することで補う。ゲームは止めない（isPauseScreen = false）。
 */
final class PlaybackBarScreen extends Screen {
	/** tooltip を折り返す幅の上限。 */
	private static final int TOOLTIP_WIDTH = 240;
	/** Esc で閉じたあと、押したままの Alt で開き直さないため。Alt を離すと解く。 */
	private static boolean suppressed;
	private static PlaybackBarScreen current;
	/** 直前の tick でキーが押されていたか。切り替えで、押しっぱなしのキーリピートを新しい押下にしないため。 */
	private static boolean heldBefore;

	/** いまの設定が「切り替え」か（開いたときの値。設定画面はこの画面と差し替わるので、開いている間は変わらない）。 */
	private final boolean toggle;
	/** 切り替え: キーを押していて、離すのを待っている。 */
	private boolean pressing;
	/** 切り替え: その押下でこの画面が開いた。 */
	private boolean pressOpened;
	/** 切り替え: その押下の間に数字で表示モードを切り替えた。 */
	private boolean digitUsed;
	/** 切り替え: ウィンドウにフォーカスがあったことがある（外れたら閉じる）。 */
	private boolean wasActive;

	private final DragSeek drag = new DragSeek();
	private long lockOldest = DragSeek.NONE;
	private long lockViewEnd = DragSeek.NONE;
	private boolean keyReleasedByEvent;

	private PlaybackBarScreen(boolean toggle, boolean held) {
		super(Component.translatable("tickreel.bar.screen"));
		this.toggle = toggle;
		this.pressing = held;
		this.pressOpened = held;
	}

	/** クライアント tick で、Alt を押していれば（切り替えでは、押されたら）画面を開く。 */
	static void register() {
		ClientTickEvents.END_CLIENT_TICK.register(PlaybackBarScreen::onClientTick);
	}

	private static void onClientTick(Minecraft mc) {
		KeyMapping key = StepKeys.cursorKey();
		if (key == null) {
			return;
		}
		// 押した回数は tick の間の素早い押下も拾える。どちらの設定でも毎回捨てる（溜まった分が後で効かないように）
		boolean clicked = false;
		while (key.consumeClick()) {
			clicked = true;
		}
		boolean down = key.isDown();
		boolean held = isHeld(key);
		// 抑えるのは、キーを実際に離すまで。設定画面などが開いている間も KeyMapping は離された状態になるので、down では見ない
		if (!held) {
			suppressed = false;
		}
		boolean pressed = clicked && !heldBefore;
		heldBefore = held;
		boolean toggle = StepConfig.get().cursorMode() == CursorMode.TOGGLE;
		boolean wanted = toggle ? pressed : down && !suppressed;
		// 画面（チャット・インベントリなど）が開いているときは何もしない。停止していない・バーが出ていないときも何もしない
		if (wanted && mc.gui.screen() == null && mc.gui.overlay() == null && StepHud.barVisible(mc)) {
			mc.gui.setScreen(new PlaybackBarScreen(toggle, toggle && held));
		}
	}

	/** キーが実際に押されているか。キーボードは、画面が開いて KeyMapping が離された状態になっても分かるように直接見る。 */
	private static boolean isHeld(KeyMapping key) {
		InputConstants.Key bound = net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper.getBoundKeyOf(key);
		if (bound.getType() == InputConstants.Type.KEYBOARD && !key.isUnbound()) {
			return InputConstants.isKeyDown(bound.getValue());
		}
		return key.isDown();
	}

	/** HUD がバーを描くときの、マウス操作中の状態（画面が開いていなければ idle）。 */
	static PlaybackBar.Interaction interaction() {
		Component keyName = keyName();
		PlaybackBarScreen screen = current;
		if (screen == null) {
			return PlaybackBar.Interaction.idle(keyName);
		}
		boolean dragging = screen.drag.active();
		return new PlaybackBar.Interaction(true, dragging ? screen.drag.knob() : DragSeek.NONE,
				dragging ? screen.drag.ghost() : DragSeek.NONE, dragging ? screen.lockOldest : DragSeek.NONE,
				dragging ? screen.lockViewEnd : DragSeek.NONE, keyName);
	}

	static Component keyName() {
		KeyMapping key = StepKeys.cursorKey();
		return key == null ? Component.empty() : key.getTranslatedKeyMessage();
	}

	// ---- 画面の基本 ----

	@Override
	public boolean isPauseScreen() {
		return false;
	}

	/** ネザーゲートの中でも閉じない（自分で開いた一時的な画面なので）。 */
	@Override
	public boolean isAllowedInPortal() {
		return true;
	}

	@Override
	protected void init() {
		current = this;
		wasActive |= minecraft.isWindowActive();
		// 画面を開くと vanilla は全キーを離した状態にする。押したままの移動のキーを、実際の状態に戻す
		KeyMapping.setAll();
	}

	@Override
	public void removed() {
		if (current == this) {
			current = null;
		}
		if (drag.active()) {
			// ドラッグの途中で閉じた: 記録の範囲内で選んだ位置までは送る。先端の先を指していたときは計算しない
			StatusPayload status = StepClientState.status();
			if (status != null && drag.ghost() == DragSeek.NONE && drag.knob() != DragSeek.NONE) {
				sendSeek(drag.release(drag.knob(), status.tip()));
			}
			drag.cancel();
		}
	}

	/** 背景は何も塗らない（世界とバーをそのまま見せる）。 */
	@Override
	public void extractBackground(GuiGraphicsExtractor graphics) {
	}

	@Override
	public void tick() {
		super.tick();
		if (minecraft == null) {
			return;
		}
		// 停止が解けた・バーが隠れた（F1 など）ときは閉じる
		if (!StepHud.barVisible(minecraft)) {
			onClose();
			return;
		}
		if (toggle) {
			// Alt+Tab などでフォーカスが外れたら閉じる（開いたまま残さない）
			boolean active = minecraft.isWindowActive();
			if (wasActive && !active) {
				onClose();
				return;
			}
			wasActive |= active;
		} else if (!isCursorKeyHeld()) {
			onClose();
			return;
		}
		sendSeek(drag.tick());
	}

	/** 切り替え: 画面が開いている間の、カーソルを出すキーの新しい押下。 */
	private void pressCursor() {
		pressing = true;
		pressOpened = false;
		digitUsed = false;
	}

	/**
	 * 切り替え: カーソルを出すキーを離した。開閉はここで決める。開いた押下なら開いたまま、開いていて押したのなら閉じる。
	 * 押している間に数字を使ったときは、押す前の状態にする（開いた押下なら閉じる、そうでなければ開いたまま）。
	 */
	private void releaseCursor() {
		if (!pressing) {
			return;
		}
		pressing = false;
		if (pressOpened == digitUsed) {
			onClose();
		}
	}

	private boolean isCursorKeyHeld() {
		KeyMapping key = StepKeys.cursorKey();
		if (key == null) {
			return false;
		}
		InputConstants.Key bound = net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper.getBoundKeyOf(key);
		if (bound.getType() == InputConstants.Type.KEYBOARD) {
			// 画面の外で離された（Alt+Tab など）ときにも閉じるため、キーの状態を直接見る
			return InputConstants.isKeyDown(bound.getValue());
		}
		return !keyReleasedByEvent;
	}

	// ---- キー ----

	@Override
	public boolean keyPressed(KeyEvent event) {
		if (event.isEscape()) {
			suppressed = true;
			return super.keyPressed(event);
		}
		KeyMapping cursor = StepKeys.cursorKey();
		if (cursor != null && cursor.matches(event)) {
			if (toggle && !event.repeat()) {
				pressCursor();
			}
			return true;
		}
		// Alt（カーソルを出すキー）を押している間の 1〜8: 表示モードの切り替え
		DisplayMode mode = DisplayMode.byNumber(event.key() - InputConstants.KEY_1 + 1);
		if (mode != null && (!toggle || pressing)) {
			digitUsed = true;
			if (!event.repeat()) {
				StepConfig.get().toggleMode(mode);
			}
			return true;
		}
		InputConstants.Key key = InputConstants.getKey(event);
		if (StepKeys.forwardPress(key, event.repeat())) {
			return true;
		}
		if (isMovementKey(event)) {
			KeyMapping.set(key, true);
			return true;
		}
		return super.keyPressed(event);
	}

	@Override
	public boolean keyReleased(KeyEvent event) {
		KeyMapping cursor = StepKeys.cursorKey();
		if (cursor != null && cursor.matches(event)) {
			if (toggle) {
				KeyMapping.set(InputConstants.getKey(event), false);
				releaseCursor();
			} else {
				onClose();
			}
			return true;
		}
		InputConstants.Key key = InputConstants.getKey(event);
		if (StepKeys.forwardRelease(key)) {
			return true;
		}
		if (isMovementKey(event)) {
			KeyMapping.set(key, false);
			return true;
		}
		return super.keyReleased(event);
	}

	private boolean isMovementKey(KeyEvent event) {
		Options o = minecraft.options;
		return o.keyUp.matches(event) || o.keyDown.matches(event) || o.keyLeft.matches(event) || o.keyRight.matches(event)
				|| o.keyJump.matches(event) || o.keyShift.matches(event) || o.keySprint.matches(event);
	}

	// ---- マウス ----

	private PlaybackBar.Layout layout() {
		return PlaybackBar.layout(font, StepConfig.get().barCorner(), StepConfig.get().compactBar(), width, height);
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		// 切り替えで、カーソルを出すキーがマウスのボタンのとき。左ボタンはバーの操作に使う（割り当てていたら Esc で閉じる）
		KeyMapping cursor = StepKeys.cursorKey();
		if (toggle && !event.isLeftMouse() && cursor != null && cursor.matchesMouse(event)) {
			pressCursor();
			return true;
		}
		if (!event.isLeftMouse()) {
			return super.mouseClicked(event, doubleClick);
		}
		StatusPayload status = StepClientState.status();
		if (status == null) {
			return true;
		}
		PlaybackBar.Layout layout = layout();
		PlaybackBar.Button button = layout.buttonAt(event.x(), event.y());
		if (button != null) {
			press(button, status);
			return true;
		}
		DisplayMode chip = layout.chipAt(event.x(), event.y());
		if (chip != null) {
			StepConfig.get().toggleMode(chip);
			return true;
		}
		TickEventsPayload events = StepHud.currentEvents(minecraft);
		if (events != null) {
			TickLog.Layout log = StepHud.logLayout(font, width, height, events);
			if (TickLog.onHeader(log, event.x(), event.y())) {
				StepConfig.get().setLogFolded(!StepConfig.get().logFolded());
				return true;
			}
			if (TickLog.onPanel(log, event.x(), event.y())) {
				return true;
			}
		}
		PlaybackBar.Rect hit = layout.trackHit();
		if (hit != null && hit.contains(event.x(), event.y())) {
			lockOldest = status.oldest();
			lockViewEnd = PlaybackBarMath.viewEnd(status.oldest(), status.tip());
			sendSeek(drag.press(targetAt(event.x(), layout), status.tip()));
			return true;
		}
		return super.mouseClicked(event, doubleClick);
	}

	@Override
	public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
		StatusPayload status = StepClientState.status();
		if (event.isLeftMouse() && drag.active() && status != null) {
			sendSeek(drag.move(targetAt(event.x(), layout()), status.tip()));
			return true;
		}
		return super.mouseDragged(event, dx, dy);
	}

	@Override
	public boolean mouseReleased(MouseButtonEvent event) {
		StatusPayload status = StepClientState.status();
		if (event.isLeftMouse() && drag.active() && status != null) {
			sendSeek(drag.release(targetAt(event.x(), layout()), status.tip()));
			return true;
		}
		KeyMapping cursor = StepKeys.cursorKey();
		if (cursor != null && cursor.matchesMouse(event)) {
			if (toggle) {
				KeyMapping.set(net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper.getBoundKeyOf(cursor), false);
				releaseCursor();
				return true;
			}
			keyReleasedByEvent = true;
		}
		return super.mouseReleased(event);
	}

	/** 1 tick 内ログの上でホイール: 行を動かす（長いときだけ）。 */
	@Override
	public boolean mouseScrolled(double x, double y, double scrollX, double scrollY) {
		TickEventsPayload events = StepHud.currentEvents(minecraft);
		if (events != null && scrollY != 0) {
			TickLog.Layout log = StepHud.logLayout(font, width, height, events);
			if (TickLog.onPanel(log, x, y)) {
				TickLog.scrollBy(log, events, scrollY < 0 ? 3 : -3);
				return true;
			}
		}
		return super.mouseScrolled(x, y, scrollX, scrollY);
	}

	/** マウスの x（GUI 座標）に当たるトラック上の tick（ドラッグ中は固定した表示範囲で計算する）。 */
	private long targetAt(double x, PlaybackBar.Layout layout) {
		PlaybackBar.Rect track = layout.track();
		StatusPayload status = StepClientState.status();
		long oldest = drag.active() && lockOldest != DragSeek.NONE ? lockOldest : status.oldest();
		long viewEnd = drag.active() && lockViewEnd != DragSeek.NONE ? lockViewEnd
				: PlaybackBarMath.viewEnd(status.oldest(), status.tip());
		return PlaybackBarMath.tickAt(x - track.x(), track.w(), oldest, viewEnd);
	}

	private void sendSeek(long target) {
		if (target != DragSeek.NONE) {
			StepKeys.seekTo(minecraft, target);
		}
	}

	/** ボタンを押した。押せない（一番古い位置の ⏮ ◀| など）ときは何もしない。 */
	private void press(PlaybackBar.Button button, StatusPayload status) {
		PlaybackBar.State state = PlaybackBar.State.of(status);
		if (!PlaybackBar.enabled(button, state)) {
			return;
		}
		boolean shift = minecraft.hasShiftDown();
		switch (button) {
			case FIRST -> StepKeys.seek(minecraft, true);
			case LAST -> StepKeys.seek(minecraft, false);
			case REVERSE -> StepKeys.toggleClock(minecraft, StepAction.REVERSE, PlaybackClock.Mode.REVERSE);
			case PLAY -> StepKeys.toggleClock(minecraft, StepAction.PLAY, PlaybackClock.Mode.FORWARD);
			case PAUSE -> StepKeys.send(minecraft, StepAction.PAUSE, 1);
			case BACK -> StepKeys.send(minecraft, StepAction.STEP_BACK, PlaybackBarMath.stepCount(shift));
			case FORWARD -> StepKeys.send(minecraft, StepAction.STEP_FORWARD, PlaybackBarMath.stepCount(shift));
			case SPEED_DOWN -> StepKeys.shiftSpeed(minecraft, -1);
			case SPEED_UP -> StepKeys.shiftSpeed(minecraft, 1);
			case BRANCH -> StepKeys.send(minecraft, StepAction.BRANCH, 1);
			case RESUME -> StepKeys.send(minecraft, StepAction.TOGGLE_FREEZE, 1);
			case COMPACT -> StepConfig.get().setCompactBar(!StepConfig.get().compactBar());
			case SETTINGS -> openSettings();
			case HELP -> openHelp();
		}
	}

	/**
	 * 設定画面を開く（⚙ と、設定を開くキー）。この画面（カーソル画面）は設定画面に差し替わって閉じる。Alt を押したままでも
	 * 設定画面を閉じたあとに開き直さない（Alt を離すまで抑える）。閉じたらゲームに戻る。
	 */
	void openSettings() {
		suppressed = true;
		minecraft.gui.setScreen(new SettingsScreen(null));
	}

	/** チートシートを開く（? と、チートシートを開くキー）。開き直しの扱いは {@link #openSettings} と同じ。閉じたらゲームに戻る。 */
	void openHelp() {
		suppressed = true;
		minecraft.gui.setScreen(new CheatSheetScreen(null));
	}

	// ---- 描画（バーは HUD が描く。ここは押せるボタンの強調と tooltip だけ） ----

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics) {
		StatusPayload status = StepClientState.status();
		if (status == null) {
			return;
		}
		PlaybackBar.Layout layout = layout();
		PlaybackBar.State state = PlaybackBar.State.of(status);
		int mx = graphics.mouseX();
		int my = graphics.mouseY();
		PlaybackBar.Button button = layout.buttonAt(mx, my);
		if (button != null) {
			if (PlaybackBar.enabled(button, state)) {
				PlaybackBar.drawHover(graphics, layout.buttons().get(button));
			}
			if (!drag.active()) {
				showTooltip(graphics, List.of(tooltip(button, layout.compact())), mx, my);
			}
			return;
		}
		DisplayMode chip = layout.chipAt(mx, my);
		if (chip != null) {
			if (chip.implemented()) {
				PlaybackBar.drawHover(graphics, layout.chips().get(chip));
			}
			if (!drag.active()) {
				showTooltip(graphics, List.of(chipTooltip(chip)), mx, my);
			}
			return;
		}
		PlaybackBar.Rect hit = layout.trackHit();
		if (hit != null && hit.contains(mx, my) && !drag.active()) {
			showTooltip(graphics, trackTooltip(status), mx, my);
			return;
		}
		TickEventsPayload events = StepHud.currentEvents(minecraft);
		if (events != null && !drag.active()) {
			TickLog.Layout log = StepHud.logLayout(font, width, height, events);
			if (TickLog.onHeader(log, mx, my)) {
				showTooltip(graphics, List.of(Component.translatable(
						log.folded() ? "tickreel.log.tip.expand" : "tickreel.log.tip.fold")), mx, my);
			}
		}
	}

	/** tooltip を出す。長い文は画面に収まる幅で折り返す。 */
	private void showTooltip(GuiGraphicsExtractor graphics, List<Component> lines, int mx, int my) {
		int max = Math.min(TOOLTIP_WIDTH, width - 24);
		List<FormattedCharSequence> wrapped = new ArrayList<>();
		for (Component line : lines) {
			wrapped.addAll(font.split(line, max));
		}
		graphics.setTooltipForNextFrame(wrapped, mx, my);
	}

	/** 時間の帯の説明。記録の数と最新の tick（バーには出さない）もここに出す。 */
	static List<Component> trackTooltip(StatusPayload status) {
		List<Component> lines = new ArrayList<>();
		lines.add(Component.translatable("tickreel.bar.tip.track"));
		lines.add(Component.translatable("tickreel.bar.tip.track_beyond"));
		lines.add(Component.translatable("tickreel.hud.recorded", status.recorded(), status.capacity()));
		lines.add(Component.translatable("tickreel.bar.tip", status.tip()));
		if (status.limited()) {
			lines.add(Component.translatable("tickreel.hud.limited").withStyle(ChatFormatting.RED));
		}
		return lines;
	}

	/** 表示モードのボタンの説明。キーの名前はコントロール設定で割り当てたもの。 */
	static Component chipTooltip(DisplayMode mode) {
		return Component.translatable("tickreel.mode.tip", PlaybackBar.chipLabel(mode), keyName(), mode.number(), modeDescription(mode));
	}

	/** 表示モードの説明（名前とキーは含まない。設定画面でも使う）。 */
	static Component modeDescription(DisplayMode mode) {
		return Component.translatable("tickreel.mode." + mode.id() + ".desc");
	}

	/** ボタンの説明（UI 案の title）。キーの名前はコントロール設定で割り当てたもの。 */
	static Component tooltip(PlaybackBar.Button button, boolean compact) {
		return switch (button) {
			case FIRST -> Component.translatable("tickreel.bar.tip.first", StepKeys.seekFirstKeyName());
			case LAST -> Component.translatable("tickreel.bar.tip.last", StepKeys.seekLastKeyName());
			case REVERSE -> Component.translatable("tickreel.bar.tip.reverse", StepKeys.reverseKeyName());
			case PLAY -> Component.translatable("tickreel.bar.tip.play", StepKeys.playKeyName());
			case PAUSE -> Component.translatable("tickreel.bar.tip.pause");
			case BACK -> Component.translatable("tickreel.bar.tip.back", StepKeys.stepBackKeyName());
			case FORWARD -> Component.translatable("tickreel.bar.tip.forward", StepKeys.stepForwardKeyName());
			case SPEED_DOWN, SPEED_UP -> Component.translatable("tickreel.bar.tip.speed", StepKeys.speedKeyNames());
			case BRANCH -> Component.translatable("tickreel.bar.tip.branch", StepKeys.branchKeyName());
			case RESUME -> Component.translatable("tickreel.bar.tip.resume", StepKeys.toggleKeyName());
			case COMPACT -> Component.translatable(compact ? "tickreel.bar.tip.expand" : "tickreel.bar.tip.compact");
			case SETTINGS -> Component.translatable("tickreel.bar.tip.settings");
			case HELP -> Component.translatable("tickreel.bar.tip.help", StepKeys.openHelpKeyName());
		};
	}
}
