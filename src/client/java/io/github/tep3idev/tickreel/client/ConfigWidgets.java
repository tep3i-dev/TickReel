package io.github.tep3idev.tickreel.client;

import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.input.InputWithModifiers;
import net.minecraft.network.chat.Component;

import io.github.tep3idev.tickreel.SettingsMath;

/**
 * 設定画面で使う部品（Tidbit HUD の設定画面と同じ見た目）。バニラの AbstractButton / EditBox を土台にして、
 * フォーカス（Tab）・クリックなどはバニラの動きのまま、ボタンは見た目だけ描き直している。
 */
final class ConfigWidgets {
	/** 部品の高さ（タブ・選択ボタン・入力欄・スイッチ・下のボタンで共通）。 */
	static final int HEIGHT = 16;
	/** 部品どうしのすき間。余白はすべて 4 の倍数。 */
	static final int GAP = 4;

	static final int TEXT = 0xFFE8E8E8;
	static final int MUTED = 0xFFA0A8B4;
	static final int ACCENT = 0xFF64B5F6;
	static final int ON = 0xFF4E9F6A;
	static final int WARN = 0xFFE89B5A;
	/** 重なっているキー・範囲の外の値（縁と文字）。 */
	static final int ERROR = 0xFFFF6B6B;
	static final int BG = 0xFF1E222B;
	static final int BG_HOVER = 0xFF2B313D;
	static final int BG_SELECTED = 0xFF21405F;
	static final int BORDER = 0xFF3A3F4A;
	static final int DISABLED = 0xFF5C616B;
	/** 選ばれていない部品の文字色。 */
	static final int TEXT_IDLE = 0xFFC4CAD2;

	private ConfigWidgets() {
	}

	/**
	 * 幅 maxW の枠に文字を描く（top は文字の上端の y）。広すぎるときは縮めず、枠で切る
	 * （ドットを小数倍にすると欠けるため）。
	 */
	static void label(GuiGraphicsExtractor g, Font font, Component text, int x, int top, int maxW, int color,
			boolean center) {
		int w = UiText.width(font, text);
		int left = center && w < maxW ? x + (maxW - w) / 2 : x;
		if (w > maxW) {
			g.enableScissor(x, top - 1, x + maxW, top + UiText.lineHeight() + 1);
			UiText.draw(g, font, text, left, top, color, false);
			g.disableScissor();
		} else {
			UiText.draw(g, font, text, left, top, color, false);
		}
	}

	/** 押すと action を実行するボタンの土台。 */
	abstract static class Base extends AbstractButton {
		private final Runnable action;

		Base(int width, int height, Component message, Runnable action) {
			super(0, 0, width, height, message);
			this.action = action;
		}

		@Override
		public void onPress(InputWithModifiers input) {
			action.run();
		}

		@Override
		protected void updateWidgetNarration(NarrationElementOutput output) {
			defaultButtonNarrationText(output);
		}

		protected Font font() {
			return Minecraft.getInstance().font;
		}

		/** 文字がボタンに収まるか（gametest の確認用）。文字を描かない部品は常に true。 */
		boolean fits() {
			return true;
		}

		/** 背景と縁。ホバー・キーボードのフォーカスのときは縁を明るくする。 */
		protected void frame(GuiGraphicsExtractor g, int background, int border) {
			g.fill(getX(), getY(), getX() + getWidth(), getY() + getHeight(), background);
			g.outline(getX(), getY(), getWidth(), getHeight(), isActive() && isHighlighted() ? TEXT : border);
		}
	}

	/** オン/オフのスイッチ。 */
	static final class Switch extends Base {
		static final int WIDTH = 28;
		private final BooleanSupplier state;

		Switch(Component label, BooleanSupplier state, Runnable toggle) {
			super(WIDTH, ConfigWidgets.HEIGHT, label, toggle);
			this.state = state;
		}

		@Override
		protected void extractContents(GuiGraphicsExtractor g) {
			boolean on = state.getAsBoolean();
			int x = getX();
			int y = getY();
			frame(g, on ? ON : 0xFF3A404C, BORDER);
			int knob = getHeight() - 6;
			int kx = on ? x + getWidth() - 3 - knob : x + 3;
			g.fill(kx, y + 3, kx + knob, y + 3 + knob, TEXT);
		}
	}

	/** 選択肢の 1 つ。選ばれているものは強調する。下の帯のボタンにも使う。 */
	static final class Choice extends Base {
		private final BooleanSupplier selected;
		/** 押せないときに薄く描くか。 */
		private boolean dimWhenInactive;

		Choice(int width, Component label, BooleanSupplier selected, Runnable action) {
			super(width, ConfigWidgets.HEIGHT, label, action);
			this.selected = selected;
		}

		Choice dimWhenInactive() {
			dimWhenInactive = true;
			return this;
		}

		boolean selected() {
			return selected.getAsBoolean();
		}

		@Override
		boolean fits() {
			return UiText.width(font(), getMessage()) <= getWidth() - 8;
		}

		@Override
		protected void extractContents(GuiGraphicsExtractor g) {
			boolean sel = selected.getAsBoolean();
			boolean dim = dimWhenInactive && !isActive();
			if (dim) {
				frame(g, 0xFF181B21, 0xFF2A2E36);
			} else {
				frame(g, sel ? BG_SELECTED : (isHighlighted() ? BG_HOVER : BG), sel ? ACCENT : BORDER);
			}
			label(g, font(), getMessage(), getX() + 4, getY() + UiText.centerTop(getHeight()), getWidth() - 8,
					dim ? DISABLED : sel ? TEXT : TEXT_IDLE, true);
		}
	}

	/**
	 * キー割り当てのボタン。押すと入力待ちになる（割り当ては画面側）。ほかの操作と重なっているときは赤くする。
	 * 読み上げの名前（message）には操作の名前も入れ、ボタンに描くのはキーの名前だけ。
	 */
	static final class KeyButton extends Base {
		private final Component keyName;
		private final Component prompt;
		private final BooleanSupplier listening;
		private final boolean conflict;

		KeyButton(int width, Component narration, Component keyName, Component prompt, boolean conflict,
				BooleanSupplier listening, Runnable action) {
			super(width, ConfigWidgets.HEIGHT, narration, action);
			this.keyName = keyName;
			this.prompt = prompt;
			this.conflict = conflict;
			this.listening = listening;
		}

		/** ボタンに描いている文字（入力待ちの間は案内）。 */
		Component shownText() {
			return listening.getAsBoolean() ? prompt : keyName;
		}

		/** 重なりの赤で描いているか。 */
		boolean red() {
			return conflict && !listening.getAsBoolean();
		}

		/** 入力待ちの間は、キーを画面に渡してもらう（ゲームの共通のキーに先に取られないように）。 */
		@Override
		public boolean capturesInput() {
			return listening.getAsBoolean();
		}

		@Override
		boolean fits() {
			return UiText.width(font(), shownText()) <= getWidth() - 8;
		}

		@Override
		protected void extractContents(GuiGraphicsExtractor g) {
			boolean waiting = listening.getAsBoolean();
			frame(g, waiting ? BG_SELECTED : (isHighlighted() ? BG_HOVER : BG), waiting ? ACCENT : BORDER);
			if (red()) {
				// frame は、ホバー中の縁を白にするので描き直す
				g.outline(getX(), getY(), getWidth(), getHeight(), ERROR);
			}
			label(g, font(), shownText(), getX() + 4, getY() + UiText.centerTop(getHeight()), getWidth() - 8,
					waiting ? TEXT : conflict ? ERROR : TEXT_IDLE, true);
		}
	}

	/** タブ。縦に並べるときは左寄せ、横に並べるときは中央に文字を置く。 */
	static final class TabButton extends Base {
		private final BooleanSupplier selected;
		private final boolean centered;

		TabButton(int width, Component label, boolean centered, BooleanSupplier selected, Runnable action) {
			super(width, ConfigWidgets.HEIGHT, label, action);
			this.selected = selected;
			this.centered = centered;
		}

		@Override
		boolean fits() {
			return UiText.width(font(), getMessage()) <= getWidth() - (centered ? 8 : 10);
		}

		@Override
		protected void extractContents(GuiGraphicsExtractor g) {
			boolean sel = selected.getAsBoolean();
			frame(g, sel ? BG_SELECTED : (isHighlighted() ? BG_HOVER : BG), sel ? ACCENT : BORDER);
			int pad = centered ? 4 : 6;
			label(g, font(), getMessage(), getX() + pad, getY() + UiText.centerTop(getHeight()), getWidth() - pad - 4,
					sel ? TEXT : TEXT_IDLE, centered);
		}
	}

	/** 数字だけの入力欄（バニラの EditBox）。範囲の外の値は赤い文字にする。打つたびに changed へ渡す。 */
	static final class NumberBox extends EditBox {
		NumberBox(Font font, int width, SettingsMath.Field field, String value, Consumer<String> changed) {
			super(font, width, ConfigWidgets.HEIGHT, Component.translatable("tickreel.settings." + field.command()));
			setMaxLength(field.maxLength());
			setValue(value);
			colorFor(field, value);
			setResponder(text -> {
				String digits = SettingsMath.digitsOnly(text, field);
				if (!digits.equals(text)) {
					setValue(digits);
					return;
				}
				colorFor(field, text);
				changed.accept(text);
			});
		}

		/** 空でなく範囲の外（0・大きすぎるなど）か。空のときは現在の値のまま（確定しても変わらない）。 */
		static boolean outOfRange(String text, SettingsMath.Field field) {
			return !text.isEmpty() && !SettingsMath.inRange(text, field);
		}

		private void colorFor(SettingsMath.Field field, String text) {
			setTextColor(outOfRange(text, field) ? ERROR : EditBox.DEFAULT_TEXT_COLOR);
		}
	}
}
