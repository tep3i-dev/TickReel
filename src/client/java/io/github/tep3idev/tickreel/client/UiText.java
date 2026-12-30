package io.github.tep3idev.tickreel.client;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.util.FormattedCharSequence;

import io.github.tep3idev.tickreel.TextWrap;
import io.github.tep3idev.tickreel.TickReel;

/**
 * 設定画面の文字。同梱の PixelMplus 10 で描く（英数字は Minecraft のドット文字のまま）。
 * GUI スケールが 2 以上のときは、標準の大きさより一回り小さく（フォントの 1 ドット = 画面の
 * (GUI スケール - 1) 画素。GUI スケール 3 なら 2 画素 = 2/3 倍）描く。ドットは整数画素のままなのでにじまない。
 * 幅・行の送り・折り返しは、小さくしたあとの大きさ（GUI 座標）で数える。
 */
final class UiText {
	private static final FontDescription FONT = new FontDescription.Resource(TickReel.id("pmplus10"));
	/** PixelMplus 10 の行の送り（インクの高さ 10 + 1）。 */
	private static final int FONT_LINE = 11;
	/** 漢字が描く y より上に出る分。描く側が下げる。 */
	private static final int TOP_OFFSET = 2;

	private UiText() {
	}

	private static int guiScale() {
		return Math.max(1, Minecraft.getInstance().getWindow().getGuiScale());
	}

	/**
	 * GUI 座標に掛ける倍率（フォントの 1 ドットの画素数 / GUI スケール）。倍率を引数に取らないメソッドはこの大きさで描く。
	 * 引数に取るものは、チートシートが画面の広さに合わせて大きさを選ぶのに使う（1 = Minecraft の標準の大きさ）。
	 */
	static float factor() {
		int g = guiScale();
		return (g >= 2 ? g - 1 : 1) / (float) g;
	}

	/** 行の送り（GUI の px）。小さくした行の高さに 1 px の余白を足す。 */
	static int lineHeight() {
		return lineHeight(factor());
	}

	static int lineHeight(float f) {
		return (int) Math.ceil(FONT_LINE * f) + 1;
	}

	/** 文字のインクの高さ（GUI の px）。 */
	static int inkHeight() {
		return inkHeight(factor());
	}

	static int inkHeight(float f) {
		return Math.round((FONT_LINE - 1) * f);
	}

	/** 高さ h の枠の中でインクを縦中央に置くときの、描く y（枠の上端からの距離）。 */
	static int centerTop(int h) {
		return centerTop(h, factor());
	}

	static int centerTop(int h, float f) {
		return (h - inkHeight(f)) / 2;
	}

	/** フォントを付ける。U+200B（折り返し用の幅ゼロの空白。字形が無く豆腐になる）はここで取り除く。 */
	private static Component style(Component text) {
		if (text.getString().indexOf(TextWrap.ZWSP) >= 0) {
			text = Component.literal(TextWrap.strip(text.getString())).withStyle(text.getStyle());
		}
		return text.copy().withStyle(s -> s.withFont(FONT));
	}

	static int width(Font font, Component text) {
		return width(font, text, factor());
	}

	static int width(Font font, Component text, float f) {
		return (int) Math.ceil(font.width(style(text)) * f);
	}

	/** (x, y) を行の上端として描く。 */
	static void draw(GuiGraphicsExtractor g, Font font, Component text, int x, int y, int color, boolean shadow) {
		draw(g, font, text, x, y, color, shadow, factor());
	}

	static void draw(GuiGraphicsExtractor g, Font font, Component text, int x, int y, int color, boolean shadow, float f) {
		g.pose().pushMatrix();
		g.pose().translate(x, y);
		g.pose().scale(f, f);
		g.text(font, style(text), 0, TOP_OFFSET, color, shadow);
		g.pose().popMatrix();
	}

	/** 幅 maxWidth（GUI の px）で折り返す。折るのは空白と U+200B（訳文の文節の切れ目）の位置（{@link TextWrap}）。 */
	static List<FormattedCharSequence> wrap(Font font, Component text, int maxWidth) {
		return wrap(font, text, maxWidth, factor());
	}

	static List<FormattedCharSequence> wrap(Font font, Component text, int maxWidth, float f) {
		List<FormattedCharSequence> lines = new ArrayList<>();
		for (String line : TextWrap.wrap(text.getString(), s -> font.width(style(Component.literal(s))),
				(int) (maxWidth / f))) {
			lines.add(style(Component.literal(line)).getVisualOrderText());
		}
		return lines;
	}

	/** 折り返した行を上から描く。 */
	static void drawLines(GuiGraphicsExtractor g, Font font, List<FormattedCharSequence> lines, int x, int y, int color) {
		drawLines(g, font, lines, x, y, color, factor());
	}

	static void drawLines(GuiGraphicsExtractor g, Font font, List<FormattedCharSequence> lines, int x, int y, int color,
			float f) {
		int lineY = y;
		for (FormattedCharSequence line : lines) {
			g.pose().pushMatrix();
			g.pose().translate(x, lineY);
			g.pose().scale(f, f);
			g.text(font, line, 0, TOP_OFFSET, color, false);
			g.pose().popMatrix();
			lineY += lineHeight(f);
		}
	}

	/** 折り返した行のうち一番長いものの幅（GUI の px）。 */
	static int widest(Font font, List<FormattedCharSequence> lines, float f) {
		int max = 0;
		for (FormattedCharSequence line : lines) {
			max = Math.max(max, (int) Math.ceil(font.width(line) * f));
		}
		return max;
	}
}
