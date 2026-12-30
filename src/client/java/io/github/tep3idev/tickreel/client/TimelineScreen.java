package io.github.tep3idev.tickreel.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import io.github.tep3idev.tickreel.StatusPayload;
import io.github.tep3idev.tickreel.StepAction;
import io.github.tep3idev.tickreel.TimelineMath;

/**
 * タイムライン画面（N キー）。開くと停止を要求し、ゲームは一時停止させない（世界は見える）。
 * スライダーは「記録の一番古い tick 〜 到達した一番先の tick」。離したとき、離した位置の tick へ SEEK（絶対 tick）を 1 回送る
 * （記録の範囲内はなぞる・戻す。サーバー側で決まる）。
 * ±1・±10 ボタン、停止/再開、数値入力で n tick 進める。値はサーバーから届く StatusPayload を毎 tick 読む。
 */
public final class TimelineScreen extends Screen {
	private static final int PAD = 8;
	private static final int ROW = 20;
	private static final int GAP = 4;
	private static final int MAX_WIDTH = 360;
	private static final int PANEL_HEIGHT = PAD * 2 + 12 + GAP + ROW + GAP + ROW + GAP + ROW + 12;
	private static final int COLOR_PANEL = 0xC0101418;
	private static final int COLOR_BORDER = 0xFF3A3F4A;
	private static final int COLOR_TEXT = 0xFFE8E8E8;
	private static final int COLOR_MUTED = 0xFFA0A8B4;
	private static final int COLOR_MARK = 0xFFFFD84D;

	private boolean requestedFreeze;
	private TickSlider slider;
	private Button freezeButton;
	private EditBox stepsBox;
	private int panelX;
	private int panelY;
	private int panelW;

	public TimelineScreen() {
		super(Component.translatable("tickreel.timeline.title"));
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}

	@Override
	protected void init() {
		panelW = Math.min(MAX_WIDTH, width - 16);
		panelX = (width - panelW) / 2;
		panelY = height - PANEL_HEIGHT - 40; // ホットバーに重ならない高さ
		int x = panelX + PAD;
		int w = panelW - PAD * 2;
		int y = panelY + PAD + 12 + GAP;

		slider = new TickSlider(x, y, w, ROW);
		addRenderableWidget(slider);
		y += ROW + GAP;

		// 行 3: -10 -1 [停止/再開] +1 +10
		int bw = (w - GAP * 4) / 5;
		addRenderableWidget(stepButton("-10", -10, x, y, bw));
		addRenderableWidget(stepButton("-1", -1, x + (bw + GAP), y, bw));
		freezeButton = addRenderableWidget(Button.builder(freezeLabel(), b -> toggleFreeze())
				.bounds(x + (bw + GAP) * 2, y, bw, ROW).build());
		addRenderableWidget(stepButton("+1", 1, x + (bw + GAP) * 3, y, bw));
		addRenderableWidget(stepButton("+10", 10, x + (bw + GAP) * 4, y, bw));
		y += ROW + GAP;

		// 行 4: [n] [n tick 進める] [閉じる]
		int boxW = 56;
		int doneW = 64;
		stepsBox = new EditBox(font, x, y, boxW, ROW, Component.translatable("tickreel.timeline.steps_box"));
		stepsBox.setMaxLength(5);
		stepsBox.setValue("100");
		// 数字以外は取り除く（ここでは値の検証だけ。最終的な丸めは TimelineMath.parseSteps）
		stepsBox.setResponder(text -> {
			String digits = text.replaceAll("[^0-9]", "");
			if (!digits.equals(text)) {
				stepsBox.setValue(digits);
			}
		});
		addRenderableWidget(stepsBox);
		addRenderableWidget(Button.builder(Component.translatable("tickreel.timeline.step_n"), b -> stepByInput())
				.bounds(x + boxW + GAP, y, w - boxW - doneW - GAP * 2, ROW).build());
		addRenderableWidget(Button.builder(Component.translatable("gui.done"), b -> onClose())
				.bounds(x + w - doneW, y, doneW, ROW).build());

		if (!requestedFreeze) {
			requestedFreeze = true;
			if (!isFrozen()) {
				StepKeys.send(minecraft, StepAction.TOGGLE_FREEZE, 1);
			}
		}
	}

	private Button stepButton(String label, int delta, int x, int y, int w) {
		return Button.builder(Component.literal(label), b -> moveBy(delta)).bounds(x, y, w, ROW).build();
	}

	private boolean isFrozen() {
		return minecraft != null && minecraft.level != null && minecraft.level.tickRateManager().isFrozen();
	}

	private Component freezeLabel() {
		return Component.translatable(isFrozen() ? "tickreel.timeline.resume" : "tickreel.timeline.freeze");
	}

	private void toggleFreeze() {
		StepKeys.send(minecraft, StepAction.TOGGLE_FREEZE, 1);
	}

	/** いまの tick から delta tick だけ動く（負 = 戻す、正 = 進める）。 */
	public void moveBy(long delta) {
		if (delta < 0) {
			StepKeys.send(minecraft, StepAction.STEP_BACK, (int) Math.min(-delta, Integer.MAX_VALUE));
		} else if (delta > 0) {
			StepKeys.send(minecraft, StepAction.STEP_FORWARD, (int) Math.min(delta, Integer.MAX_VALUE));
		}
	}

	/**
	 * 目標の tick へ動く要求を送る（スライダーを離したときと同じ。SEEK = 目標の絶対 tick。差分の STEP_BACK / STEP_FORWARD は
	 * 編集だけの frame を挟むと目標の手前で止まることがあるが、SEEK は目標の tick で止まる）。
	 * いまの tick と同じなら送らない。いまの tick が分からなければ何もしない。
	 */
	public void requestTick(long target) {
		StatusPayload status = StepClientState.status();
		if (status != null && target != status.tick()) {
			StepKeys.seekTo(minecraft, target);
		}
	}

	/** スライダーの位置と大きさ（画面の座標: x, y, 幅, 高さ）。gametest が実際のマウス操作をするための入口。 */
	public int[] sliderBounds() {
		return new int[] {slider.getX(), slider.getY(), slider.getWidth(), slider.getHeight()};
	}

	private void stepByInput() {
		int n = TimelineMath.parseSteps(stepsBox.getValue());
		if (n > 0) {
			moveBy(n);
		}
	}

	@Override
	public void tick() {
		super.tick();
		slider.sync(StepClientState.status());
		freezeButton.setMessage(freezeLabel());
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		if (!(getFocused() instanceof EditBox) && StepKeys.timelineKey() != null && StepKeys.timelineKey().matches(event)) {
			onClose();
			return true;
		}
		return super.keyPressed(event);
	}

	/** 世界を見せるため、全画面は暗くせず下のパネルだけ塗る。 */
	@Override
	public void extractBackground(GuiGraphicsExtractor graphics) {
		graphics.fill(panelX, panelY, panelX + panelW, panelY + PANEL_HEIGHT, COLOR_PANEL);
		graphics.outline(panelX, panelY, panelW, PANEL_HEIGHT, COLOR_BORDER);
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics) {
		super.extractRenderState(graphics);
		StatusPayload status = StepClientState.status();
		int x = panelX + PAD;
		int top = panelY + PAD;
		int right = panelX + panelW - PAD;
		Component head;
		Component info;
		if (status == null) {
			head = Component.translatable("tickreel.timeline.unavailable");
			info = Component.empty();
		} else {
			head = Component.translatable("tickreel.timeline.now", status.tick());
			info = Component.translatable("tickreel.timeline.range", status.oldest(), status.tip());
		}
		graphics.text(font, head, x, top, COLOR_TEXT, true);
		graphics.text(font, info, right - font.width(info), top, COLOR_MUTED, true);
		// 下の行: 記録の量・停止状態
		int bottom = panelY + PANEL_HEIGHT - PAD - 8;
		Component recorded = status == null ? Component.empty()
				: Component.translatable("tickreel.hud.recorded", status.recorded(), status.capacity());
		graphics.text(font, recorded, x, bottom, COLOR_MUTED, true);
		Component state = Component.translatable(isFrozen() ? "tickreel.hud.frozen" : "tickreel.timeline.running");
		graphics.text(font, state, right - font.width(state), bottom, isFrozen() ? 0xFFFF7755 : COLOR_MUTED, true);
	}

	/** 目標の tick を選ぶスライダー。つまみ = 選んでいる tick、黄色の印 = いまの tick。 */
	private final class TickSlider extends AbstractSliderButton {
		private long oldest;
		private long tip;
		private long current;
		private boolean held;

		TickSlider(int x, int y, int w, int h) {
			super(x, y, w, h, Component.empty(), 1.0);
			sync(StepClientState.status());
		}

		/** 掴んでいないときだけ、サーバーの値に合わせる。 */
		void sync(StatusPayload status) {
			if (status != null) {
				oldest = status.oldest();
				tip = status.tip();
				current = status.tick();
			}
			if (!held) {
				value = TimelineMath.toValue(current, oldest, tip);
			}
			active = status != null;
			updateMessage();
		}

		private long target() {
			return TimelineMath.toTick(value, oldest, tip);
		}

		@Override
		protected void updateMessage() {
			setMessage(Component.translatable("tickreel.timeline.target", target()));
		}

		@Override
		protected void applyValue() {
		}

		@Override
		public void onClick(MouseButtonEvent event, boolean doubleClick) {
			held = active;
			super.onClick(event, doubleClick);
		}

		@Override
		public void onRelease(MouseButtonEvent event) {
			super.onRelease(event);
			if (held) {
				held = false;
				// 離した位置の tick へ（SEEK）。サーバーの値は次の tick で届いてつまみが追いつく
				requestTick(target());
			}
		}

		@Override
		public boolean keyPressed(KeyEvent event) {
			if (canChangeValue && (event.isLeft() || event.isRight())) {
				moveBy(event.isLeft() ? -1 : 1);
				return true;
			}
			return super.keyPressed(event);
		}

		@Override
		public void extractWidgetRenderState(GuiGraphicsExtractor graphics) {
			super.extractWidgetRenderState(graphics);
			// いまの tick の印（つまみを動かしている間も残る）
			double v = TimelineMath.toValue(current, oldest, tip);
			int mx = getX() + 4 + (int) Math.round(v * (getWidth() - 8));
			graphics.fill(mx - 1, getY() - 3, mx + 1, getY() + getHeight() + 3, COLOR_MARK);
		}
	}
}
