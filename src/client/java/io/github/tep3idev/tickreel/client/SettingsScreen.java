package io.github.tep3idev.tickreel.client;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;
import java.util.function.IntPredicate;

import com.mojang.blaze3d.platform.InputConstants;

import net.minecraft.client.KeyMapping;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

import io.github.tep3idev.tickreel.BarCorner;
import io.github.tep3idev.tickreel.CursorMode;
import io.github.tep3idev.tickreel.DisplayMode;
import io.github.tep3idev.tickreel.PlaybackBarMath;
import io.github.tep3idev.tickreel.SettingsMath;
import io.github.tep3idev.tickreel.SettingsMath.Field;
import io.github.tep3idev.tickreel.SettingsMath.Server;
import io.github.tep3idev.tickreel.StepConfig;
import io.github.tep3idev.tickreel.StepMath;

/**
 * 設定画面。再生バーの ⚙ ボタンとキーボードのボタン（Alt 中に押せる）、Mod Menu の設定ボタンから開く。
 * 上に題名と要約、左にタブ（記録 / 表示 / キー操作。狭い画面では板の上に横並び）、中央に選んだタブの中身（縦にスクロールできる）、
 * 下に「初期値に戻す」（開いているタブの分だけ）と「完了」。
 * <ul>
 * <li>記録（サーバー側の 3 つ: 範囲の半径・記録の長さ・メモリの上限）: 入力欄で編集し、「完了」で確定する（入力のたびには送らない。Esc で取り消し）。
 * ワールドに入っているときは {@code /treel config ...} をコマンドとして送る（権限・処理・範囲の丸めは同じ。権限が無ければコマンドの失敗がそのまま出る）。
 * 入っていないとき（タイトル画面から Mod Menu で開いたとき）は {@link StepConfig} を直接書く（次にワールドに入ったときに効く）。</li>
 * <li>表示（クライアント側: バーの位置・バーを小さくする・1 tick 内ログを出すか・カーソル操作の仕方・表示モードの on / off）: 押した時点で
 * {@link StepConfig} に書く（バーのボタンを押したときと同じ。画面の後ろの HUD にすぐ反映される）。</li>
 * <li>キー操作: 変え方は標準のキー割り当てと同じ（ボタンを押してから、次に押したキーかマウスのボタンを割り当てる。待っている間の Esc は割り当てなし）。
 * 保存先も同じ（options.txt）。重なりは赤で示して相手の名前を出す。Shift や数字との組み合わせは固定で、説明だけ出す。</li>
 * </ul>
 * 入力の丸め・範囲・送るコマンドの組み立ては main 側の {@link SettingsMath}（JUnit で確かめている）。ゲームは止めない（isPauseScreen = false）。
 */
public final class SettingsScreen extends Screen {
	private static final int PAD = 8;
	private static final int HEADER_HEIGHT = 28;
	private static final int FOOTER_HEIGHT = 28;
	/** タブを縦に並べるときの幅。 */
	private static final int TABS_WIDTH = 72;
	/** 画面がこれ以上の幅なら、タブを左に縦に並べる。 */
	private static final int SIDE_TABS_WIDTH = 380;
	/** 板の幅の上限（広い画面で、名前とスイッチが離れすぎないように。右側にはゲーム画面の表示が見える）。 */
	private static final int PANEL_MAX_WIDTH = 360;
	/** 板と中身の間の余白。 */
	private static final int PANEL_PAD = 4;
	/** 中身の右端にスクロールバーを置くための余白。 */
	private static final int SCROLLBAR_ROOM = 6;
	/** ホイール 1 目盛りで動く量。 */
	private static final int SCROLL_STEP = 18;
	/** 数値の欄の幅（5 桁が欠けずに入る）。 */
	private static final int BOX_W = 48;
	private static final int H = ConfigWidgets.HEIGHT;
	private static final int GAP = ConfigWidgets.GAP;
	private static final String KEY_PREFIX = "key.tickreel.";

	enum Tab {
		RECORD("record"),
		VIEW("view"),
		KEYS("keys");

		private final String id;

		Tab(String id) {
			this.id = id;
		}

		Component label() {
			return Component.translatable("tickreel.settings.tab." + id);
		}
	}

	/** 画面を開き直しても、最後に選んだタブから始める。 */
	private static Tab lastTab = Tab.RECORD;

	private final Screen parent;
	private Tab tab;
	/** 記録の 3 つの欄の文字（タブを移っても打ちかけの値を残す。「完了」で確定）。 */
	private final Map<Field, String> values = new EnumMap<>(Field.class);
	/** キーの入力待ちの操作（無ければ null）。 */
	private KeyMapping capturing;
	/** クリックやキーの処理が終わったあとにフォーカスを移す先（処理の中で移すと、押したボタンに戻されるため）。 */
	private GuiEventListener focusAfterInput;
	private boolean focusTabAfterBuild;
	/** スクロール位置（部品を組み立て直しても保つ）。 */
	private int scroll;
	private Panel panel;
	/** 名前 → 部品（gametest 用。タブ・下のボタンと、開いているタブの中身）。 */
	private final Map<String, AbstractWidget> parts = new LinkedHashMap<>();
	/** 重なっている相手の名前（開いているキー操作のタブの分）。 */
	private final Map<String, String> conflicts = new LinkedHashMap<>();

	/** parent = 閉じたときに戻る画面（バーの ⚙ からは null = ゲームに戻る。Mod Menu からは Mod Menu の画面）。 */
	public SettingsScreen(Screen parent) {
		this(parent, lastTab);
	}

	/** tab を開いた状態で出す。 */
	SettingsScreen(Screen parent, Tab tab) {
		super(Component.translatable("tickreel.settings.title"));
		this.parent = parent;
		this.tab = tab;
		Server now = Server.of(StepConfig.get());
		for (Field field : Field.values()) {
			values.put(field, Integer.toString(now.get(field)));
		}
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}

	@Override
	public void onClose() {
		capturing = null;
		minecraft.gui.setScreen(parent);
	}

	@Override
	public void removed() {
		capturing = null;
	}

	// ---- スクロールする板 ----

	/** 板の中に置く部品。relY は中身の上端からの位置。active は enabled が決める。 */
	private record Placed(AbstractWidget widget, int relX, int relY, BooleanSupplier enabled) {
	}

	private interface Painter {
		void paint(GuiGraphicsExtractor g, int x, int y);
	}

	private record Painted(int relY, Painter painter) {
	}

	/** 板（外枠）と、その中の縦にスクロールする中身。 */
	private final class Panel {
		/** 板の矩形。 */
		final int panelX;
		final int panelY;
		final int panelW;
		final int panelH;
		/** 中身の矩形（板の内側）。 */
		final int x;
		final int y;
		final int w;
		final int h;
		/** 部品を置ける幅（スクロールバーの分を除く）。 */
		final int innerW;
		int contentHeight;
		/** 中身を組み立てるときの縦の位置。 */
		int cursor;
		final List<Placed> placed = new ArrayList<>();
		final List<Painted> painted = new ArrayList<>();

		Panel(int panelX, int panelY, int panelW, int panelH) {
			this.panelX = panelX;
			this.panelY = panelY;
			this.panelW = panelW;
			this.panelH = panelH;
			this.x = panelX + PANEL_PAD;
			this.y = panelY + PANEL_PAD;
			this.w = panelW - PANEL_PAD * 2;
			this.h = panelH - PANEL_PAD * 2;
			this.innerW = w - SCROLLBAR_ROOM;
		}

		int maxScroll() {
			return Math.max(0, contentHeight - h);
		}

		void scrollTo(int value) {
			scroll = Math.max(0, Math.min(value, maxScroll()));
			position();
		}

		/** 部品の位置と押せるかどうかを、いまのスクロールと状態に合わせる。 */
		void position() {
			for (Placed p : placed) {
				p.widget.setX(x + p.relX);
				p.widget.setY(y - scroll + p.relY);
				if (p.enabled != null) {
					p.widget.active = p.enabled.getAsBoolean();
				}
			}
		}

		boolean contains(double mx, double my) {
			return mx >= x && mx < x + w && my >= y && my < y + h;
		}

		/** 部品がフォーカスされたとき、見える位置までスクロールする。 */
		void reveal(GuiEventListener widget) {
			for (Placed p : placed) {
				if (p.widget == widget) {
					int top = p.relY;
					int bottom = p.relY + p.widget.getHeight();
					if (top < scroll) {
						scrollTo(top - 4);
					} else if (bottom > scroll + h) {
						scrollTo(bottom - h + 4);
					}
					return;
				}
			}
		}

		<T extends AbstractWidget> T place(String name, T widget, int relX, int relY, BooleanSupplier enabled) {
			addWidget(widget);
			placed.add(new Placed(widget, relX, relY, enabled));
			parts.put(name, widget);
			return widget;
		}

		void paintAt(int relY, Painter painter) {
			painted.add(new Painted(relY, painter));
		}

		/** 小見出し（先頭以外は上を少しあける）。 */
		void heading(Component text) {
			int top = cursor + (cursor == 0 ? 0 : GAP);
			paintAt(top, (g, px, py) -> UiText.draw(g, font, text, px, py, ConfigWidgets.ACCENT, false));
			cursor = top + UiText.lineHeight() + 2;
		}

		/** 灰色の説明文（段落）。 */
		void hint(Component text) {
			hint(text, ConfigWidgets.MUTED);
		}

		void hint(Component text, int color) {
			List<FormattedCharSequence> lines = UiText.wrap(font, text, innerW);
			int top = cursor;
			paintAt(top, (g, px, py) -> UiText.drawLines(g, font, lines, px, py, color));
			cursor = top + lines.size() * UiText.lineHeight() + 2;
		}

		/** 左に名前、右端にスイッチの 1 行。 */
		void toggleLine(String name, Component label, BooleanSupplier state, Runnable toggle) {
			int top = cursor;
			paintAt(top, (g, px, py) -> UiText.draw(g, font, label, px, py + UiText.centerTop(H), ConfigWidgets.TEXT,
					false));
			place(name, new ConfigWidgets.Switch(label, state, toggle), innerW - ConfigWidgets.Switch.WIDTH, top, null);
			cursor = top + H + 2;
		}

		/**
		 * 選択肢を、名前が収まる最大の列数で並べる（収まらなければ縦に）。段ごとの数がそろう列の数だけにする
		 * （4 択は 1 行か 2 x 2。3 + 1 にしない）。
		 */
		void choiceRow(List<String> names, List<Component> labels, IntPredicate isSelected, IntConsumer pick) {
			int n = labels.size();
			int widest = 0;
			for (Component label : labels) {
				widest = Math.max(widest, UiText.width(font, label));
			}
			int columns = n;
			while (columns > 1 && (n % columns != 0 || (innerW - GAP * (columns - 1)) / columns < widest + 12)) {
				columns--;
			}
			for (int i = 0; i < n; i++) {
				final int choice = i;
				int column = i % columns;
				place(names.get(i), new ConfigWidgets.Choice(rowWidth(innerW, columns, column), labels.get(i),
						() -> isSelected.test(choice), () -> pick.accept(choice)), rowX(innerW, columns, column),
						cursor + (i / columns) * (H + GAP), null);
			}
			cursor += ((n + columns - 1) / columns) * (H + GAP);
		}
	}

	/** 幅 total の行を columns 等分したときの、index 番目の部品の幅（余りは左の部品から 1px ずつ足して行いっぱいにする）。 */
	private static int rowWidth(int total, int columns, int index) {
		int usable = total - GAP * (columns - 1);
		return usable / columns + (index < usable % columns ? 1 : 0);
	}

	private static int rowX(int total, int columns, int index) {
		int x = 0;
		for (int i = 0; i < index; i++) {
			x += rowWidth(total, columns, i) + GAP;
		}
		return x;
	}

	// ---- 組み立て ----

	@Override
	protected void init() {
		parts.clear();
		conflicts.clear();
		capturing = null;
		focusAfterInput = null;
		boolean tabsLeft = width >= SIDE_TABS_WIDTH;
		int panelX = tabsLeft ? PAD + TABS_WIDTH + GAP : PAD;
		int panelY = HEADER_HEIGHT + GAP + (tabsLeft ? 0 : H + GAP);
		int panelW = Math.min(PANEL_MAX_WIDTH, width - PAD - panelX);
		int panelH = Math.max(40, height - FOOTER_HEIGHT - GAP - panelY);
		panel = new Panel(panelX, panelY, panelW, panelH);
		GuiEventListener currentTab = addTabs(tabsLeft, panelW);
		switch (tab) {
			case RECORD -> buildRecord(panel);
			case VIEW -> buildView(panel);
			case KEYS -> buildKeys(panel);
		}
		addFooter();
		panel.contentHeight = panel.cursor + 4;
		panel.scrollTo(scroll);
		if (focusTabAfterBuild) {
			focusTabAfterBuild = false;
			setFocused(currentTab);
		}
	}

	/** タブを並べて、選んでいるタブのボタンを返す。 */
	private GuiEventListener addTabs(boolean tabsLeft, int rowW) {
		GuiEventListener current = null;
		Tab[] tabs = Tab.values();
		for (int i = 0; i < tabs.length; i++) {
			Tab t = tabs[i];
			ConfigWidgets.TabButton button = new ConfigWidgets.TabButton(
					tabsLeft ? TABS_WIDTH : rowWidth(rowW, tabs.length, i), t.label(), !tabsLeft, () -> tab == t,
					() -> selectTab(t));
			button.setX(tabsLeft ? PAD : PAD + rowX(rowW, tabs.length, i));
			button.setY(HEADER_HEIGHT + GAP + (tabsLeft ? i * (H + GAP) : 0));
			addRenderableWidget(button);
			parts.put("TAB_" + t.name(), button);
			if (t == tab) {
				current = button;
			}
		}
		return current;
	}

	private void selectTab(Tab next) {
		lastTab = next;
		if (next == tab) {
			return;
		}
		tab = next;
		scroll = 0;
		focusTabAfterBuild = true;
		rebuildWidgets();
	}

	/** 下の帯: 左に「初期値に戻す」（開いているタブの分）、右に「完了」。 */
	private void addFooter() {
		int y = height - FOOTER_HEIGHT + (FOOTER_HEIGHT - H) / 2;
		Component reset = Component.translatable("tickreel.settings.reset");
		Component done = Component.translatable("gui.done");
		// 2 つのボタンは同じ幅にする
		int buttonW = Math.max(64, Math.max(UiText.width(font, reset), UiText.width(font, done)) + 20);
		ConfigWidgets.Choice resetButton = new ConfigWidgets.Choice(buttonW, reset, () -> false, this::resetTab);
		resetButton.setX(PAD);
		resetButton.setY(y);
		addRenderableWidget(resetButton);
		parts.put("RESET", resetButton);
		ConfigWidgets.Choice doneButton = new ConfigWidgets.Choice(buttonW, done, () -> false, this::done);
		doneButton.setX(width - PAD - buttonW);
		doneButton.setY(y);
		addRenderableWidget(doneButton);
		parts.put("DONE", doneButton);
	}

	/** 「初期値に戻す」。記録は欄に初期値を入れるだけ（確定は「完了」）。ほかはすぐ反映する。 */
	private void resetTab() {
		switch (tab) {
			case RECORD -> {
				values.put(Field.RADIUS, Integer.toString(StepMath.DEFAULT_RADIUS));
				values.put(Field.HISTORY, Integer.toString(StepMath.DEFAULT_HISTORY));
				values.put(Field.MEMORY, Integer.toString(StepMath.DEFAULT_MEMORY_MB));
			}
			case VIEW -> {
				StepConfig config = StepConfig.get();
				config.setBarCorner(BarCorner.DEFAULT);
				config.setCompactBar(false);
				config.setLogFolded(false);
				config.setCursorMode(CursorMode.DEFAULT);
				for (DisplayMode mode : DisplayMode.values()) {
					config.setMode(mode, mode.defaultOn());
				}
			}
			case KEYS -> {
				for (KeyMapping mapping : StepKeys.own()) {
					mapping.setKey(mapping.getDefaultKey());
				}
				saveKeys();
			}
		}
		scroll = 0;
		rebuildWidgets();
	}

	// ---- タブ: 記録 ----

	/** 範囲の表示（「1〜32」）。 */
	private static Component rangeText(Field field) {
		return Component.translatable("tickreel.settings.range", field.min(), field.max());
	}

	/** 1 項目 = 名前・範囲・入力欄の行と、その下の説明。 */
	private void buildRecord(Panel p) {
		for (Field field : Field.values()) {
			Component label = Component.translatable("tickreel.settings." + field.command());
			Component range = rangeText(field);
			int top = p.cursor;
			int rangeX = p.innerW - BOX_W - GAP - UiText.width(font, range);
			p.paintAt(top, (g, px, py) -> {
				int ty = py + UiText.centerTop(H);
				UiText.draw(g, font, label, px, ty, ConfigWidgets.TEXT, false);
				boolean bad = ConfigWidgets.NumberBox.outOfRange(values.get(field), field);
				UiText.draw(g, font, range, px + rangeX, ty, bad ? ConfigWidgets.ERROR : ConfigWidgets.MUTED, false);
			});
			p.place(field.name(), new ConfigWidgets.NumberBox(font, BOX_W, field, values.get(field),
					text -> values.put(field, text)), p.innerW - BOX_W, top, null);
			p.cursor = top + H + 2;
			p.hint(Component.translatable("tickreel.settings." + field.command() + ".tip"));
			p.cursor += GAP;
		}
		p.hint(Component.translatable("tickreel.settings.hint_commit"), ConfigWidgets.TEXT);
		p.hint(Component.translatable(inWorld() ? "tickreel.settings.hint_world" : "tickreel.settings.hint_title"));
	}

	/** サーバーのコマンドを送れる状態か（ワールドに入っている）。 */
	private boolean inWorld() {
		return minecraft != null && minecraft.level != null && minecraft.player != null && minecraft.getConnection() != null;
	}

	/** 「完了」: 記録の 3 つの値を確定して閉じる（ほかの設定は押した時点で反映済み）。 */
	private void done() {
		commitServerSettings();
		onClose();
	}

	/**
	 * 記録の欄の値を確定する。ワールドに入っているときは、変わった項目だけ {@code /treel config ...} を送る（サーバーが同じ処理をして、結果をチャットに出す）。
	 * 入っていないときは {@link StepConfig} を直接書く。
	 */
	private void commitServerSettings() {
		Server now = Server.of(StepConfig.get());
		Server next = SettingsMath.parse(now, values.get(Field.RADIUS), values.get(Field.HISTORY), values.get(Field.MEMORY));
		if (inWorld()) {
			for (String command : SettingsMath.commands(now, next)) {
				minecraft.getConnection().sendCommand(command);
			}
			return;
		}
		StepConfig config = StepConfig.get();
		if (next.radius() != now.radius()) {
			config.setRadius(next.radius());
		}
		if (next.history() != now.history()) {
			config.setHistory(next.history());
		}
		if (next.memoryMb() != now.memoryMb()) {
			config.setMemoryMb(next.memoryMb());
		}
	}

	// ---- タブ: 表示 ----

	private void buildView(Panel p) {
		p.heading(Component.translatable("tickreel.settings.corner"));
		BarCorner[] corners = BarCorner.values();
		List<String> cornerNames = new ArrayList<>();
		List<Component> cornerLabels = new ArrayList<>();
		for (BarCorner corner : corners) {
			cornerNames.add("CORNER_" + corner.name());
			cornerLabels.add(Component.translatable("tickreel.settings.corner." + corner.id()));
		}
		p.choiceRow(cornerNames, cornerLabels, i -> StepConfig.get().barCorner() == corners[i],
				i -> StepConfig.get().setBarCorner(corners[i]));
		p.hint(Component.translatable("tickreel.settings.corner.tip"));
		p.cursor += GAP;
		p.toggleLine("COMPACT", Component.translatable("tickreel.settings.compact"), () -> StepConfig.get().compactBar(),
				() -> StepConfig.get().setCompactBar(!StepConfig.get().compactBar()));
		p.hint(Component.translatable("tickreel.settings.compact.tip"));
		// 「ログを出す」= たたんでいない（logFolded の逆）
		p.toggleLine("LOG", Component.translatable("tickreel.settings.log"), () -> !StepConfig.get().logFolded(),
				() -> StepConfig.get().setLogFolded(!StepConfig.get().logFolded()));
		p.hint(Component.translatable("tickreel.settings.log.tip"));

		p.heading(Component.translatable("tickreel.settings.cursor"));
		CursorMode[] cursorModes = CursorMode.values();
		List<String> cursorNames = new ArrayList<>();
		List<Component> cursorLabels = new ArrayList<>();
		for (CursorMode mode : cursorModes) {
			cursorNames.add("CURSOR_" + mode.name());
			cursorLabels.add(Component.translatable("tickreel.cursor." + mode.id()));
		}
		p.choiceRow(cursorNames, cursorLabels, i -> StepConfig.get().cursorMode() == cursorModes[i],
				i -> StepConfig.get().setCursorMode(cursorModes[i]));
		p.hint(Component.translatable("tickreel.settings.cursor.tip"));

		// 表示モード（実装済みのものだけ。バーのボタン・カーソルを出すキー+数字と同じ設定）
		p.heading(Component.translatable("tickreel.settings.section_modes"));
		p.hint(Component.translatable("tickreel.settings.modes.desc", PlaybackBarScreen.keyName()));
		p.cursor += GAP;
		for (DisplayMode mode : DisplayMode.values()) {
			if (!mode.implemented()) {
				continue;
			}
			p.toggleLine(mode.name(), PlaybackBar.chipLabel(mode), () -> StepConfig.get().modeOn(mode),
					() -> StepConfig.get().setMode(mode, !StepConfig.get().modeOn(mode)));
			// 名前はスイッチの行に出ているので、キーと説明だけ
			p.hint(Component.translatable("tickreel.settings.mode.desc", PlaybackBarScreen.keyName(), mode.number(),
					PlaybackBarScreen.modeDescription(mode)));
		}
	}

	// ---- タブ: キー操作 ----

	/** 固定の組み合わせの説明（無ければ null）。 */
	private static Component note(KeyMapping mapping) {
		return switch (mapping.getName()) {
			case "key.tickreel.step_forward", "key.tickreel.step_back" ->
					Component.translatable("tickreel.keys.note.step", PlaybackBarMath.stepCount(true));
			case "key.tickreel.branch" -> Component.translatable("tickreel.keys.note.branch");
			case "key.tickreel.cursor" -> Component.translatable("tickreel.keys.note.cursor", DisplayMode.values().length);
			default -> null;
		};
	}

	/** 同じキーを使っている相手の名前（標準のキー割り当てと同じ判定。どちらも初期値のままなら重なりとしない）。無ければ null。 */
	private String collisions(KeyMapping mapping) {
		if (mapping.isUnbound()) {
			return null;
		}
		List<String> names = new ArrayList<>();
		for (KeyMapping other : minecraft.options.keyMappings) {
			if (other != mapping && mapping.same(other) && (!other.isDefault() || !mapping.isDefault())) {
				names.add(I18n.get(other.getName()));
			}
		}
		return names.isEmpty() ? null : String.join(I18n.get("tickreel.settings.keys.conflict.sep"), names);
	}

	/** 1 つの操作 = 名前と補足（左）・いまのキー・「初期値に戻す」。重なっているときは下に相手の名前。 */
	private void buildKeys(Panel p) {
		p.hint(Component.translatable("tickreel.settings.keys.desc"));
		p.cursor += GAP;
		Component reset = Component.translatable("tickreel.keys.reset");
		Component prompt = Component.translatable("tickreel.settings.keys.listening");
		int resetW = UiText.width(font, reset) + 12;
		int keyW = Math.max(64, UiText.width(font, prompt) + 12);
		for (KeyMapping mapping : StepKeys.own()) {
			keyW = Math.max(keyW, UiText.width(font, mapping.getTranslatedKeyMessage()) + 12);
		}
		keyW = Math.min(keyW, p.innerW * 2 / 5);
		int textW = p.innerW - keyW - resetW - 2 * GAP;
		int lh = UiText.lineHeight();
		for (KeyMapping mapping : StepKeys.own()) {
			String id = mapping.getName().substring(KEY_PREFIX.length());
			Component name = Component.translatable(mapping.getName());
			Component note = note(mapping);
			List<FormattedCharSequence> nameLines = UiText.wrap(font, name, textW);
			List<FormattedCharSequence> noteLines = note == null ? List.of() : UiText.wrap(font, note, textW);
			String collision = collisions(mapping);
			int textH = (nameLines.size() + noteLines.size()) * lh;
			int rowH = Math.max(H, textH);
			int top = p.cursor;
			int textTop = top + (rowH - textH) / 2;
			p.paintAt(textTop, (g, px, py) -> {
				UiText.drawLines(g, font, nameLines, px, py, ConfigWidgets.TEXT);
				UiText.drawLines(g, font, noteLines, px, py + nameLines.size() * lh, ConfigWidgets.MUTED);
			});
			int buttonY = top + (rowH - H) / 2;
			Component keyName = mapping.getTranslatedKeyMessage();
			p.place("KEY_" + id, new ConfigWidgets.KeyButton(keyW,
					Component.translatable("options.generic_value", name, keyName), keyName, prompt, collision != null,
					() -> capturing == mapping, () -> capturing = mapping), p.innerW - resetW - GAP - keyW, buttonY, null);
			p.place("RESET_" + id, new ConfigWidgets.Choice(resetW, reset, () -> false,
					() -> assignKey(mapping, mapping.getDefaultKey())).dimWhenInactive(), p.innerW - resetW, buttonY,
					() -> !mapping.isDefault());
			p.cursor = top + rowH + 2;
			if (collision != null) {
				conflicts.put(id, collision);
				p.hint(Component.translatable("tickreel.settings.keys.conflict", collision), ConfigWidgets.ERROR);
			}
			p.cursor += 2;
		}
		if (StepKeys.openSettingsKey().isUnbound()) {
			p.hint(Component.translatable("tickreel.settings.keys.open_unbound"), ConfigWidgets.WARN);
		}
	}

	/** 標準のキー割り当て画面と同じく、対応表を作り直して options.txt に保存する。 */
	private void saveKeys() {
		KeyMapping.resetMapping();
		minecraft.options.save();
	}

	private void assignKey(KeyMapping mapping, InputConstants.Key key) {
		mapping.setKey(key);
		saveKeys();
		// 重なりの表示の行が増減するので、並べ直す（スクロール位置とフォーカスは保つ）
		rebuildWidgets();
		focusAfterInput = parts.get("KEY_" + mapping.getName().substring(KEY_PREFIX.length()));
		// 設定を開くキーを外したときの警告は一覧の末尾に出るので、そこまで送って見せる
		if (mapping == StepKeys.openSettingsKey() && mapping.isUnbound()) {
			panel.scrollTo(Integer.MAX_VALUE);
		}
	}

	// ---- スクロール・入力 ----

	@Override
	public boolean mouseScrolled(double x, double y, double scrollX, double scrollY) {
		if (panel.contains(x, y) && panel.maxScroll() > 0) {
			panel.scrollTo(scroll - (int) Math.round(scrollY * SCROLL_STEP));
			return true;
		}
		return super.mouseScrolled(x, y, scrollX, scrollY);
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		// 入力待ちなら、どこを押しても、そのマウスボタンを割り当てるだけ
		if (capturing != null) {
			assignKey(capturing, InputConstants.Type.MOUSE.getOrCreate(event.button()));
			moveRequestedFocus();
			return true;
		}
		boolean handled = super.mouseClicked(event, doubleClick);
		if (getFocused() != null && !children().contains(getFocused())) {
			// 押して並べ直したあとは、消えた部品にフォーカスを残さない（Enter でもう一度押せてしまう）
			setFocused(null);
		}
		moveRequestedFocus();
		return handled;
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		if (capturing != null) {
			// 入力待ちを始めた Enter の押しっぱなしは拾わない
			if (!event.repeat()) {
				InputConstants.Key key = event.isEscape() ? InputConstants.UNKNOWN : InputConstants.getKey(event);
				// 番号の分からないキーは割り当てない（待ち続ける）
				if (event.isEscape() || !key.equals(InputConstants.UNKNOWN)) {
					assignKey(capturing, key);
					moveRequestedFocus();
				}
			}
			return true;
		}
		// 割り当てたキーを押したままでも、入力待ちに戻ったり画面が閉じたりしない
		if (event.repeat() && (event.isSelection() || event.isEscape())
				&& getFocused() instanceof ConfigWidgets.KeyButton) {
			return true;
		}
		// 入力欄で Enter: 「完了」と同じ
		if (event.isConfirmation() && getFocused() instanceof EditBox) {
			done();
			return true;
		}
		boolean handled = super.keyPressed(event);
		moveRequestedFocus();
		return handled;
	}

	private void moveRequestedFocus() {
		if (focusAfterInput != null) {
			GuiEventListener next = focusAfterInput;
			focusAfterInput = null;
			setFocused(next);
			setDragging(false);
		}
	}

	/** 板の中の部品は、板からはみ出した（見えていない）部分を押せない。 */
	@Override
	public Optional<GuiEventListener> getChildAt(double x, double y) {
		boolean inPanel = panel.contains(x, y);
		for (GuiEventListener child : children()) {
			boolean scrolled = panel.placed.stream().anyMatch(p -> p.widget == child);
			if ((!scrolled || inPanel) && child.isMouseOver(x, y)) {
				return Optional.of(child);
			}
		}
		return Optional.empty();
	}

	/** Tab キーでフォーカスが移ったとき、その部品が見える位置までスクロールする。 */
	@Override
	public void setFocused(GuiEventListener focused) {
		super.setFocused(focused);
		if (panel != null && focused != null) {
			panel.reveal(focused);
		}
	}

	// ---- 描画 ----

	@Override
	public void extractRenderState(GuiGraphicsExtractor g) {
		panel.position();
		// 背景の面
		g.fill(0, 0, width, HEADER_HEIGHT, 0xB0101216);
		g.fill(0, HEADER_HEIGHT - 1, width, HEADER_HEIGHT, ConfigWidgets.BORDER);
		g.fill(0, height - FOOTER_HEIGHT, width, height, 0xB0101216);
		g.fill(0, height - FOOTER_HEIGHT, width, height - FOOTER_HEIGHT + 1, ConfigWidgets.BORDER);
		g.fill(panel.panelX, panel.panelY, panel.panelX + panel.panelW, panel.panelY + panel.panelH, 0x90101216);
		g.outline(panel.panelX, panel.panelY, panel.panelW, panel.panelH, ConfigWidgets.BORDER);

		// 固定の部品（タブ・下のボタン）
		super.extractRenderState(g);

		// 題名と要約
		StepConfig config = StepConfig.get();
		int titleY = (HEADER_HEIGHT - UiText.lineHeight() * 2) / 2;
		UiText.draw(g, font, title, PAD, titleY, ConfigWidgets.TEXT, true);
		UiText.draw(g, font, Component.translatable("tickreel.settings.summary", config.radius(), config.history(),
				config.memoryMb()), PAD, titleY + UiText.lineHeight(), ConfigWidgets.MUTED, false);

		extractPanel(g);
	}

	/** 板の中身。はみ出す部分は scissor で切る。 */
	private void extractPanel(GuiGraphicsExtractor g) {
		Panel p = panel;
		g.enableScissor(p.x, p.y, p.x + p.w, p.y + p.h);
		for (Painted painted : p.painted) {
			painted.painter.paint(g, p.x, p.y - scroll + painted.relY);
		}
		for (Placed placed : p.placed) {
			placed.widget.extractRenderState(g);
		}
		g.disableScissor();
		if (p.maxScroll() > 0) {
			int trackX = p.x + p.w - 3;
			g.fill(trackX, p.y, trackX + 2, p.y + p.h, 0x40FFFFFF);
			int thumbH = Math.max(12, p.h * p.h / p.contentHeight);
			int thumbY = p.y + (p.h - thumbH) * scroll / p.maxScroll();
			g.fill(trackX, thumbY, trackX + 2, thumbY + thumbH, 0xC0FFFFFF);
		}
	}

	// ---- gametest 用（SettingsProbe・KeysProbe が読む） ----

	/** 部品の位置（画面の座標: x, y, 幅, 高さ）。 */
	static int[] bounds(AbstractWidget widget) {
		return widget == null ? null : new int[] {widget.getX(), widget.getY(), widget.getWidth(), widget.getHeight()};
	}

	Tab tab() {
		return tab;
	}

	AbstractWidget part(String name) {
		return parts.get(name);
	}

	/** 開いている画面の部品の名前（タブ・中身・下のボタン）。 */
	List<String> partNames() {
		return new ArrayList<>(parts.keySet());
	}

	/** 名前の部品が見えるところまでスクロールする。 */
	void reveal(String name) {
		panel.reveal(parts.get(name));
	}

	/** 中身の見えている範囲（x, y, 幅, 高さ）と、スクロールできる量。 */
	int[] panelArea() {
		return new int[] {panel.x, panel.y, panel.w, panel.h, panel.maxScroll()};
	}

	int scroll() {
		return scroll;
	}

	/** フォーカスのある部品の名前（無ければ null）。 */
	String focusedName() {
		return parts.entrySet().stream().filter(e -> e.getValue() == getFocused()).map(Map.Entry::getKey).findFirst()
				.orElse(null);
	}

	String value(Field field) {
		return values.get(field);
	}

	String collisionText(String id) {
		return conflicts.get(id);
	}
}
