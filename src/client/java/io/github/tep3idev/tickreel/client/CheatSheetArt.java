package io.github.tep3idev.tickreel.client;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;

import io.github.tep3idev.tickreel.DisplayMode;

/**
 * チートシートの絵（「表示の意味」のページの、世界での見え方を簡単にしたブロック）。文字と同じく fill で描く。
 * 座標は 96x84 の下絵の上で決め、描く高さに合わせて縮める。
 */
final class CheatSheetArt {
	/** 下絵の大きさ。 */
	static final int BASE_W = 96;
	static final int BASE_H = 84;

	private static final int BODY = 0xFF59606B;
	private static final int TOP_FACE = 0xFF7B838F;
	private static final int RIGHT_FACE = 0xFF454B55;
	private static final int[] HEXAGON = {48, 8, 82, 25, 82, 61, 48, 78, 14, 61, 14, 25};
	private static final int[] TOP = {48, 8, 82, 25, 48, 42, 14, 25};
	private static final int[] RIGHT = {48, 42, 82, 25, 82, 61, 48, 78};
	// 矢印の見本は、世界の {@link ArrowShape} と同じ 3 つの形。
	/** 方向: 山形 3 つ（後ろから順。後ろほど小さく薄い）。 */
	private static final int[][] CHEVRONS = {
			{25, 21, 32, 21, 40, 29, 32, 37, 25, 37, 33, 29},
			{42, 18, 50, 18, 61, 29, 50, 40, 42, 40, 53, 29},
			{60, 14, 70, 14, 85, 29, 70, 44, 60, 44, 75, 29}};
	private static final int[] CHEVRON_ALPHA = {0x8C, 0xC7, 0xFF};
	/** 更新: 出所の丸・点線 3 本・矢じり。 */
	private static final int[][] DOTTED = {
			{14, 29, 17, 22, 23, 20, 29, 22, 32, 29, 29, 36, 23, 38, 17, 36},
			{37, 26, 43, 26, 43, 32, 37, 32},
			{48, 26, 54, 26, 54, 32, 48, 32},
			{59, 26, 65, 26, 65, 32, 59, 32},
			{68, 18, 86, 29, 68, 40}};
	/** 向き: ずんぐりしたブロック矢印。 */
	private static final int[] BLOCK = {18, 19, 50, 19, 50, 8, 84, 29, 50, 50, 50, 39, 18, 39};
	private static final int[][] EDGES = {{48, 8, 82, 25}, {82, 25, 82, 61}, {82, 61, 48, 78}, {48, 78, 14, 61},
			{14, 61, 14, 25}, {14, 25, 48, 8}, {14, 25, 48, 42}, {48, 42, 82, 25}, {48, 42, 48, 78}};

	private CheatSheetArt() {
	}

	/** 高さ h で描くときの幅。 */
	static int width(int h) {
		return Math.round(BASE_W * h / (float) BASE_H);
	}

	/** (x, y) から高さ h のブロックを描く。alpha は 0〜255（暗くするとき）。 */
	static void draw(GuiGraphicsExtractor g, Font font, DisplayMode mode, int x, int y, int h, int alpha) {
		float k = h / (float) BASE_H;
		int color = 0xFF000000 | mode.rgb();
		fill(g, x, y, k, HEXAGON, fade(BODY, alpha));
		fill(g, x, y, k, TOP, fade(TOP_FACE, alpha));
		fill(g, x, y, k, RIGHT, fade(RIGHT_FACE, alpha));
		boolean big = h >= 60;
		switch (mode) {
			case POWER -> {
				fill(g, x, y, k, TOP, fade(0xFFD23C30, alpha));
				word(g, font, Component.literal("15"), x, y, k, 26, big ? 2f : 1f, 0xFFFFFFFF, alpha);
			}
			case DIRECTION -> {
				for (int i = 0; i < CHEVRONS.length; i++) {
					fill(g, x, y, k, CHEVRONS[i], fade(fade(color, CHEVRON_ALPHA[i]), alpha));
				}
			}
			case FLOW -> {
				for (int[] part : DOTTED) {
					fill(g, x, y, k, part, fade(color, alpha));
				}
			}
			case ORDER -> {
				edges(g, x, y, k, fade(color, alpha));
				word(g, font, Component.literal("\u2460"), x, y, k, 26, big ? 2f : 1f, color, alpha);
			}
			// 小さい絵では「あと」がはみ出すので、数字だけ
			case SCHEDULE -> word(g, font, h < 20 ? Component.literal("3")
					: Component.translatable("tickreel.overlay.schedule", 3), x, y, k, 27, big ? 2f : 1f, color, alpha);
			case RANDOM -> edges(g, x, y, k, fade(color, alpha));
			case BUD -> {
				edges(g, x, y, k, fade(color, alpha));
				word(g, font, Component.literal("!"), x, y, k, 26, big ? 2f : 1f, color, alpha);
			}
			case FACING -> {
				fill(g, x, y, k, BLOCK, fade(color, alpha));
				word(g, font, Component.literal("2t"), x, y, k, 60, big ? 1.5f : 1f, 0xFFFFFFFF, alpha);
			}
		}
	}

	private static int fade(int argb, int alpha) {
		return (argb & 0xFFFFFF) | (((argb >>> 24) * alpha / 255) << 24);
	}

	/** 下絵の (48, cy) を中心にした、黒い縁つきの文字。 */
	private static void word(GuiGraphicsExtractor g, Font font, Component text, int x, int y, float k, int cy, float scale,
			int color, int alpha) {
		g.pose().pushMatrix();
		g.pose().translate(x + Math.round(48 * k), y + Math.round(cy * k));
		g.pose().scale(scale, scale);
		int left = -font.width(text) / 2;
		int shadow = fade(0xFF111111, alpha);
		g.text(font, text, left - 1, -4, shadow, false);
		g.text(font, text, left + 1, -4, shadow, false);
		g.text(font, text, left, -5, shadow, false);
		g.text(font, text, left, -3, shadow, false);
		g.text(font, text, left, -4, fade(color, alpha), false);
		g.pose().popMatrix();
	}

	/** 多角形の塗り（行ごとに、辺との交点の間を塗る）。 */
	private static void fill(GuiGraphicsExtractor g, int x, int y, float k, int[] points, int color) {
		int n = points.length / 2;
		double[] crossings = new double[n];
		for (int row = 0; row < Math.round(BASE_H * k); row++) {
			double at = row + 0.5;
			int count = 0;
			for (int i = 0; i < n; i++) {
				double x0 = points[2 * i] * k;
				double y0 = points[2 * i + 1] * k;
				double x1 = points[2 * ((i + 1) % n)] * k;
				double y1 = points[2 * ((i + 1) % n) + 1] * k;
				if (y0 <= at && at < y1 || y1 <= at && at < y0) {
					crossings[count++] = x0 + (at - y0) * (x1 - x0) / (y1 - y0);
				}
			}
			java.util.Arrays.sort(crossings, 0, count);
			for (int i = 0; i + 1 < count; i += 2) {
				int from = (int) Math.round(crossings[i]);
				int to = (int) Math.round(crossings[i + 1]);
				if (to > from) {
					g.fill(x + from, y + row, x + to, y + row + 1, color);
				}
			}
		}
	}

	private static void edges(GuiGraphicsExtractor g, int x, int y, float k, int color) {
		int size = k >= 0.6f ? 2 : 1;
		for (int[] e : EDGES) {
			line(g, x + Math.round(e[0] * k), y + Math.round(e[1] * k), x + Math.round(e[2] * k), y + Math.round(e[3] * k),
					size, color);
		}
	}

	/** 太さ size の直線。 */
	static void line(GuiGraphicsExtractor g, int x0, int y0, int x1, int y1, int size, int color) {
		int steps = Math.max(Math.abs(x1 - x0), Math.abs(y1 - y0));
		for (int i = 0; i <= steps; i++) {
			int px = steps == 0 ? x0 : x0 + Math.round((x1 - x0) * i / (float) steps);
			int py = steps == 0 ? y0 : y0 + Math.round((y1 - y0) * i / (float) steps);
			g.fill(px, py, px + size, py + size, color);
		}
	}
}
