package io.github.tep3idev.tickreel.client;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import net.minecraft.client.KeyMapping;
import net.minecraft.client.gui.ComponentPath;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.navigation.FocusNavigationEvent;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.InputWithModifiers;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

import io.github.tep3idev.tickreel.BarCorner;
import io.github.tep3idev.tickreel.DisplayMode;
import io.github.tep3idev.tickreel.PlaybackBarMath;
import io.github.tep3idev.tickreel.PlaybackClock;
import io.github.tep3idev.tickreel.StatusPayload;
import io.github.tep3idev.tickreel.StepConfig;
import io.github.tep3idev.tickreel.TextWrap;
import io.github.tep3idev.tickreel.TickEventsPayload;
import io.github.tep3idev.tickreel.TrackPayload;
import io.github.tep3idev.tickreel.history.TrackMarks;

/**
 * チートシート（ボタンとキーの早見表）。2 ページ。
 * <ul>
 * <li>操作: 再生バーを普段の隅に普段の大きさ（小さくしたバーの設定でも普通のバー）で描き、同じ段の横に短い説明とキーを置く。
 * 世界の表示（①②③・あと n）と出来事のログにも短い説明を付ける。横に置けない狭い画面では、バーの上に画面の幅いっぱいの一覧
 * （バーの段ごとに横に並べて折り返し、入らない分はスクロール）を出し、下に隠れる出来事のログは描かない。</li>
 * <li>表示の意味: 表示モード 8 つの絵とバー。</li>
 * </ul>
 * ボタン・説明のどちらを押しても、対応する所が一緒に光って、ほかは暗くなる（実際の操作はしない）。開いている間は、下の HUD のバーを描かない
 * （{@link StepHud}）。開いているだけで世界にも記録にも何も送らず、ゲームは止めない（isPauseScreen = false）。
 * 説明の文と対応表は {@link CheatSheetContent}、絵は {@link CheatSheetArt}。
 * <p>
 * 押せる所はすべて {@link Part}（バニラのボタン）なので、Tab・矢印・Enter でも選べる。gametest は {@link CheatSheetProbe} が読む。
 */
public final class CheatSheetScreen extends Screen {
	enum Page {
		CONTROLS, OVERLAYS
	}

	/** 説明の置き方。ALIGNED = バーの同じ段の横、FLOW = バーの横に折り返して積む、STACKED = バーの上下に縦の一覧。 */
	enum Arrangement {
		ALIGNED, FLOW, STACKED
	}

	/** 画面の端とボタンの間。 */
	private static final int EDGE = 8;
	/** 再生バーと画面の端の間（{@link PlaybackBar#anchor} と同じ）。 */
	private static final int BAR_MARGIN = 6;
	private static final int BUTTON_H = 18;
	/** 説明とバーの間。 */
	private static final int SIDE_GAP = 10;
	private static final int NOTE_H = 16;
	private static final int NOTE_PAD = 3;
	/** 説明の中の、文とキーの間。 */
	private static final int CAP_GAP = 4;
	/** 同じ段の説明どうしの間。 */
	private static final int NOTE_GAP = 6;
	private static final int FLOW_LINE = 17;
	/** 縦の一覧（狭い画面）の説明の高さと、折り返した行の間・段の間。 */
	private static final int LIST_H = 14;
	private static final int LIST_WRAP_GAP = 1;
	private static final int LIST_GROUP_GAP = 4;
	private static final int CAP_H = 13;
	private static final int DET_LINE = 14;
	private static final int SCROLL_STEP = 18;
	/** 表示モードのカードの大きい形: 幅の下限と上限、絵の高さ。 */
	private static final int CARD_MIN_W = 150;
	private static final int CARD_MAX_W = 206;
	private static final int CARD_ART = 74;
	private static final int SMALL_ART = 24;
	/** 名前と説明が 1 行に入るときのカードの絵の高さ。 */
	private static final int LINE_ART = 16;

	private static final int TEXT = 0xFFE8EBF0;
	private static final int MUTED = 0xFFA3ABB8;
	private static final int HIGHLIGHT = 0xFFFFE27A;
	private static final int HIGHLIGHT_BG = 0xFF4A4120;
	private static final int HOVER = 0xFFCFD5DE;
	private static final int CAP_BG = 0xFF0F1218;
	private static final int CAP_BORDER = 0xFF6B7584;
	private static final int BUTTON_BG = 0xFF1C212A;
	private static final int BUTTON_BORDER = 0xFF39414E;
	private static final int BUTTON_SELECTED = 0xFF1D4568;
	private static final int BUTTON_SELECTED_BORDER = 0xFF5FB2F5;
	private static final int PANEL = 0xF20F1218;
	private static final int TAG_BG = 0xE00F1218;
	/** 暗くするときの、文字の濃さ。 */
	private static final int DIM_ALPHA = 0x58;
	/** 暗くするときの、バーの上にかぶせる膜。 */
	private static final int BAR_VEIL = 0xAD0E1014;

	private final Screen parent;
	private Page page = Page.CONTROLS;
	/** 選んでいる項目（{@link CheatSheetContent.Topic} の id。無ければ null）。 */
	private String selected;
	private int scroll;

	private CheatSheetContent content;
	private PlaybackBar.Layout bar;
	/** 狭い画面で、下の隅のバーを持ち上げずに端へ寄せるときのずれ。 */
	private int barDy;
	private Arrangement arrangement;
	private final List<Part> parts = new ArrayList<>();
	/** 世界の表示とログの説明（位置は描くたびに決める）。 */
	private Tag orderTag;
	private Tag scheduleTag;
	private Tag logTag;
	/** スクロールする範囲と、中身の高さ。無ければ null。 */
	private Box area;
	private int contentHeight;
	/** 文字がはみ出しているカード（gametest 用）。 */
	private final List<String> cardProblems = new ArrayList<>();
	/** 直近に描いた詳しい説明の矩形と文字。 */
	private Box detailBox;
	private String detailText = "";
	private Component focusAfterBuild;

	/** parent = 閉じたときに戻る画面（バーやキーからは null = ゲームに戻る）。 */
	CheatSheetScreen(Screen parent) {
		super(Component.translatable("tickreel.help.title"));
		this.parent = parent;
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}

	@Override
	public void onClose() {
		minecraft.gui.setScreen(parent);
	}

	// ---- 部品 ----

	record Box(int x, int y, int w, int h) {
		int right() {
			return x + w;
		}

		int bottom() {
			return y + h;
		}

		boolean overlaps(Box o) {
			return x < o.right() && o.x < right() && y < o.bottom() && o.y < bottom();
		}

		boolean contains(double px, double py) {
			return px >= x && px < right() && py >= y && py < bottom();
		}

		/** 両方を含む矩形。a は null でもよい。 */
		static Box union(Box a, Box b) {
			if (a == null) {
				return b;
			}
			int x = Math.min(a.x(), b.x());
			int y = Math.min(a.y(), b.y());
			return new Box(x, y, Math.max(a.right(), b.right()) - x, Math.max(a.bottom(), b.bottom()) - y);
		}
	}

	private interface Painter {
		void paint(GuiGraphicsExtractor g, Part part);
	}

	/** 押せる所の 1 つ。name は gametest 用の名前、topic は押すと選ぶ項目（ボタンなら null）。 */
	private class Part extends ConfigWidgets.Base {
		final String name;
		final String topic;
		final Set<String> elements;
		private final Painter painter;
		/** Tab・矢印で止まるか。 */
		boolean focusable = true;
		/** 出しているか（置き場所の無い札は出さない）。 */
		boolean shown = true;
		/** スクロールする範囲の中身か。contentY は範囲の上端からの位置。 */
		boolean scrolls;
		int contentY;

		Part(String name, String topic, Set<String> elements, Component narration, Box box, Runnable action,
				Painter painter) {
			super(box.w(), box.h(), narration, action);
			this.name = name;
			this.topic = topic;
			this.elements = elements;
			this.painter = painter;
			setX(box.x());
			setY(box.y());
		}

		Box box() {
			return new Box(getX(), getY(), getWidth(), getHeight());
		}

		boolean outlined() {
			return isHovered() || isFocused();
		}

		@Override
		public void onPress(InputWithModifiers input) {
			// ページを替えると部品を作り直すので、キーボードで押したときは新しいボタンにフォーカスを戻す
			if (topic == null && input instanceof KeyEvent) {
				focusAfterBuild = getMessage();
			}
			super.onPress(input);
			// 詳しい説明の行が増えて一覧が縮んでも、押した所は見えるようにする
			if (scrolls) {
				position();
				reveal(this);
			}
		}

		@Override
		public ComponentPath nextFocusPath(FocusNavigationEvent event) {
			return focusable && shown ? super.nextFocusPath(event) : null;
		}

		@Override
		protected void extractContents(GuiGraphicsExtractor g) {
			painter.paint(g, this);
		}
	}

	/** 世界の表示・ログの説明の札。 */
	private static final class Tag {
		Part part;
		Component text = Component.empty();
		/** 線でつなぐ先（無ければ null）。 */
		int[] target;
	}

	private Part add(Part part) {
		addWidget(part);
		parts.add(part);
		return part;
	}

	/** 部分の集まりが、選んでいる項目の部分を含むか。 */
	private boolean lit(Set<String> elements) {
		CheatSheetContent.Topic topic = content.topic(selected);
		return topic != null && elements.stream().anyMatch(topic.elements()::contains);
	}

	private boolean dim(Set<String> elements) {
		return selected != null && !lit(elements);
	}

	private void pick(String topic) {
		selected = topic.equals(selected) ? null : topic;
	}

	private static int faded(int argb, boolean dim) {
		return dim ? (argb & 0xFFFFFF) | (DIM_ALPHA << 24) : argb;
	}

	private static Component plain(Component text) {
		String s = text.getString();
		return s.indexOf(TextWrap.ZWSP) < 0 ? text : Component.literal(TextWrap.strip(s)).withStyle(text.getStyle());
	}

	private int textWidth(Component text) {
		return font.width(plain(text));
	}

	private List<String> wrap(Component text, int width) {
		return TextWrap.wrap(text.getString(), font::width, width);
	}

	// ---- 組み立て ----

	@Override
	protected void init() {
		content = CheatSheetContent.create();
		if (content.topic(selected) == null) {
			selected = null;
		}
		parts.clear();
		orderTag = null;
		scheduleTag = null;
		logTag = null;
		area = null;
		contentHeight = 0;
		cardProblems.clear();
		detailBox = null;

		BarCorner corner = StepConfig.get().barCorner();
		bar = PlaybackBar.layout(font, corner, false, width, height);
		int buttonY = corner.isBottom() ? EDGE : height - EDGE - BUTTON_H;
		arrangement = chooseArrangement(corner, buttonY);
		barDy = arrangement == Arrangement.STACKED && corner.isBottom()
				? height - BAR_MARGIN - bar.bar().h() - bar.bar().y() : 0;

		Part first = addButtons(buttonY);
		addBarParts();
		if (page == Page.OVERLAYS) {
			addCards(corner, buttonY);
		} else if (arrangement == Arrangement.STACKED) {
			addList(corner, buttonY);
		} else {
			addSideNotes(corner);
			addTags();
		}
		position();
		if (focusAfterBuild != null) {
			Component wanted = focusAfterBuild;
			focusAfterBuild = null;
			setFocused(parts.stream().filter(p -> p.getMessage().equals(wanted)).findFirst().orElse(first));
		}
	}

	/** 上（バーが上の隅なら下）の帯: 左にページ、右に「キーを変える」と「閉じる」。返すのは最初の部品。 */
	private Part addButtons(int y) {
		KeyMapping help = StepKeys.openHelpKey();
		Component controls = CheatSheetContent.text("page.controls");
		Component overlays = CheatSheetContent.text("page.overlays");
		Component keys = CheatSheetContent.text("keys");
		Component close = CheatSheetContent.text("close");
		Component closeKey = help.isUnbound() ? null : help.getTranslatedKeyMessage();
		int tabsW = textWidth(controls) + textWidth(overlays) + 2 * 20 + 4;
		int keysW = textWidth(keys) + 20;
		// 長い名前のキーで入らないときは、キーの名前を省く
		if (closeKey != null && tabsW + keysW + textWidth(close) + 8 + textWidth(closeKey) + 20 + 4 + 2 * EDGE + 8 > width) {
			closeKey = null;
		}
		Component closeLabel = closeKey == null ? close
				: close.copy().append(Component.literal("  ").append(closeKey.copy().withColor(MUTED & 0xFFFFFF)));
		Part first = button("tab.controls", controls, EDGE, y, () -> page == Page.CONTROLS, () -> turn(Page.CONTROLS));
		button("tab.overlays", overlays, first.box().right() + 4, y, () -> page == Page.OVERLAYS,
				() -> turn(Page.OVERLAYS));
		int closeW = textWidth(closeLabel) + 20;
		button("keys", keys, width - EDGE - closeW - 4 - keysW, y, () -> false,
				() -> minecraft.gui.setScreen(new SettingsScreen(this, SettingsScreen.Tab.KEYS)));
		button("close", closeLabel, width - EDGE - closeW, y, () -> false, this::onClose);
		return first;
	}

	private Part button(String name, Component label, int x, int y, java.util.function.BooleanSupplier current,
			Runnable action) {
		Box box = new Box(x, y, textWidth(label) + 20, BUTTON_H);
		return add(new Part(name, null, Set.of(), label, box, action, (g, part) -> {
			boolean on = current.getAsBoolean();
			g.fill(part.getX(), part.getY(), part.box().right(), part.box().bottom(), on ? BUTTON_SELECTED : BUTTON_BG);
			g.outline(part.getX(), part.getY(), part.getWidth(), part.getHeight(),
					part.outlined() ? 0xFFFFFFFF : on ? BUTTON_SELECTED_BORDER : BUTTON_BORDER);
			g.text(font, label, part.getX() + 10, part.getY() + 5, TEXT, false);
		}));
	}

	private void turn(Page next) {
		if (page != next) {
			page = next;
			selected = null;
			scroll = 0;
			rebuildWidgets();
		}
	}

	/** バーの部分の当たり判定（絵はバーと一緒に描くので、ここは縁だけ）。 */
	private void addBarParts() {
		for (Map.Entry<PlaybackBar.Button, PlaybackBar.Rect> e : bar.buttons().entrySet()) {
			barPart(CheatSheetContent.element(e.getKey()), e.getValue());
		}
		barPart(CheatSheetContent.TRACK, bar.trackHit());
		bar.chips().forEach((mode, r) -> barPart(mode.id(), r));
		barPart(CheatSheetContent.CURSOR, PlaybackBar.hintRect(font, bar, interaction()));
	}

	private void barPart(String element, PlaybackBar.Rect r) {
		CheatSheetContent.Topic topic = content.topic(element);
		add(new Part("bar." + element, element, topic.elements(), topic.title(),
				new Box(r.x(), r.y() + barDy, r.w(), r.h()), () -> pick(element), (g, part) -> {
					if (part.outlined()) {
						g.outline(part.getX(), part.getY(), part.getWidth(), part.getHeight(), HOVER);
					}
				}));
	}

	private Box barBox() {
		PlaybackBar.Rect r = bar.bar();
		return new Box(r.x(), r.y() + barDy, r.w(), r.h());
	}

	// ---- 説明の大きさ ----

	private int capWidth(CheatSheetContent.KeyCap cap) {
		return Math.max(14, textWidth(cap.text()) + 10);
	}

	private int capsWidth(List<CheatSheetContent.KeyCap> caps, String joiner) {
		int w = 0;
		for (int i = 0; i < caps.size(); i++) {
			w += capWidth(caps.get(i)) + (i == 0 ? 0 : CAP_GAP + (joiner == null ? 0 : font.width(joiner) + CAP_GAP));
		}
		return w;
	}

	private int noteWidth(CheatSheetContent.Note note) {
		return 2 * NOTE_PAD + textWidth(note.label())
				+ (note.caps().isEmpty() ? 0 : CAP_GAP + capsWidth(note.caps(), note.joiner()));
	}

	private int rowWidth(List<CheatSheetContent.Note> row) {
		return row.stream().mapToInt(this::noteWidth).sum() + NOTE_GAP * (row.size() - 1);
	}

	/** 説明を置けるバーの横の幅。反対側の出来事のログは隠さない。 */
	private int sideWidth(BarCorner corner) {
		PlaybackBar.Rect outer = bar.bar();
		int near = 4;
		Box log = logPanel(StepHud.currentEvents(minecraft));
		if (log != null && log.y() < outer.bottom() && log.bottom() > outer.y()) {
			near = 4 + (corner.isRight() ? log.right() : width - log.x());
		}
		return corner.isRight() ? outer.x() - SIDE_GAP - near : width - near - outer.right() - SIDE_GAP;
	}

	private Arrangement chooseArrangement(BarCorner corner, int buttonY) {
		int side = sideWidth(corner);
		if (content.rows.stream().allMatch(row -> rowWidth(row) <= side)) {
			return Arrangement.ALIGNED;
		}
		int room = corner.isBottom() ? bar.bar().bottom() - (buttonY + BUTTON_H + 4) : buttonY - 4 - bar.bar().y();
		boolean fits = content.rows.stream().flatMap(List::stream).allMatch(note -> noteWidth(note) <= side);
		return fits && flowLines(side).size() * FLOW_LINE <= room ? Arrangement.FLOW : Arrangement.STACKED;
	}

	/** 段の区切りを保って、幅 side に収まるように行に分ける。 */
	private List<List<CheatSheetContent.Note>> flowLines(int side) {
		List<List<CheatSheetContent.Note>> lines = new ArrayList<>();
		for (List<CheatSheetContent.Note> row : content.rows) {
			List<CheatSheetContent.Note> line = new ArrayList<>();
			for (CheatSheetContent.Note note : row) {
				List<CheatSheetContent.Note> longer = new ArrayList<>(line);
				longer.add(note);
				if (!line.isEmpty() && rowWidth(longer) > side) {
					lines.add(line);
					longer = new ArrayList<>(List.of(note));
				}
				line = longer;
			}
			lines.add(line);
		}
		return lines;
	}

	// ---- 操作のページ: バーの横 ----

	private void addSideNotes(BarCorner corner) {
		PlaybackBar.Rect outer = bar.bar();
		if (arrangement == Arrangement.ALIGNED) {
			PlaybackBar.Rect buttons = bar.buttons().get(PlaybackBar.Button.FIRST);
			PlaybackBar.Rect chip = bar.chips().get(DisplayMode.values()[0]);
			int[] centers = {bar.row1().y() + bar.row1().h() / 2, bar.track().y() + bar.track().h() / 2,
					buttons.y() + buttons.h() / 2, chip.y() + chip.h() / 2, bar.hint().y() + bar.hint().h() / 2};
			for (int i = 0; i < content.rows.size(); i++) {
				sideLine(corner, content.rows.get(i), centers[i] - NOTE_H / 2);
			}
		} else {
			List<List<CheatSheetContent.Note>> lines = flowLines(sideWidth(corner));
			int y = corner.isBottom() ? outer.bottom() - lines.size() * FLOW_LINE : outer.y();
			for (List<CheatSheetContent.Note> line : lines) {
				sideLine(corner, line, y);
				y += FLOW_LINE;
			}
		}
	}

	private void sideLine(BarCorner corner, List<CheatSheetContent.Note> line, int y) {
		int x = corner.isRight() ? bar.bar().x() - SIDE_GAP - rowWidth(line) : bar.bar().right() + SIDE_GAP;
		for (CheatSheetContent.Note note : line) {
			note(note, x, y, noteWidth(note), NOTE_H, List.of(TextWrap.strip(note.label().getString())), false);
			x += noteWidth(note) + NOTE_GAP;
		}
	}

	/**
	 * 説明の 1 つ。minH = 1 行のときの高さ。labelLines が 2 行以上、または below のときは高さが増える
	 * （below = キーを文の下の行に置く）。キーの表示は、それだけを選べる（部分の決まっているもの）。
	 */
	private Part note(CheatSheetContent.Note note, int x, int y, int w, int minH, List<String> labelLines, boolean below) {
		CheatSheetContent.Topic topic = content.topic(note.topic());
		int textH = labelLines.size() * 10;
		int h = Math.max(minH, textH + minH - 10) + (below ? CAP_H + 2 : 0);
		int labelW = labelLines.stream().mapToInt(font::width).max().orElse(0);
		int capX = below ? x + NOTE_PAD : x + NOTE_PAD + labelW + CAP_GAP;
		int capY = below ? y + h - CAP_H - 1 : y + (h - CAP_H) / 2;

		// キーの当たり判定は、説明より先に足す（重なる所ではキーが勝つ）
		List<int[]> capBoxes = new ArrayList<>();
		for (int i = 0; i < note.caps().size(); i++) {
			CheatSheetContent.KeyCap cap = note.caps().get(i);
			if (i > 0 && note.joiner() != null) {
				capX += font.width(note.joiner()) + CAP_GAP;
			}
			int cw = capWidth(cap);
			capBoxes.add(new int[] {capX, capY, cw});
			if (cap.element() != null) {
				Part hit = add(new Part("kbd." + note.topic() + "." + cap.element(), cap.element(), Set.of(cap.element()),
						cap.text(), new Box(capX, capY, cw, CAP_H), () -> pick(cap.element()), (g, part) -> {
							if (part.outlined()) {
								g.outline(part.getX(), part.getY(), part.getWidth(), part.getHeight(), 0xFFFFFFFF);
							}
						}));
				hit.focusable = false;
			}
			capX += cw + CAP_GAP;
		}

		int textY = below ? y + 4 : y + (h - textH) / 2 + 1;
		int[] offsets = new int[capBoxes.size() * 2];
		for (int i = 0; i < capBoxes.size(); i++) {
			offsets[2 * i] = capBoxes.get(i)[0] - x;
			offsets[2 * i + 1] = capBoxes.get(i)[1] - y;
		}
		int textOffset = textY - y;
		return add(new Part("note." + note.topic(), note.topic(), topic.elements(), note.label(), new Box(x, y, w, h),
				() -> pick(note.topic()), (g, part) -> {
					boolean dim = dim(part.elements);
					highlight(g, part.box(), lit(part.elements), part.outlined());
					for (int i = 0; i < labelLines.size(); i++) {
						g.text(font, labelLines.get(i), part.getX() + NOTE_PAD, part.getY() + textOffset + i * 10,
								faded(TEXT, dim), true);
					}
					for (int i = 0; i < note.caps().size(); i++) {
						CheatSheetContent.KeyCap cap = note.caps().get(i);
						int cx = part.getX() + offsets[2 * i];
						int cy = part.getY() + offsets[2 * i + 1];
						if (i > 0 && note.joiner() != null) {
							g.text(font, note.joiner(), cx - CAP_GAP - font.width(note.joiner()), cy + 3, faded(TEXT, dim), true);
						}
						boolean hot = cap.element() != null && lit(Set.of(cap.element()));
						cap(g, cap, cx, cy, hot, selected != null && !hot);
					}
				}));
	}

	/** 光っている所の下地と縁。 */
	private static void highlight(GuiGraphicsExtractor g, Box box, boolean lit, boolean outlined) {
		if (lit) {
			g.fill(box.x(), box.y(), box.right(), box.bottom(), HIGHLIGHT_BG);
		}
		if (lit || outlined) {
			g.outline(box.x(), box.y(), box.w(), box.h(), lit ? HIGHLIGHT : HOVER);
		}
	}

	/** キーの表示。割り当てなしは橙。 */
	private void cap(GuiGraphicsExtractor g, CheatSheetContent.KeyCap cap, int x, int y, boolean hot, boolean dim) {
		int w = capWidth(cap);
		g.fill(x, y, x + w, y + CAP_H, hot ? HIGHLIGHT : faded(CAP_BG, dim));
		g.outline(x, y, w, CAP_H, hot ? HIGHLIGHT : faded(CAP_BORDER, dim));
		int color = hot ? 0xFF14171D : faded(cap.unbound() ? ConfigWidgets.WARN : 0xFFFFFFFF, dim);
		g.text(font, plain(cap.text()), x + (w - textWidth(cap.text()) + 1) / 2, y + 3, color, false);
	}

	// ---- 操作のページ: 縦の一覧 ----

	/**
	 * 狭い画面: 説明をバーの上（バーが上の隅なら下）の、画面の幅いっぱいの一覧にする。バーの段ごとに横に並べて折り返し
	 * （横に置くときと同じ順）、世界の表示とログの説明はその下の段にする。
	 */
	private void addList(BarCorner corner, int buttonY) {
		area = freeArea(corner, buttonY, 4, width - 8);
		List<List<CheatSheetContent.Note>> groups = new ArrayList<>(content.rows);
		groups.add(List.of(
				new CheatSheetContent.Note(DisplayMode.ORDER.id(), CheatSheetContent.text("order.note"), List.of(), null),
				new CheatSheetContent.Note(DisplayMode.SCHEDULE.id(),
						CheatSheetContent.text("schedule.note", Component.translatable("tickreel.overlay.schedule", 3)), List.of(),
						null),
				new CheatSheetContent.Note(CheatSheetContent.LOG, CheatSheetContent.text("log.note"), List.of(), null)));

		int inner = area.w() - 6;
		int y = 1;
		for (List<CheatSheetContent.Note> group : groups) {
			int x = 0;
			int lineH = 0;
			for (CheatSheetContent.Note note : group) {
				int capsW = note.caps().isEmpty() ? 0 : CAP_GAP + capsWidth(note.caps(), note.joiner());
				int w = Math.min(inner, noteWidth(note));
				boolean below = noteWidth(note) > inner && inner - capsW - 2 * NOTE_PAD < 120 && capsW > 0;
				List<String> lines = wrap(note.label(), w - 2 * NOTE_PAD - (below ? 0 : capsW));
				if (x > 0 && x + w > inner) {
					y += lineH + LIST_WRAP_GAP;
					x = 0;
					lineH = 0;
				}
				Part part = note(note, area.x() + 2 + x, area.y() + y, w, LIST_H, lines, below);
				scrolled(part, y);
				// キーの当たり判定も一緒に動かす
				for (Part other : parts) {
					if (other != part && other.name.startsWith("kbd." + note.topic() + ".") && !other.scrolls) {
						scrolled(other, other.getY() - area.y());
					}
				}
				x += w + NOTE_GAP;
				lineH = Math.max(lineH, part.getHeight());
			}
			y += lineH + LIST_GROUP_GAP;
		}
		contentHeight = y - LIST_GROUP_GAP + 1;
	}

	/** 操作のページを縦の一覧で出しているか。このときは下の出来事のログを描かない（{@link StepHud}）。 */
	boolean listShown() {
		return page == Page.CONTROLS && arrangement == Arrangement.STACKED;
	}

	/** バーと反対側の、詳しい説明の分を除いた範囲（x と幅は呼ぶ側が決める）。 */
	private Box freeArea(BarCorner corner, int buttonY, int x, int w) {
		int reserve = detailLines() * DET_LINE + 3;
		Box outer = barBox();
		int top = corner.isBottom() ? buttonY + BUTTON_H + 4 : outer.bottom() + reserve + 4;
		int bottom = corner.isBottom() ? outer.y() - reserve - 4 : buttonY - 4;
		return new Box(x, top, w, Math.max(NOTE_H + 4, bottom - top));
	}

	private void scrolled(Part part, int contentY) {
		part.scrolls = true;
		part.contentY = contentY;
	}

	// ---- 表示の意味のページ ----

	private void addCards(BarCorner corner, int buttonY) {
		DisplayMode[] modes = DisplayMode.values();
		Box free = freeArea(corner, buttonY, 4, width - 8);
		int gap = 8;
		int bigW = Math.min(CARD_MAX_W, (free.w() - 3 * gap) / 4);
		int bigH = 6 + CARD_ART + 4 + 13 + 10 * descLines(bigW - 12) + 4;
		if (bigW >= CARD_MIN_W && 2 * bigH + gap <= free.h()) {
			int gapY = Math.min(30, free.h() - 2 * bigH);
			int left = free.x() + (free.w() - 4 * bigW - 3 * gap) / 2;
			int top = free.y() + (free.h() - 2 * bigH - gapY) / 2;
			for (int i = 0; i < modes.length; i++) {
				card(modes[i], new Box(left + i % 4 * (bigW + gap), top + i / 4 * (bigH + gapY), bigW, bigH), true, false);
			}
			return;
		}
		area = free;
		int columns = free.w() >= 400 ? 2 : 1;
		int cardW = Math.min(300, (free.w() - (columns - 1) * 6 - 6) / columns);
		int textW = cardW - 8 - CheatSheetArt.width(SMALL_ART) - 6;
		boolean oneLine = Arrays.stream(modes).allMatch(mode -> 4 + CheatSheetArt.width(LINE_ART) + 6
				+ nameWidth(mode) + 8 + textWidth(content.topic(mode.id()).text()) + 4 <= cardW);
		int cardH = oneLine ? LINE_ART + 2 : Math.max(SMALL_ART + 2, 15 + 10 * descLines(textW));
		int rows = (modes.length + columns - 1) / columns;
		int offset = Math.max(0, (free.h() - rows * (cardH + 2)) / 2);
		contentHeight = offset + rows * (cardH + 2);
		int left = free.x() + (free.w() - columns * cardW - (columns - 1) * 6) / 2;
		for (int i = 0; i < modes.length; i++) {
			// 1 列では番号順に下へ、2 列では 1〜4 を左、5〜8 を右に
			int column = i / rows;
			int y = offset + i % rows * (cardH + 2);
			Part part = card(modes[i], new Box(left + column * (cardW + 6), free.y() + y, cardW, cardH), false, oneLine);
			scrolled(part, y);
		}
	}

	private int descLines(int width) {
		int lines = 1;
		for (DisplayMode mode : DisplayMode.values()) {
			lines = Math.max(lines, wrap(content.topic(mode.id()).text(), width).size());
		}
		return lines;
	}

	/** 番号の幅（番号を出すとき）と名前の幅。 */
	private int nameWidth(DisplayMode mode) {
		CheatSheetContent.KeyCap badge = badge(mode);
		return (badge == null ? 0 : capWidth(badge) + 4) + textWidth(content.topic(mode.id()).title());
	}

	/** 表示モードの番号。カーソルを出すキーが無いと数字では切り替えられないので、出さない（null）。 */
	private static CheatSheetContent.KeyCap badge(DisplayMode mode) {
		return StepKeys.cursorKey().isUnbound() ? null
				: new CheatSheetContent.KeyCap(null, Component.literal(Integer.toString(mode.number())), false);
	}

	/**
	 * 表示モードの 1 枚。big = 絵の下に名前と説明。小さい形は絵の右に置き、oneLine なら名前の横に説明を続ける。
	 */
	private Part card(DisplayMode mode, Box box, boolean big, boolean oneLine) {
		CheatSheetContent.Topic topic = content.topic(mode.id());
		CheatSheetContent.KeyCap badge = badge(mode);
		int artH = big ? CARD_ART : oneLine ? LINE_ART : SMALL_ART;
		int textX = big ? 8 : 4 + CheatSheetArt.width(artH) + 6;
		int nameW = nameWidth(mode);
		// カードの中の位置: 絵の左上、名前の段の上端、説明の左上
		int artX = big ? 8 : 4;
		int artY = big ? 6 : 1;
		int titleY = big ? 6 + CARD_ART + 4 : oneLine ? (box.h() - CAP_H) / 2 : 2;
		int descX = oneLine ? textX + nameW + 8 : textX;
		int descY = big ? titleY + 16 : oneLine ? titleY + 3 : titleY + 13;
		List<String> lines = wrap(topic.text(), box.w() - descX - (big ? 6 : 4));

		int widest = Math.max(textX + nameW, descX + lines.stream().mapToInt(font::width).max().orElse(0));
		if (widest > box.w() || descY + 10 * lines.size() - 1 > box.h() || oneLine && lines.size() > 1) {
			cardProblems.add(mode.id() + " does not fit in " + box.w() + "x" + box.h());
		}
		return add(new Part("card." + mode.id(), mode.id(), topic.elements(), topic.title(), box, () -> pick(mode.id()),
				(g, part) -> {
					boolean dim = dim(part.elements);
					highlight(g, part.box(), lit(part.elements), part.outlined());
					int x = part.getX();
					int y = part.getY();
					CheatSheetArt.draw(g, font, mode, x + artX, y + artY, artH, dim ? DIM_ALPHA : 255);
					int titleX = x + textX;
					if (badge != null) {
						cap(g, badge, titleX, y + titleY, false, dim);
						titleX += capWidth(badge) + 4;
					}
					g.text(font, plain(topic.title()), titleX, y + titleY + 3, faded(0xFFFFFFFF, dim), true);
					int lineY = y + descY;
					for (String line : lines) {
						g.text(font, line, x + descX, lineY, faded(MUTED, dim), false);
						lineY += 10;
					}
				}));
	}

	// ---- 世界の表示とログの説明 ----

	private void addTags() {
		orderTag = tag(DisplayMode.ORDER.id(), "order");
		scheduleTag = tag(DisplayMode.SCHEDULE.id(), "schedule");
		logTag = tag(CheatSheetContent.LOG, "log");
	}

	private Tag tag(String topicId, String name) {
		Tag tag = new Tag();
		CheatSheetContent.Topic topic = content.topic(topicId);
		tag.part = add(new Part("tag." + name, topicId, topic.elements(), topic.title(), new Box(0, 0, 10, CheatSheetTags.HEIGHT),
				() -> pick(topicId), (g, part) -> {
					boolean dim = dim(part.elements);
					g.fill(part.getX(), part.getY(), part.box().right(), part.box().bottom(),
							lit(part.elements) ? HIGHLIGHT_BG : faded(TAG_BG, dim));
					if (lit(part.elements) || part.outlined()) {
						g.outline(part.getX(), part.getY(), part.getWidth(), part.getHeight(),
								lit(part.elements) ? HIGHLIGHT : HOVER);
					}
					g.text(font, plain(tag.text), part.getX() + CheatSheetTags.PAD, part.getY() + 5, faded(TEXT, dim), false);
				}));
		tag.part.shown = false;
		return tag;
	}

	/** 説明の札の位置を、いま見えている世界の表示とログに合わせる。 */
	private void placeTags() {
		if (orderTag == null) {
			return;
		}
		List<Box> taken = new ArrayList<>();
		Box notes = null;
		for (Part part : parts) {
			if (part.name.startsWith("note.")) {
				notes = Box.union(notes, part.box());
			} else if (part.name.startsWith("tab.") || part.name.equals("keys") || part.name.equals("close")) {
				taken.add(part.box());
			}
		}
		Box outer = barBox();
		int reserve = detailLines() * DET_LINE + 6;
		boolean bottom = StepConfig.get().barCorner().isBottom();
		taken.add(new Box(outer.x(), bottom ? outer.y() - reserve : outer.y(), outer.w(), outer.h() + reserve));
		taken.add(notes);
		CheatSheetTags.Result result = CheatSheetTags.place(minecraft, font, width, height, taken,
				logPanel(StepHud.currentEvents(minecraft)), bottom);
		apply(orderTag, result.order());
		apply(scheduleTag, result.schedule());
		apply(logTag, result.log());
	}

	private static void apply(Tag tag, CheatSheetTags.Placement placement) {
		tag.text = placement.text();
		tag.target = placement.target();
		Box box = placement.box();
		tag.part.shown = box != null;
		if (box != null) {
			tag.part.setX(box.x());
			tag.part.setY(box.y());
			tag.part.setWidth(box.w());
		}
	}

	private Box logPanel(TickEventsPayload events) {
		if (events == null) {
			return null;
		}
		TickLog.Rect r = StepHud.logLayout(font, width, height, events).panel();
		return new Box(r.x(), r.y(), r.w(), r.h());
	}

	// ---- 入力 ----

	private int maxScroll() {
		return area == null ? 0 : Math.max(0, contentHeight - area.h());
	}

	private void position() {
		// 下の隅では、一覧の下端を今の詳しい説明の行数に合わせる（上端は動かさないので、中身の位置は変わらない）。
		// 上の隅は詳しい説明が一覧の上に出る。縦の一覧は高さが足りないので上端を今の行数に合わせ、
		// 表示の意味のページはいちばん長い説明の分を空けたままにする
		if (area != null && StepConfig.get().barCorner().isBottom()) {
			int bottom = barBox().y() - detail(content.topic(selected)).size() * DET_LINE - 3 - 4;
			area = new Box(area.x(), area.y(), area.w(), Math.max(NOTE_H + 4, bottom - area.y()));
		} else if (area != null && listShown()) {
			int top = barBox().bottom() + detail(content.topic(selected)).size() * DET_LINE + 3 + 4;
			// 下の帯のボタンの上まで
			int bottom = height - EDGE - BUTTON_H - 4;
			area = new Box(area.x(), top, area.w(), Math.max(NOTE_H + 4, bottom - top));
		}
		scroll = Math.max(0, Math.min(scroll, maxScroll()));
		for (Part part : parts) {
			if (part.scrolls) {
				part.setY(area.y() - scroll + part.contentY);
			}
		}
	}

	private void scrollTo(int value) {
		scroll = value;
		position();
	}

	@Override
	public boolean mouseScrolled(double x, double y, double scrollX, double scrollY) {
		if (maxScroll() > 0) {
			scrollTo(scroll - (int) Math.round(scrollY * SCROLL_STEP));
			return true;
		}
		return super.mouseScrolled(x, y, scrollX, scrollY);
	}

	/** フォーカスが移った先が、スクロールの外にあれば見える所まで送る。 */
	@Override
	public void setFocused(GuiEventListener focused) {
		super.setFocused(focused);
		if (focused instanceof Part part && part.scrolls) {
			reveal(part);
		}
	}

	private void reveal(Part part) {
		if (part.contentY < scroll) {
			scrollTo(part.contentY - 2);
		} else if (part.contentY + part.getHeight() > scroll + area.h()) {
			scrollTo(part.contentY + part.getHeight() - area.h() + 2);
		}
	}

	/** スクロールの範囲からはみ出した（見えていない）部分は押せない。 */
	@Override
	public Optional<GuiEventListener> getChildAt(double x, double y) {
		for (GuiEventListener child : children()) {
			if (child instanceof Part part && (!part.shown || part.scrolls && !area.contains(x, y))) {
				continue;
			}
			if (child.isMouseOver(x, y)) {
				return Optional.of(child);
			}
		}
		return Optional.empty();
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		// 開くキーをもう一度押すと閉じる（押しっぱなしのキーリピートでは閉じない）
		if (StepKeys.openHelpKey().matches(event)) {
			if (!event.repeat()) {
				StepKeys.helpClosedByKey();
				onClose();
			}
			return true;
		}
		return super.keyPressed(event);
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		// 開くキーがマウスのボタンのとき。左ボタンは画面の操作に使う
		if (!event.isLeftMouse() && StepKeys.openHelpKey().matchesMouse(event)) {
			onClose();
			return true;
		}
		boolean handled = super.mouseClicked(event, doubleClick);
		if (handled) {
			// 押した所に縁を残さない（縁はキーボードで選ぶときの目印）
			setFocused(null);
			setDragging(false);
		} else if (event.isLeftMouse()) {
			// 何もない所: 選ぶのをやめる
			selected = null;
		}
		return handled;
	}

	// ---- 描画 ----

	/** 操作のページは世界をぼかさず少し暗くするだけ。表示の意味のページはぼかして暗くする。 */
	@Override
	public void extractBackground(GuiGraphicsExtractor g) {
		if (page == Page.OVERLAYS) {
			extractBlurredBackground(g);
			g.fill(0, 0, width, height, 0xC40B0E13);
		} else {
			g.fill(0, 0, width, height, 0x47000000);
		}
	}

	/** 停止中で記録が届いていれば、いまの状態。そうでなければ見本。 */
	private boolean live() {
		return minecraft.level != null && minecraft.level.tickRateManager().isFrozen() && StepClientState.status() != null;
	}

	private PlaybackBar.State state() {
		if (live()) {
			StatusPayload status = StepClientState.status();
			return PlaybackBar.State.of(status);
		}
		return new PlaybackBar.State(140, 1, 180, PlaybackClock.Mode.STOPPED, PlaybackClock.DEFAULT_SPEED_INDEX, false);
	}

	private static TrackPayload sampleDots() {
		long[] ticks = {12, 14, 16, 40, 42, 70, 96, 98, 100, 128, 140, 152};
		int[] marks = new int[ticks.length];
		Arrays.fill(marks, TrackMarks.CHANGE);
		marks[5] = TrackMarks.RANDOM;
		marks[9] = TrackMarks.BUD;
		return new TrackPayload(ticks, marks);
	}

	private static PlaybackBar.Interaction interaction() {
		return PlaybackBar.Interaction.idle(PlaybackBarScreen.keyName());
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor g) {
		position();
		placeTags();
		if (page == Page.CONTROLS) {
			drawPanel(g);
		}
		drawBar(g);
		drawLines(g);
		for (Part part : parts) {
			if (!part.scrolls && part.shown) {
				part.extractRenderState(g);
			}
		}
		if (area != null) {
			g.enableScissor(area.x(), area.y(), area.right(), area.bottom());
			for (Part part : parts) {
				if (part.scrolls) {
					part.extractRenderState(g);
				}
			}
			g.disableScissor();
			if (maxScroll() > 0) {
				int trackX = area.right() - 3;
				g.fill(trackX, area.y(), trackX + 2, area.bottom(), 0x40FFFFFF);
				int thumbH = Math.max(12, area.h() * area.h() / contentHeight);
				int thumbY = area.y() + (area.h() - thumbH) * scroll / maxScroll();
				g.fill(trackX, thumbY, trackX + 2, thumbY + thumbH, 0xC0FFFFFF);
			}
		}
		if (page == Page.CONTROLS && !listShown() && lit(Set.of(CheatSheetContent.LOG))) {
			Box log = logPanel(StepHud.currentEvents(minecraft));
			if (log != null) {
				g.outline(log.x() - 1, log.y() - 1, log.w() + 2, log.h() + 2, HIGHLIGHT);
			}
		}
		drawDetail(g);
	}

	/** 説明の下地。横に置くときは端に向かって濃くなる帯、縦の一覧は板。 */
	private void drawPanel(GuiGraphicsExtractor g) {
		if (arrangement == Arrangement.STACKED) {
			// 板は中身の高さまで（高い画面で空の板が世界を隠さないように）
			int h = Math.min(area.h(), contentHeight);
			g.fill(area.x(), area.y(), area.right(), area.y() + h, PANEL);
			g.outline(area.x() - 1, area.y() - 1, area.w() + 2, h + 2, BUTTON_BORDER);
			return;
		}
		Box notes = barBox();
		for (Part part : parts) {
			if (part.name.startsWith("note.")) {
				notes = Box.union(notes, part.box());
			}
		}
		boolean right = StepConfig.get().barCorner().isRight();
		int top = Math.max(0, notes.y() - 8);
		int bottom = Math.min(height, notes.bottom() + 6);
		int solid = right ? notes.x() : notes.right();
		g.fill(right ? solid : 0, top, right ? width : solid, bottom, PANEL);
		int fade = 64;
		for (int i = 0; i < fade; i += 4) {
			int alpha = (PANEL >>> 24) * (fade - i) / (fade + 4);
			int color = (alpha << 24) | (PANEL & 0xFFFFFF);
			if (right) {
				g.fill(solid - i - 4, top, solid - i, bottom, color);
			} else {
				g.fill(solid + i, top, solid + i + 4, bottom, color);
			}
		}
	}

	/** バーは HUD と同じ配置と描画。選んでいるときは全体を暗くして、光る部分だけ描き直す。 */
	private void drawBar(GuiGraphicsExtractor g) {
		PlaybackBar.State state = state();
		PlaybackBar.Interaction ix = interaction();
		TrackPayload track = live() ? StepClientState.track() : sampleDots();
		g.pose().pushMatrix();
		g.pose().translate(0, barDy);
		PlaybackBar.drawBar(g, font, bar, state, ix, track, StepConfig.get()::modeOn);
		CheatSheetContent.Topic topic = content.topic(selected);
		if (topic != null) {
			PlaybackBar.Rect outer = bar.bar();
			g.fill(outer.x() + 1, outer.y() + 1, outer.right() - 1, outer.bottom() - 1, BAR_VEIL);
			for (String element : topic.elements()) {
				drawHot(g, element, state, ix, track);
			}
		}
		g.pose().popMatrix();
	}

	private void drawHot(GuiGraphicsExtractor g, String element, PlaybackBar.State state, PlaybackBar.Interaction ix,
			TrackPayload track) {
		for (Map.Entry<PlaybackBar.Button, PlaybackBar.Rect> e : bar.buttons().entrySet()) {
			if (CheatSheetContent.element(e.getKey()).equals(element)) {
				PlaybackBar.Rect r = e.getValue();
				g.fill(r.x(), r.y(), r.right(), r.bottom(), HIGHLIGHT_BG);
				PlaybackBar.drawStateButton(g, font, e.getKey(), r, state);
				g.outline(r.x() - 1, r.y() - 1, r.w() + 2, r.h() + 2, HIGHLIGHT);
			}
		}
		for (Map.Entry<DisplayMode, PlaybackBar.Rect> e : bar.chips().entrySet()) {
			if (e.getKey().id().equals(element)) {
				PlaybackBar.Rect r = e.getValue();
				g.fill(r.x(), r.y(), r.right(), r.bottom(), HIGHLIGHT_BG);
				PlaybackBar.drawChip(g, font, e.getKey(), r, StepConfig.get().modeOn(e.getKey()));
				g.outline(r.x() - 1, r.y() - 1, r.w() + 2, r.h() + 2, HIGHLIGHT);
			}
		}
		if (element.equals(CheatSheetContent.TRACK)) {
			PlaybackBar.Rect r = bar.track();
			PlaybackBar.drawTrack(g, r, state, ix, state.oldest(), PlaybackBarMath.viewEnd(state.oldest(), state.tip()),
					track);
			g.outline(r.x() - 3, r.y() - 3, r.w() + 6, r.h() + 6, HIGHLIGHT);
		}
		if (element.equals(CheatSheetContent.CURSOR)) {
			PlaybackBar.Rect r = PlaybackBar.hintRect(font, bar, ix);
			g.fill(r.x() - 2, r.y(), r.right() + 1, r.bottom(), HIGHLIGHT_BG);
			PlaybackBar.drawHint(g, font, bar, ix);
			g.outline(r.x() - 3, r.y() - 1, r.w() + 5, r.h() + 2, HIGHLIGHT);
		}
	}

	/** 世界の表示の札から対象への線。 */
	private void drawLines(GuiGraphicsExtractor g) {
		for (Tag tag : new Tag[] {orderTag, scheduleTag}) {
			if (tag == null || !tag.part.shown || tag.target == null) {
				continue;
			}
			Box box = tag.part.box();
			int tx = tag.target[0];
			int ty = tag.target[1];
			int x = tx > box.right() ? box.right() : tx < box.x() ? box.x() : box.x() + box.w() / 2;
			int y = x == box.right() || x == box.x() ? box.y() + box.h() / 2 : ty > box.y() ? box.bottom() : box.y();
			// 対象の文字にかからないように、少し手前で止める
			double length = Math.max(1, Math.hypot(tx - x, ty - y));
			double stop = Math.max(0, length - 8) / length;
			CheatSheetArt.line(g, x, y, x + (int) Math.round((tx - x) * stop), y + (int) Math.round((ty - y) * stop), 1,
					faded(0xFFFFFFFF, dim(tag.part.elements)));
		}
	}

	// ---- 詳しい説明 ----

	/** 詳しい説明の 1 行分: 文字と、そのあとに並べるキー。 */
	private record DetailLine(Component text, List<CheatSheetContent.KeyCap> caps) {
	}

	private List<DetailLine> detail(CheatSheetContent.Topic topic) {
		// 縦の一覧のときは下のログを描かないので、画面の幅まで使って行数を減らす
		int max = (listShown() ? width - 8 : bar.bar().w()) - 6;
		List<DetailLine> lines = new ArrayList<>();
		if (topic == null) {
			for (String line : wrap(CheatSheetContent.text("prompt"), max)) {
				lines.add(new DetailLine(Component.literal(line).withColor(MUTED & 0xFFFFFF), List.of()));
			}
			return lines;
		}
		MutableComponent title = plain(topic.title()).copy().withStyle(s -> s.withBold(true).withColor(HIGHLIGHT & 0xFFFFFF));
		int capsW = topic.caps().isEmpty() ? 0 : 2 * CAP_GAP + capsWidth(topic.caps(), null);
		if (topic.text() == null) {
			lines.add(new DetailLine(title, topic.caps()));
			return lines;
		}
		MutableComponent whole = title.copy().append(Component.literal("  ")
				.append(plain(topic.text())).withStyle(s -> s.withBold(false).withColor(TEXT & 0xFFFFFF)));
		if (font.width(whole) + capsW <= max) {
			lines.add(new DetailLine(whole, topic.caps()));
			return lines;
		}
		lines.add(new DetailLine(title, topic.caps()));
		for (String line : wrap(topic.text(), max)) {
			lines.add(new DetailLine(Component.literal(line), List.of()));
		}
		return lines;
	}

	/** どの項目を選んでも足りる行数（選ぶたびに並びが動かないように、この分を空けておく）。 */
	private int detailLines() {
		int max = detail(null).size();
		for (CheatSheetContent.Topic topic : content.topics()) {
			max = Math.max(max, detail(topic).size());
		}
		return max;
	}

	private int detailWidth(DetailLine line) {
		return font.width(line.text()) + (line.caps().isEmpty() ? 0 : 2 * CAP_GAP + capsWidth(line.caps(), null));
	}

	private void drawDetail(GuiGraphicsExtractor g) {
		List<DetailLine> lines = detail(content.topic(selected));
		BarCorner corner = StepConfig.get().barCorner();
		Box outer = barBox();
		int y = corner.isBottom() ? outer.y() - 3 - lines.size() * DET_LINE : outer.bottom() + 3;
		Box whole = null;
		StringBuilder text = new StringBuilder();
		// 下地は行ごとに段差が出ないように、いちばん長い行の幅で 1 枚にする
		int widest = lines.stream().mapToInt(this::detailWidth).max().orElse(0);
		int left = corner.isRight() ? outer.right() - 6 - widest : outer.x();
		g.fill(left, y, left + widest + 6, y + lines.size() * DET_LINE, TAG_BG);
		for (DetailLine line : lines) {
			int w = detailWidth(line);
			int x = corner.isRight() ? outer.right() - 3 - w : outer.x() + 3;
			g.text(font, line.text(), x, y + 3, TEXT, false);
			int capX = x + font.width(line.text()) + 2 * CAP_GAP;
			text.append(line.text().getString());
			for (CheatSheetContent.KeyCap cap : line.caps()) {
				cap(g, cap, capX, y + 1, false, false);
				capX += capWidth(cap) + CAP_GAP;
				text.append(" [").append(cap.text().getString()).append(']');
			}
			text.append('\n');
			whole = Box.union(whole, new Box(x - 3, y, w + 6, DET_LINE));
			y += DET_LINE;
		}
		detailBox = whole;
		detailText = text.toString();
	}

	// ---- gametest 用（CheatSheetProbe が読む） ----

	int page() {
		return page == Page.CONTROLS ? 1 : 2;
	}

	String arrangement() {
		return arrangement.name().toLowerCase(java.util.Locale.ROOT);
	}

	String selected() {
		return selected;
	}

	/** 名前を付けた矩形（画面の座標。スクロールする中身はいまの位置）。出していない札は入らない。 */
	Map<String, int[]> boxes() {
		Map<String, int[]> result = new LinkedHashMap<>();
		for (Part part : parts) {
			if (part.shown) {
				result.put(part.name, new int[] {part.getX(), part.getY(), part.getWidth(), part.getHeight()});
			}
		}
		Box outer = barBox();
		result.put("bar", new int[] {outer.x(), outer.y(), outer.w(), outer.h()});
		if (detailBox != null) {
			result.put("detail", new int[] {detailBox.x(), detailBox.y(), detailBox.w(), detailBox.h()});
		}
		Box log = listShown() ? null : logPanel(StepHud.currentEvents(minecraft));
		if (log != null) {
			result.put("log", new int[] {log.x(), log.y(), log.w(), log.h()});
		}
		return result;
	}

	/** スクロールする中身の名前。 */
	Set<String> scrolledNames() {
		Set<String> names = new LinkedHashSet<>();
		parts.stream().filter(p -> p.scrolls).forEach(p -> names.add(p.name));
		return names;
	}

	/** スクロールする範囲（x, y, 幅, 高さ, スクロールできる量）。無ければすべて 0。 */
	int[] scrollArea() {
		return area == null ? new int[5] : new int[] {area.x(), area.y(), area.w(), area.h(), maxScroll()};
	}

	/** 光っている部品の名前。 */
	Set<String> litNames() {
		Set<String> names = new LinkedHashSet<>();
		for (Part part : parts) {
			if (part.topic != null && lit(part.elements)) {
				names.add(part.name);
			}
		}
		return names;
	}

	/** 説明とチートシートのボタンに出しているキー（部分 → 表示）。 */
	Map<String, String> keyTexts() {
		Map<String, String> result = new LinkedHashMap<>();
		content.rows.forEach(row -> row.forEach(note -> note.caps().forEach(cap -> {
			if (cap.element() != null) {
				result.put(cap.element(), cap.text().getString());
			}
		})));
		result.put("help", content.topic("help").caps().get(0).text().getString());
		return result;
	}

	String detailText() {
		return detailText;
	}

	/** 線でつないでいる札の名前。 */
	Set<String> linedTags() {
		Set<String> names = new LinkedHashSet<>();
		for (Tag tag : new Tag[] {orderTag, scheduleTag}) {
			if (tag != null && tag.part.shown && tag.target != null) {
				names.add(tag.part.name);
			}
		}
		return names;
	}

	/** 文字がはみ出しているカード。 */
	List<String> cardProblems() {
		return cardProblems;
	}
}
