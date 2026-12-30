package io.github.tep3idev.tickreel.client;

import java.util.EnumMap;
import java.util.Map;
import java.util.function.Predicate;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;

import io.github.tep3idev.tickreel.BarCorner;
import io.github.tep3idev.tickreel.CursorMode;
import io.github.tep3idev.tickreel.DisplayMode;
import io.github.tep3idev.tickreel.DragSeek;
import io.github.tep3idev.tickreel.PlaybackBarMath;
import io.github.tep3idev.tickreel.PlaybackClock;
import io.github.tep3idev.tickreel.StatusPayload;
import io.github.tep3idev.tickreel.StepConfig;
import io.github.tep3idev.tickreel.TrackDots;
import io.github.tep3idev.tickreel.TrackPayload;
import io.github.tep3idev.tickreel.history.TrackMarks;

/**
 * 画面の端の再生バーと「● 記録中」の表示（描画と配置。マウス操作は {@link PlaybackBarScreen}）。
 * 段は上から、状態とボタン・時間の帯・操作・表示モード・マウス操作の案内。小さくしたときは状態と操作の 2 段。
 * 座標はすべて GUI の座標（GUI 倍率を掛ける前の値）。アイコンは文字ではなく fill で描く（▶ などの字形がフォントに無いことがあるため）。
 * ボタンの位置は {@link Layout} にまとめてあり、描画とマウスの当たり判定の両方が使う。
 */
final class PlaybackBar {
	// 寸法
	/** 画面の端との間。 */
	private static final int MARGIN = 6;
	/** バーの幅の標準（小さくしたバーは中身の幅）。 */
	private static final int BAR_W = 320;
	/** 左のログに場所を譲るときも、これより細くはしない。 */
	private static final int MIN_BAR_W = 260;
	/** バーの上下の余白。 */
	private static final int PAD_Y = 8;
	/** 段と段の間。 */
	private static final int ROW_GAP = 7;
	/** これより低い画面では上下を詰める（左のログの行が、バーに押し出されてなくならないように）。 */
	private static final int SHORT_GUI_H = 270;
	private static final int SHORT_PAD_Y = 5;
	private static final int SHORT_ROW_GAP = 3;
	/** 状態の段・操作の段の高さ（ボタンの高さ）。 */
	private static final int ROW_H = 16;
	/** トラックの高さ。上の 5 px は記録の点（白・緑・橙）、その下にバー。 */
	private static final int TRACK_H = 13;
	private static final int TRACK_BAR_TOP = 5;
	private static final int DOT_TOP = 1;
	private static final int DOT_H = 3;
	private static final int DOT_W = 2;
	/** 一番下の段（案内の文）の高さ。 */
	private static final int FOOT_H = 12;
	private static final int SPEED_BTN_W = 16;
	/** 状態の段の、バッジと tick の間。 */
	private static final int TICK_GAP = 8;
	/** 状態の段のボタンの間。 */
	private static final int TOP_BTN_GAP = 4;
	/** 小さい表示（「● 記録中」と、記録が届いていないときの表示）の余白と行の高さ。 */
	private static final int MINI_PAD = 5;
	private static final int MINI_ROW_H = 13;
	/**
	 * 下の隅に置くとき、ホットバーと体力・満腹度の列・アクションバー（画面中央の左右この幅）に横が重なるなら持ち上げる。
	 * 持ち上げる高さは、アクションバーの文字（下から 61〜74 px）の上まで。vanilla のアクションバーは HUD の最後に近い層へ描くので、
	 * 重なったままだとバーの裏に隠れて読めなくなる（段 5 コミット 1 の撮影で見つかった）。
	 */
	private static final int CENTER_HALF_WIDTH = 150;
	private static final int ACTIONBAR_CLEARANCE = 76;

	/**
	 * 左右の詰め方: 左右の余白・絵のボタンの幅・ボタンの間。画面が狭いときは、操作の段が入るところまで順に詰める。
	 */
	private record Spacing(int pad, int iconW, int gap) {
	}

	private static final Spacing[] SPACINGS = {new Spacing(9, 18, 4), new Spacing(9, 18, 2), new Spacing(7, 16, 1),
			new Spacing(5, 14, 1)};

	/** 表示モードのボタンの詰め方: 文字の左右の余白・ボタンの間。 */
	private record ChipSpacing(int pad, int gap) {
	}

	private static final ChipSpacing[] CHIP_SPACINGS = {new ChipSpacing(2, 4), new ChipSpacing(2, 2), new ChipSpacing(1, 2),
			new ChipSpacing(1, 1)};

	// 色（ARGB）
	private static final int COLOR_PANEL = 0xDB0E1014;
	private static final int COLOR_BORDER = 0x38FFFFFF;
	private static final int COLOR_TEXT = 0xFFFFFFFF;
	private static final int COLOR_LIMITED = 0xFFFF5555;
	private static final int COLOR_TRACK_BG = 0xFF262A31;
	private static final int COLOR_TRACK_REC = 0xFF4A525E;
	private static final int COLOR_TRACK_PLAYED = 0xFFC08A2E;
	private static final int COLOR_TRACK_HATCH = 0xFF3A3150;
	private static final int COLOR_TIP = 0xFFEEF1F5;
	private static final int COLOR_KNOB = 0xFFF0B44C;
	private static final int COLOR_KNOB_EDGE = 0xAA000000;
	/** 文字のボタン（動かす・やり直す）の背景。絵のボタンは背景を塗らない。 */
	private static final int COLOR_BTN = 0xFF262C36;
	private static final int COLOR_ICON = 0xFFDFE3EA;
	private static final int COLOR_ICON_OFF = 0x59CFD4DA;
	private static final int COLOR_ON_BG = 0xFFF0B44C;
	private static final int COLOR_ON_ICON = 0xFF1A1408;
	private static final int COLOR_BRANCH = 0xFFC3A2FF;
	private static final int COLOR_REC_DOT = 0xFFFF5A4E;
	private static final int COLOR_BORDER_LIVE = 0x8CF0B44C;
	private static final int COLOR_HINT = 0xFFF0B44C;
	private static final int COLOR_HINT_LIVE = 0xFF6B737D;
	private static final int COLOR_GHOST = 0xFFC3A2FF;
	private static final int COLOR_DOT_CHANGE = 0xFFE6E9ED;
	private static final int COLOR_DOT_RANDOM = 0xFF7DFF8A;
	private static final int COLOR_DOT_BUD = 0xFFFFB020;
	private static final int COLOR_CHIP_ON_TEXT = 0xFFE6E9ED;
	private static final int COLOR_CHIP_OFF_TEXT = 0xFF7F8792;
	private static final int COLOR_CHIP_SOON_TEXT = 0xFF565C65;

	private PlaybackBar() {
	}

	/** バーの中のボタン。 */
	enum Button {
		FIRST, REVERSE, BACK, PAUSE, FORWARD, PLAY, LAST, SPEED_DOWN, SPEED_UP, BRANCH, HELP, RESUME, SETTINGS, COMPACT
	}

	record Rect(int x, int y, int w, int h) {
		boolean contains(double px, double py) {
			return px >= x && px < x + w && py >= y && py < y + h;
		}

		int right() {
			return x + w;
		}

		int bottom() {
			return y + h;
		}
	}

	/** バー全体・トラック・ボタン・表示モードのボタン（chips）の位置。小さくしたとき（compact）は track・hint が null で、chips は空。 */
	record Layout(Rect bar, Rect row1, Rect track, Rect hint, Rect speedText, Map<Button, Rect> buttons,
			Map<DisplayMode, Rect> chips, boolean compact) {
		/** マウスの位置にある表示モードのボタン（無ければ null）。 */
		DisplayMode chipAt(double px, double py) {
			for (Map.Entry<DisplayMode, Rect> entry : chips.entrySet()) {
				if (entry.getValue().contains(px, py)) {
					return entry.getKey();
				}
			}
			return null;
		}

		/** マウスの位置にあるボタン（無ければ null）。 */
		Button buttonAt(double px, double py) {
			for (Map.Entry<Button, Rect> entry : buttons.entrySet()) {
				if (entry.getValue().contains(px, py)) {
					return entry.getKey();
				}
			}
			return null;
		}

		/** トラックの当たり判定（見た目より縦に少し広い）。小さくしているときは null。 */
		Rect trackHit() {
			return track == null ? null : new Rect(track.x(), track.y() - 2, track.w(), track.h() + 4);
		}
	}

	/**
	 * マウス操作中の見た目の状態（{@link PlaybackBarScreen} が持つ）。live = カーソル画面が開いている。
	 * knob = ドラッグで選んでいる記録の範囲内の tick（サーバーの値が追いつくまでつまみをここに置く）、
	 * ghost = 先端の先を指している目標（離すと計算する）、viewOldest / viewEnd = ドラッグ中に固定したトラックの表示範囲。
	 * 無いものは {@link DragSeek#NONE}。keyName = カーソルを出すキーの名前（案内の文言用）。
	 */
	record Interaction(boolean live, long knob, long ghost, long viewOldest, long viewEnd, Component keyName) {
		static Interaction idle(Component keyName) {
			return new Interaction(false, DragSeek.NONE, DragSeek.NONE, DragSeek.NONE, DragSeek.NONE, keyName);
		}
	}

	/** サーバーから届いた値と、停止中かどうか（描画に要るものだけ）。 */
	record State(long tick, long oldest, long tip, PlaybackClock.Mode mode, int speedIndex, boolean limited) {
		static State of(StatusPayload status) {
			return new State(status.tick(), status.oldest(), status.tip(), PlaybackClock.Mode.fromId(status.mode()),
					status.speedIndex(), status.limited());
		}
	}

	// ---- 配置 ----

	/**
	 * 隅に寄せた左上の座標。下の隅でホットバー・体力の列・アクションバーに横が重なるときは、アクションバーの文字の上まで持ち上げる。
	 */
	static Rect anchor(BarCorner corner, int guiW, int guiH, int w, int h) {
		int x = corner.isRight() ? guiW - MARGIN - w : MARGIN;
		int bottomMargin = MARGIN;
		if (corner.isBottom() && x < guiW / 2 + CENTER_HALF_WIDTH && x + w > guiW / 2 - CENTER_HALF_WIDTH) {
			bottomMargin = ACTIONBAR_CLEARANCE;
		}
		int y = corner.isBottom() ? guiH - bottomMargin - h : MARGIN;
		return new Rect(x, y, w, h);
	}

	/** 上の行の幅を揃えるため、どのバッジでも同じ幅を確保する（バッジの文字が変わってもバーの幅が動かない）。 */
	private static int maxBadgeWidth(Font font) {
		int max = 0;
		for (PlaybackBarMath.Badge badge : PlaybackBarMath.Badge.values()) {
			max = Math.max(max, font.width(Component.translatable("tickreel.bar.badge." + badgeKey(badge))) + 8);
		}
		return max;
	}

	private static int textButtonWidth(Font font, String key) {
		return font.width(Component.translatable(key)) + 10;
	}

	private static int speedTextWidth(Font font) {
		return font.width(Component.translatable("tickreel.bar.speed", "0.25")) + 2;
	}

	static Layout layout(Font font, BarCorner corner, boolean compact, int guiW, int guiH) {
		int redoW = textButtonWidth(font, "tickreel.bar.branch");
		int resumeW = textButtonWidth(font, "tickreel.bar.resume");
		int speedTextW = speedTextWidth(font);
		int speedW = 2 * SPEED_BTN_W + speedTextW;
		Button[] icons = compact
				? new Button[] {Button.REVERSE, Button.BACK, Button.PAUSE, Button.FORWARD, Button.PLAY}
				: new Button[] {Button.FIRST, Button.REVERSE, Button.BACK, Button.PAUSE, Button.FORWARD, Button.PLAY, Button.LAST};

		// 左のログが横に立てない画面では、立てる幅まで縮める（縮めると中身が入らないほど狭いときは、そのまま）
		int beside = guiW - 3 * MARGIN - TickLog.MIN_W;
		int barW = beside >= MIN_BAR_W ? Math.min(BAR_W, beside) : BAR_W;
		int widest = Math.min(barW, guiW - 2 * MARGIN);
		// 操作の段（絵のボタン・速さ・?・やり直す）が入る、一番ゆったりした詰め方を選ぶ
		Spacing spacing = SPACINGS[0];
		int controlsW = 0;
		int maxInner = 0;
		for (Spacing candidate : SPACINGS) {
			spacing = candidate;
			controlsW = icons.length * spacing.iconW() + (icons.length - 1) * spacing.gap() + speedW + spacing.iconW()
					+ 2 * spacing.gap() + (compact ? 0 : spacing.gap() + redoW);
			maxInner = Math.max(60, widest - 2 * spacing.pad());
			if (controlsW <= maxInner) {
				break;
			}
		}
		int iconW = spacing.iconW();
		int gap = spacing.gap();
		int row1W = maxBadgeWidth(font) + TICK_GAP + font.width(Component.translatable("tickreel.bar.tick", "99999"))
				+ TICK_GAP + resumeW + 2 * (TOP_BTN_GAP + iconW);
		int inner = Math.max(controlsW, row1W);
		ChipSpacing chipSpacing = CHIP_SPACINGS[0];
		if (!compact) {
			inner = Math.max(inner, barW - 2 * spacing.pad());
			// 画面に入らないとき（英語や 320x240）は、表示モードのボタンを順に詰める
			int room = Math.min(inner, maxInner);
			for (ChipSpacing candidate : CHIP_SPACINGS) {
				chipSpacing = candidate;
				if (chipsWidth(font, chipSpacing) <= room) {
					break;
				}
			}
			inner = Math.max(inner, chipsWidth(font, chipSpacing));
			// 案内の文が入る幅にする（既定のキーでは広がらない。長い名前のキーを割り当てたときの備え）
			Component keyName = PlaybackBarScreen.keyName();
			for (boolean live : new boolean[] {false, true}) {
				for (boolean toggle : new boolean[] {false, true}) {
					inner = Math.max(inner, font.width(hintText(live, toggle, keyName)));
				}
			}
		}
		inner = Math.min(inner, maxInner);
		int w = inner + 2 * spacing.pad();
		int chipH = chipHeight(font);
		int padY = guiH < SHORT_GUI_H ? SHORT_PAD_Y : PAD_Y;
		int rowGap = guiH < SHORT_GUI_H ? SHORT_ROW_GAP : ROW_GAP;
		int h = 2 * padY + ROW_H + rowGap + ROW_H;
		if (!compact) {
			h += TRACK_H + rowGap + rowGap + chipH + rowGap + FOOT_H;
		}
		Rect bar = anchor(corner, guiW, guiH, w, h);
		int x = bar.x() + spacing.pad();
		int y = bar.y() + padY;
		Rect row1 = new Rect(x, y, inner, ROW_H);
		y = row1.bottom() + rowGap;
		Rect track = null;
		if (!compact) {
			track = new Rect(x, y, inner, TRACK_H);
			y = track.bottom() + rowGap;
		}

		Map<Button, Rect> buttons = new EnumMap<>(Button.class);
		Rect small = new Rect(row1.right() - iconW, row1.y(), iconW, ROW_H);
		buttons.put(Button.COMPACT, small);
		Rect settings = new Rect(small.x() - TOP_BTN_GAP - iconW, row1.y(), iconW, ROW_H);
		buttons.put(Button.SETTINGS, settings);
		buttons.put(Button.RESUME, new Rect(settings.x() - TOP_BTN_GAP - resumeW, row1.y(), resumeW, ROW_H));
		int bx = x;
		for (Button button : icons) {
			buttons.put(button, new Rect(bx, y, iconW, ROW_H));
			bx += iconW + gap;
		}
		// 右端は「やり直す」、その左に「?」（小さくしたバーは「?」が右端）。速さは絵のボタンと「?」の間の中央
		int helpRight = compact ? x + inner : x + inner - redoW - gap;
		Rect help = new Rect(helpRight - iconW, y, iconW, ROW_H);
		int iconsRight = bx - gap;
		int speedX = iconsRight + Math.max(0, help.x() - iconsRight - speedW) / 2;
		buttons.put(Button.SPEED_DOWN, new Rect(speedX, y, SPEED_BTN_W, ROW_H));
		Rect speedText = new Rect(speedX + SPEED_BTN_W, y, speedTextW, ROW_H);
		buttons.put(Button.SPEED_UP, new Rect(speedText.right(), y, SPEED_BTN_W, ROW_H));
		buttons.put(Button.HELP, help);
		Rect hint = null;
		Map<DisplayMode, Rect> chips = new EnumMap<>(DisplayMode.class);
		if (!compact) {
			buttons.put(Button.BRANCH, new Rect(x + inner - redoW, y, redoW, ROW_H));
			int chipY = y + ROW_H + rowGap;
			int cx = x;
			for (DisplayMode mode : DisplayMode.values()) {
				int cw = chipWidth(font, mode, chipSpacing.pad());
				chips.put(mode, new Rect(cx, chipY, cw, chipH));
				cx += cw + chipSpacing.gap();
			}
			hint = new Rect(x, chipY + chipH + rowGap, inner, FOOT_H);
		}
		return new Layout(bar, row1, track, hint, speedText, buttons, chips, compact);
	}

	private static int chipWidth(Font font, DisplayMode mode, int pad) {
		return font.width(chipLabel(mode)) + 2 * pad;
	}

	private static int chipsWidth(Font font, ChipSpacing spacing) {
		int width = -spacing.gap();
		for (DisplayMode mode : DisplayMode.values()) {
			width += chipWidth(font, mode, spacing.pad()) + spacing.gap();
		}
		return width;
	}

	/** 一番下の段の案内の文。停止中でマウス操作をしていないときは、設定がどちらでも同じ文。 */
	static Component hintText(boolean live, boolean toggle, Component keyName) {
		String key = !live ? "tickreel.bar.hint_idle" : toggle ? "tickreel.bar.hint_live_toggle" : "tickreel.bar.hint_live";
		return Component.translatable(key, keyName);
	}

	private static int chipHeight(Font font) {
		return font.lineHeight + 6;
	}

	static Component chipLabel(DisplayMode mode) {
		return Component.translatable("tickreel.mode." + mode.id());
	}

	// ---- 描画: 再生バー ----

	/** そのボタンがいま押せるか（押せないものは薄く描き、マウスを乗せても反応しない）。 */
	static boolean enabled(Button button, State s) {
		return switch (button) {
			case FIRST, BACK -> s.tick() > s.oldest();
			case BRANCH -> s.tick() < s.tip();
			default -> true;
		};
	}

	/** ゲーム中のバー。トラックの点はサーバーから届いたもの、表示モードの on / off は設定。 */
	static void drawBar(GuiGraphicsExtractor g, Font font, Layout layout, State s, Interaction ix) {
		drawBar(g, font, layout, s, ix, StepClientState.track(), StepConfig.get()::modeOn);
	}

	/** トラックの点（無ければ null）と表示モードの on / off を渡して描く（チートシートのバーが、見本の状態を出すのに使う）。 */
	static void drawBar(GuiGraphicsExtractor g, Font font, Layout layout, State s, Interaction ix, TrackPayload track,
			Predicate<DisplayMode> modeOn) {
		Rect bar = layout.bar();
		panel(g, bar, ix.live() ? COLOR_BORDER_LIVE : COLOR_BORDER);

		// 状態の段: バッジ・いまの tick・メモリ上限（超えて、入りきるときだけ）。右のボタンは drawButtons が描く
		Rect row1 = layout.row1();
		PlaybackBarMath.Badge badge = PlaybackBarMath.badge(s.mode(), s.tick(), s.tip());
		Component badgeText = Component.translatable("tickreel.bar.badge." + badgeKey(badge));
		int badgeW = font.width(badgeText) + 8;
		g.fill(row1.x(), row1.y() + 1, row1.x() + badgeW, row1.bottom() - 1, badgeBack(badge));
		g.text(font, badgeText, row1.x() + 4, textY(row1, font), badgeFore(badge), false);
		Component tick = Component.translatable("tickreel.bar.tick", s.tick());
		int tickX = row1.x() + badgeW + TICK_GAP;
		g.text(font, tick, tickX, textY(row1, font), COLOR_TEXT, true);
		if (s.limited()) {
			Component limited = Component.translatable("tickreel.hud.limited");
			int limitedX = tickX + font.width(tick) + TICK_GAP;
			if (limitedX + font.width(limited) + TOP_BTN_GAP <= layout.buttons().get(Button.RESUME).x()) {
				g.text(font, limited, limitedX, textY(row1, font), COLOR_LIMITED, true);
			}
		}

		if (!layout.compact()) {
			long viewOldest = ix.viewOldest() != DragSeek.NONE ? ix.viewOldest() : s.oldest();
			long viewEnd = ix.viewEnd() != DragSeek.NONE ? ix.viewEnd() : PlaybackBarMath.viewEnd(s.oldest(), s.tip());
			drawTrack(g, layout.track(), s, ix, viewOldest, viewEnd, track);
			drawHint(g, font, layout, ix);
		}

		drawButtons(g, font, layout, s);
		if (!layout.compact()) {
			drawChips(g, font, layout, modeOn);
		}
	}

	/** 一番下の案内の文。先端の先へドラッグしている間は、目標の tick。 */
	private static Component footText(Interaction ix) {
		return ix.ghost() != DragSeek.NONE ? Component.translatable("tickreel.bar.ghost", ix.ghost())
				: hintText(ix.live(), StepConfig.get().cursorMode() == CursorMode.TOGGLE, ix.keyName());
	}

	/** 案内の文字のある範囲（段の右寄せ）。 */
	static Rect hintRect(Font font, Layout layout, Interaction ix) {
		Rect hint = layout.hint();
		int w = font.width(footText(ix));
		return new Rect(hint.right() - w, hint.y(), w, hint.h());
	}

	/** 一番下: マウス操作の案内。 */
	static void drawHint(GuiGraphicsExtractor g, Font font, Layout layout, Interaction ix) {
		Rect r = hintRect(font, layout, ix);
		int color = ix.ghost() != DragSeek.NONE ? COLOR_GHOST : ix.live() ? COLOR_HINT_LIVE : COLOR_HINT;
		g.text(font, footText(ix), r.x(), textY(r, font), color, true);
	}

	static void drawTrack(GuiGraphicsExtractor g, Rect track, State s, Interaction ix, long viewOldest, long viewEnd,
			TrackPayload payload) {
		int w = track.w();
		long now = ix.knob() != DragSeek.NONE ? ix.knob() : s.tick();
		int pxTip = PlaybackBarMath.pixel(s.tip(), viewOldest, viewEnd, w);
		int pxNow = PlaybackBarMath.pixel(now, viewOldest, viewEnd, w);
		int top = track.y() + TRACK_BAR_TOP;
		int bottom = top + 4;
		g.fill(track.x(), top, track.x() + w, bottom, COLOR_TRACK_BG);
		// 記録済み（灰）と、そのうちいまの位置まで（橙）
		g.fill(track.x(), top, track.x() + pxTip, bottom, COLOR_TRACK_REC);
		g.fill(track.x(), top, track.x() + pxNow, bottom, COLOR_TRACK_PLAYED);
		// 先端の先（斜線）
		int beyond = w - pxTip;
		for (int row = 0; row < 4; row++) {
			for (int start = -row; start < beyond; start += 6) {
				int x0 = Math.max(0, start);
				int x1 = Math.min(beyond, start + 3);
				if (x1 > x0) {
					g.fill(track.x() + pxTip + x0, top + row, track.x() + pxTip + x1, top + row + 1, COLOR_TRACK_HATCH);
				}
			}
		}
		drawDots(g, track, viewOldest, viewEnd, payload);
		// 先端の印・（ドラッグで先端の先を指しているときの）目標・いまの位置のつまみ
		g.fill(track.x() + pxTip, track.y() + 1, track.x() + pxTip + 1, track.bottom() - 1, COLOR_TIP);
		if (ix.ghost() != DragSeek.NONE) {
			int gx = track.x() + PlaybackBarMath.pixel(ix.ghost(), viewOldest, viewEnd, w);
			g.fill(gx, track.y() + 1, gx + 2, track.bottom() - 1, COLOR_GHOST);
		}
		int kx = track.x() + pxNow;
		g.fill(kx - 2, track.y() - 1, kx + 3, track.bottom() + 1, COLOR_KNOB_EDGE);
		g.fill(kx - 1, track.y(), kx + 2, track.bottom(), COLOR_KNOB);
	}

	/** トラックの上の点（サーバーから届いた frame ごとの印）。白 = 変化・緑 = ランダム・橙 = BUD の始まり。密なときは間引く。 */
	private static void drawDots(GuiGraphicsExtractor g, Rect track, long viewOldest, long viewEnd, TrackPayload payload) {
		for (TrackDots.Dot dot : dots(payload, track.w(), viewOldest, viewEnd)) {
			int color = dotColor(dot.marks());
			int x = track.x() + Math.min(dot.px(), track.w() - DOT_W);
			g.fill(x, track.y() + DOT_TOP, x + DOT_W, track.y() + DOT_TOP + DOT_H, color);
		}
	}

	/** トラックに打つ点（間引き済み）。サーバーから届いていなければ空。gametest も読む。 */
	static java.util.List<TrackDots.Dot> dots(int trackWidth, long viewOldest, long viewEnd) {
		return dots(StepClientState.track(), trackWidth, viewOldest, viewEnd);
	}

	private static java.util.List<TrackDots.Dot> dots(TrackPayload payload, int trackWidth, long viewOldest, long viewEnd) {
		if (payload == null) {
			return java.util.List.of();
		}
		return TrackDots.thin(payload.ticks(), payload.marks(), viewOldest, viewEnd, trackWidth, TrackDots.MIN_GAP);
	}

	/** トラックの点の色（印は {@link TrackMarks} のどれか 1 つ）。 */
	static int dotColor(int marks) {
		return switch (marks) {
			case TrackMarks.BUD -> COLOR_DOT_BUD;
			case TrackMarks.RANDOM -> COLOR_DOT_RANDOM;
			default -> COLOR_DOT_CHANGE;
		};
	}

	private static void drawChips(GuiGraphicsExtractor g, Font font, Layout layout, Predicate<DisplayMode> modeOn) {
		for (Map.Entry<DisplayMode, Rect> entry : layout.chips().entrySet()) {
			drawChip(g, font, entry.getKey(), entry.getValue(), modeOn.test(entry.getKey()));
		}
	}

	/** 表示モードのボタン 1 つ（背景なし。文字の明るさと下の色線で on / off を示す）。 */
	static void drawChip(GuiGraphicsExtractor g, Font font, DisplayMode mode, Rect r, boolean on) {
		boolean soon = !mode.implemented();
		Component label = chipLabel(mode);
		g.text(font, label, r.x() + (r.w() - font.width(label)) / 2, r.y() + 2, soon ? COLOR_CHIP_SOON_TEXT : on ? COLOR_CHIP_ON_TEXT : COLOR_CHIP_OFF_TEXT, false);
		// 下の色線（モードの色。off は薄く、準備中はさらに薄い）
		int alpha = on ? 0xFF : soon ? 0x2E : 0x66;
		g.fill(r.x(), r.bottom() - 2, r.right(), r.bottom() - 1, withAlpha(0xFF000000 | mode.rgb(), alpha));
	}

	private static void drawButtons(GuiGraphicsExtractor g, Font font, Layout layout, State s) {
		for (Map.Entry<Button, Rect> entry : layout.buttons().entrySet()) {
			drawStateButton(g, font, entry.getKey(), entry.getValue(), s);
		}
		Rect st = layout.speedText();
		Component speed = Component.translatable("tickreel.bar.speed", PlaybackClock.format(s.speedIndex()));
		g.text(font, speed, st.x() + (st.w() - font.width(speed)) / 2, textY(st, font), COLOR_TEXT, true);
	}

	/** いまの状態のボタン 1 つ（チートシートが、光らせるボタンを描き直すのにも使う）。 */
	static void drawStateButton(GuiGraphicsExtractor g, Font font, Button button, Rect r, State s) {
		boolean enabled = switch (button) {
			case SPEED_DOWN -> s.speedIndex() > 0;
			case SPEED_UP -> s.speedIndex() < PlaybackClock.SPEED_COUNT - 1;
			default -> enabled(button, s);
		};
		boolean on = switch (button) {
			case REVERSE -> s.mode() == PlaybackClock.Mode.REVERSE;
			case PLAY -> s.mode() == PlaybackClock.Mode.FORWARD;
			case PAUSE -> s.mode() == PlaybackClock.Mode.STOPPED;
			default -> false;
		};
		drawButton(g, font, button, r, on, enabled);
	}

	/** ボタン 1 つ。on = 選ばれている（再生・逆再生・一時停止）、enabled = 薄く描かない。 */
	private static void drawButton(GuiGraphicsExtractor g, Font font, Button button, Rect r, boolean on, boolean enabled) {
		switch (button) {
			case BRANCH -> textButton(g, font, "tickreel.bar.branch", r,
					enabled ? COLOR_BRANCH : withAlpha(COLOR_BRANCH, 0x55));
			case RESUME -> textButton(g, font, "tickreel.bar.resume", r, COLOR_ICON);
			case HELP -> g.text(font, "?", r.x() + (r.w() - font.width("?") + 1) / 2, textY(r, font), COLOR_ICON, false);
			case SETTINGS -> gear(g, r.x() + r.w() / 2, r.y() + r.h() / 2, COLOR_ICON);
			case COMPACT -> {
				// ▭（小さくする / 戻す）
				int cx = r.x() + r.w() / 2;
				int cy = r.y() + r.h() / 2;
				g.outline(cx - 4, cy - 2, 9, 5, COLOR_ICON);
			}
			case SPEED_DOWN, SPEED_UP -> {
				int color = enabled ? COLOR_ICON : COLOR_ICON_OFF;
				int cx = r.x() + r.w() / 2;
				int cy = r.y() + r.h() / 2;
				g.fill(cx - 2, cy, cx + 3, cy + 1, color);
				if (button == Button.SPEED_UP) {
					g.fill(cx, cy - 2, cx + 1, cy + 3, color);
				}
			}
			default -> {
				if (on) {
					g.fill(r.x(), r.y(), r.right(), r.bottom(), COLOR_ON_BG);
				}
				icon(g, button, r, on ? COLOR_ON_ICON : !enabled ? COLOR_ICON_OFF : COLOR_ICON);
			}
		}
	}

	private static void textButton(GuiGraphicsExtractor g, Font font, String key, Rect r, int color) {
		g.fill(r.x(), r.y(), r.right(), r.bottom(), COLOR_BTN);
		Component label = Component.translatable(key);
		g.text(font, label, r.x() + (r.w() - font.width(label)) / 2, textY(r, font), color, false);
	}

	// ---- 描画: アイコン（fill のドット絵） ----

	private static void icon(GuiGraphicsExtractor g, Button button, Rect r, int color) {
		int cy = r.y() + r.h() / 2;
		switch (button) {
			case FIRST -> {
				int x = r.x() + (r.w() - 10) / 2;
				g.fill(x, cy - 3, x + 2, cy + 4, color);
				triangle(g, x + 2, cy, 4, false, color);
				triangle(g, x + 6, cy, 4, false, color);
			}
			case REVERSE -> triangle(g, r.x() + (r.w() - 5) / 2, cy, 5, false, color);
			case BACK -> {
				int x = r.x() + (r.w() - 7) / 2;
				triangle(g, x, cy, 4, false, color);
				g.fill(x + 5, cy - 3, x + 7, cy + 4, color);
			}
			case PAUSE -> {
				int x = r.x() + (r.w() - 7) / 2;
				g.fill(x, cy - 4, x + 3, cy + 5, color);
				g.fill(x + 4, cy - 4, x + 7, cy + 5, color);
			}
			case FORWARD -> {
				int x = r.x() + (r.w() - 7) / 2;
				g.fill(x, cy - 3, x + 2, cy + 4, color);
				triangle(g, x + 3, cy, 4, true, color);
			}
			case PLAY -> triangle(g, r.x() + (r.w() - 5) / 2, cy, 5, true, color);
			case LAST -> {
				int x = r.x() + (r.w() - 10) / 2;
				triangle(g, x, cy, 4, true, color);
				triangle(g, x + 4, cy, 4, true, color);
				g.fill(x + 8, cy - 3, x + 10, cy + 4, color);
			}
			default -> {
			}
		}
	}

	/** ⚙（9x9 の歯車。中心 (cx, cy)。輪 + 縦横斜めの 8 つの歯 + 真ん中の穴）。 */
	private static void gear(GuiGraphicsExtractor g, int cx, int cy, int color) {
		for (int dy = -4; dy <= 4; dy++) {
			for (int dx = -4; dx <= 4; dx++) {
				int d2 = dx * dx + dy * dy;
				boolean ring = d2 >= 5 && d2 <= 10;
				boolean tooth = (dx == 0 || dy == 0 || Math.abs(dx) == Math.abs(dy)) && d2 >= 11 && d2 <= 18;
				if (ring || tooth) {
					g.fill(cx + dx, cy + dy, cx + dx + 1, cy + dy + 1, color);
				}
			}
		}
	}

	/** 幅 w・高さ 2w-1 の三角形（cy が縦の中心）。right = 頂点が右、そうでなければ左。 */
	private static void triangle(GuiGraphicsExtractor g, int x, int cy, int w, boolean right, int color) {
		int h = 2 * w - 1;
		int top = cy - w + 1;
		for (int row = 0; row < h; row++) {
			int len = Math.min(row, h - 1 - row) + 1;
			if (right) {
				g.fill(x, top + row, x + len, top + row + 1, color);
			} else {
				g.fill(x + w - len, top + row, x + w, top + row + 1, color);
			}
		}
	}

	// ---- 描画: 停止していないときの「● 記録中」と、記録が届いていないときの最小の表示 ----

	/** 停止していないとき、隅に小さく「● 記録中」。 */
	static void drawPill(GuiGraphicsExtractor g, Font font, BarCorner corner, int guiW, int guiH) {
		Component text = Component.translatable("tickreel.bar.recording");
		int w = 4 + 7 + 4 + font.width(text) + 5;
		int h = font.lineHeight + 6;
		Rect r = anchor(corner, guiW, guiH, w, h);
		panel(g, r);
		int dx = r.x() + 4;
		int dy = r.y() + (h - 7) / 2;
		// 直径 7 の円（行ごとの幅 3・5・7・7・7・5・3）
		int[] widths = {3, 5, 7, 7, 7, 5, 3};
		for (int row = 0; row < widths.length; row++) {
			int inset = (7 - widths[row]) / 2;
			g.fill(dx + inset, dy + row, dx + inset + widths[row], dy + row + 1, COLOR_REC_DOT);
		}
		g.text(font, text, dx + 7 + 4, r.y() + 3, COLOR_TEXT, true);
	}

	/** 記録が届いていない（専用サーバーなど）とき、停止中だけ「停止中  tick N」を隅に出す。 */
	static void drawMinimal(GuiGraphicsExtractor g, Font font, BarCorner corner, int guiW, int guiH, long tick) {
		Component label = Component.translatable("tickreel.hud.frozen");
		Component text = Component.translatable("tickreel.bar.tick", tick);
		int badgeW = font.width(label) + 8;
		int w = MINI_PAD + badgeW + 6 + font.width(text) + MINI_PAD;
		int h = MINI_PAD + MINI_ROW_H + MINI_PAD;
		Rect r = anchor(corner, guiW, guiH, w, h);
		panel(g, r);
		Rect row = new Rect(r.x() + MINI_PAD, r.y() + MINI_PAD, w - 2 * MINI_PAD, MINI_ROW_H);
		g.fill(row.x(), row.y(), row.x() + badgeW, row.bottom(), badgeBack(PlaybackBarMath.Badge.PAUSED));
		g.text(font, label, row.x() + 4, textY(row, font), badgeFore(PlaybackBarMath.Badge.PAUSED), false);
		g.text(font, text, row.x() + badgeW + 6, textY(row, font), COLOR_TEXT, true);
	}

	// ---- 部品 ----

	private static void panel(GuiGraphicsExtractor g, Rect r) {
		panel(g, r, COLOR_BORDER);
	}

	private static void panel(GuiGraphicsExtractor g, Rect r, int border) {
		g.fill(r.x(), r.y(), r.right(), r.bottom(), COLOR_PANEL);
		g.outline(r.x(), r.y(), r.w(), r.h(), border);
	}

	/** マウスを乗せた押せるボタンに重ねる明るい膜。 */
	static void drawHover(GuiGraphicsExtractor g, Rect r) {
		g.fill(r.x(), r.y(), r.right(), r.bottom(), 0x33FFFFFF);
		g.outline(r.x(), r.y(), r.w(), r.h(), 0x88FFFFFF);
	}

	private static int textY(Rect r, Font font) {
		return r.y() + (r.h() - font.lineHeight) / 2 + 1;
	}

	private static int withAlpha(int argb, int alpha) {
		return (alpha << 24) | (argb & 0xFFFFFF);
	}

	private static String badgeKey(PlaybackBarMath.Badge badge) {
		return switch (badge) {
			case TRACE -> "trace";
			case COMPUTE -> "compute";
			case REVERSE -> "reverse";
			case PAUSED -> "paused";
		};
	}

	private static int badgeBack(PlaybackBarMath.Badge badge) {
		return switch (badge) {
			case TRACE -> 0xFF173A35;
			case COMPUTE -> 0xFF2F2645;
			case REVERSE -> 0xFF1D3048;
			case PAUSED -> 0xFF3A3326;
		};
	}

	private static int badgeFore(PlaybackBarMath.Badge badge) {
		return switch (badge) {
			case TRACE -> 0xFF5FE0C4;
			case COMPUTE -> 0xFFC3A2FF;
			case REVERSE -> 0xFF7DB8FF;
			case PAUSED -> 0xFFF0C674;
		};
	}
}
