package io.github.tep3idev.tickreel;

/**
 * 1 tick 内ログの縦の位置と行数（座標はすべて GUI の座標）。横の位置と幅は呼ぶ側が決める。
 * ふだんは再生バーと同じ上下の端に寄せる。横がバーに重なるときだけ、バーの上（バーが上の隅なら下）へ逃がし、
 * 空いている高さに収まるように行数を減らす（残りはスクロールで見る）。見出しは必ず出す。
 *
 * @param lines  本文に出す行数
 * @param footer 「ほか n 件」の行を出すか
 */
public record LogPlacement(int y, int h, int lines, boolean footer, int maxScroll) {
	public static final int HEADER_H = 14;
	public static final int LINE_H = 10;
	private static final int MARGIN = 6;
	/** 逃がしたときのバーとの間 */
	private static final int GAP = 4;
	/** 下の隅でバーを持ち上げる高さ。ログの高さの上限を決めるため */
	private static final int BOTTOM_LIFT = 76;

	/**
	 * @param bottom      下の隅か
	 * @param x           ログの左端
	 * @param w           ログの幅
	 * @param bottomLimit この横の位置でログの下端を置ける一番下（アクションバーに横が重なるときは、その文字の上）
	 */
	public static LogPlacement of(int guiH, boolean bottom, int x, int w, int bottomLimit, int barX, int barY, int barW, int barH,
			int total, boolean folded) {
		boolean overlaps = x < barX + barW && barX < x + w;
		int maxH = bottom ? Math.min(guiH / 2, guiH - BOTTOM_LIFT - MARGIN) : Math.min(guiH / 2, guiH - 2 * MARGIN);
		int top = overlaps && !bottom ? barY + barH + GAP : MARGIN;
		int end = overlaps && bottom ? Math.min(bottomLimit, barY - GAP) : bottomLimit;
		if (overlaps) {
			maxH = Math.min(maxH, end - top);
		}
		int lines = 0;
		boolean footer = false;
		if (!folded) {
			int maxBody = Math.floorDiv(maxH - HEADER_H - 6, LINE_H);
			maxBody = Math.max(overlaps ? 0 : 3, maxBody);
			if (total <= maxBody) {
				lines = total;
			} else if (maxBody > 0) {
				lines = maxBody - 1;
				footer = true;
			}
		}
		// 本文を 1 行も置けないときは見出しだけ
		int h = folded || lines == 0 && !footer && total > 0 ? HEADER_H : HEADER_H + 2 + (lines + (footer ? 1 : 0)) * LINE_H + 4;
		int y = bottom ? end - h : top;
		y = Math.max(0, Math.min(y, guiH - h));
		return new LogPlacement(y, h, lines, footer, footer && lines > 0 ? total - lines : 0);
	}
}
