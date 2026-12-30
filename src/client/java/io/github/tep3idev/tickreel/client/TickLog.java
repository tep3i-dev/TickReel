package io.github.tep3idev.tickreel.client;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;

import io.github.tep3idev.tickreel.BarCorner;
import io.github.tep3idev.tickreel.EventText;
import io.github.tep3idev.tickreel.LogPlacement;
import io.github.tep3idev.tickreel.OverlayMarks;
import io.github.tep3idev.tickreel.TickEventsPayload;
import io.github.tep3idev.tickreel.history.BudEntry;
import io.github.tep3idev.tickreel.history.BudMath;
import io.github.tep3idev.tickreel.history.ScheduledEntry;
import io.github.tep3idev.tickreel.history.TickEvent;

/**
 * 1 tick 内ログ（停止中に、再生バーと反対側の下に出す小さなパネル。バーに重なるときは {@link LogPlacement} で逃がす）。見た目は docs/ui-mock.html の #log。
 * 見ている tick の出来事を、予約 tick → ランダム tick → ブロックイベント → プレイヤー操作 →（原因の無い変化は「その他」）の順に並べ、
 * 原因の出来事の下にその結果のブロックの変化を ①②③ つきで置く（①②③ は世界の「変化順」の番号と同じ）。
 * 変わらなかった RT は数だけ。積んだ編集（pending）・予約中・BUD も出す。長いときは行数で切って「ほか n 件」、Alt 中はホイールで動かせる。
 * 行は payload ごとに 1 度だけ作って持つ（毎フレーム作り直さない）。座標はすべて GUI の座標。
 */
final class TickLog {
	private static final int PAD = 5;
	private static final int LINE_H = LogPlacement.LINE_H;
	private static final int HEADER_H = LogPlacement.HEADER_H;
	static final int MIN_W = 120;
	private static final int MAX_W = 230;
	private static final int INDENT = 8;
	private static final int MARGIN = 6;

	static final long NO_POS = Long.MIN_VALUE;

	private static final int COLOR_TEXT = 0xFFD9DDE3;
	private static final int COLOR_TITLE = 0xFFFFFFFF;
	private static final int COLOR_PHASE = 0xFF7F8792;
	private static final int COLOR_DIM = 0xFF6B737D;
	private static final int COLOR_WARN_BG = 0x2EFFB020;
	static final int COLOR_WARN = 0xFFFFC14D;
	static final int COLOR_ORDER = 0xFF5FE1FF;
	static final int COLOR_SCHEDULE = 0xFFE8D07A;
	static final int COLOR_RANDOM = 0xFF7DFF8A;
	static final int COLOR_BLOCK_EVENT = 0xFF59A8FF;
	static final int COLOR_PLAYER = 0xFFC3A2FF;

	enum RowKind {
		PHASE, EVENT, WARN, NOTE
	}

	/** ログの 1 行。number = ①②③（ブロックの変化だけ）、swatch = 左の小さな四角の色（0 なら無し）、tag = 右の薄い補足、pos = 座標（無ければ NO_POS）。 */
	record Row(RowKind kind, Component text, int color, int indent, int swatch, Component number, Component tag, long pos) {
	}

	record Layout(Rect panel, Rect header, int bodyX, int bodyY, int bodyW, int lines, boolean footer, int total, int maxScroll,
			boolean folded) {
	}

	record Rect(int x, int y, int w, int h) {
		boolean contains(double px, double py) {
			return px >= x && px < x + w && py >= y && py < y + h;
		}
	}

	private static TickEventsPayload cachedFor;
	private static List<Row> cachedRows = List.of();
	private static int scroll;
	private static TickEventsPayload scrollFor;

	private TickLog() {
	}

	// ---- 行を作る ----

	/** payload のログの行（同じ payload なら作り直さない）。 */
	static List<Row> rows(TickEventsPayload payload) {
		if (payload != cachedFor) {
			cachedRows = build(payload);
			cachedFor = payload;
		}
		return cachedRows;
	}

	static List<Row> build(TickEventsPayload p) {
		List<Row> rows = new ArrayList<>();
		for (BudEntry bud : p.buds()) {
			rows.add(budRow(bud));
		}
		// 積んだ編集の近隣更新・形の更新は出さない（次の tick に取り込まれたあと、その tick の出来事に出る）
		boolean hasPending = p.pending().stream().anyMatch(event -> !event.kind().isUpdate());
		if (hasPending) {
			rows.add(phase(Component.translatable("tickreel.log.pending")));
			appendEvents(rows, p.pending(), -1);
		}
		boolean hasEvents = p.events().stream().anyMatch(event -> !event.kind().isUpdate());
		boolean hasUpdates = p.events().stream().anyMatch(event -> event.kind().isUpdate()) || p.neighborQuiet() + p.shapeQuiet() > 0;
		if (!hasEvents && p.randomUnchanged() == 0 && !hasPending && !hasUpdates) {
			rows.add(note(Component.translatable(p.live() ? "tickreel.log.none_live" : "tickreel.log.none")));
		}
		if (hasEvents || p.randomUnchanged() > 0) {
			appendEvents(rows, p.events(), p.randomUnchanged());
		}
		appendUpdates(rows, p);
		if (p.dropped() > 0) {
			rows.add(note(Component.translatable("tickreel.log.dropped", p.dropped())));
		}
		if (p.schedulesTotal() > 0) {
			rows.add(phase(Component.translatable("tickreel.log.schedules", p.schedulesTotal())));
			for (ScheduledEntry entry : p.schedules()) {
				rows.add(new Row(RowKind.EVENT, EventText.targetName(entry.target(), entry.fluid()), COLOR_SCHEDULE, 0, COLOR_SCHEDULE, null,
						Component.translatable("tickreel.log.remaining", entry.remaining()), entry.pos()));
			}
			if (p.schedulesTotal() > p.schedules().size()) {
				rows.add(note(Component.translatable("tickreel.log.more", p.schedulesTotal() - p.schedules().size())));
			}
		}
		return rows;
	}

	/** 近隣更新・形の更新の行（1 つの更新の見出しの下に並べる行数の上限）。1 回の setBlock で NC・PP が 10 件を超えるので、全部は並べない。 */
	static final int MAX_UPDATE_ROWS = 8;
	static final int COLOR_NC = 0xFFFF9B3D;
	static final int COLOR_PP = 0xFFC48BFF;

	/**
	 * 近隣更新（NC）・形の更新（PP）。数が多いので、原因の出来事の下には混ぜず、ログの終わり近くに 1 つの節としてまとめる
	 * （ブロックの変化の ①②③ は、その原因の出来事の下に並んだまま）。節には記録した更新（何かが起きたもの・注目するブロックに届いたもの）を、
	 * 何かが変わったものを優先して {@link #MAX_UPDATE_ROWS} 行まで、通し番号の順に並べ、残りは件数、数だけにした更新（何も起きなかったもの）も件数で出す。
	 * 世界の「更新」の矢印（Alt+4）はこの行と同じ更新を描く。
	 */
	private static void appendUpdates(List<Row> rows, TickEventsPayload p) {
		List<TickEvent> updates = new ArrayList<>();
		for (TickEvent event : p.events()) {
			if (event.kind().isUpdate()) {
				updates.add(event);
			}
		}
		int quiet = p.neighborQuiet() + p.shapeQuiet();
		if (updates.isEmpty() && quiet == 0) {
			return;
		}
		rows.add(phase(Component.translatable("tickreel.log.updates", updates.size())));
		List<TickEvent> shown = pickUpdates(updates, MAX_UPDATE_ROWS);
		for (TickEvent event : shown) {
			boolean pp = event.kind() == TickEvent.Kind.SHAPE_UPDATE;
			rows.add(new Row(RowKind.EVENT, Component.translatable(pp ? "tickreel.log.pp" : "tickreel.log.nc", updateFrom(event)),
					event.changed() ? COLOR_TEXT : COLOR_DIM, 0, pp ? COLOR_PP : COLOR_NC, null,
					event.changed() ? null : Component.translatable("tickreel.log.unchanged"), event.pos()));
		}
		if (updates.size() > shown.size()) {
			rows.add(note(Component.translatable("tickreel.log.updates_more", updates.size() - shown.size())));
		}
		if (quiet > 0) {
			rows.add(note(Component.translatable("tickreel.log.updates_quiet", p.neighborQuiet(), p.shapeQuiet())));
		}
	}

	/** 上限を超えるときは、何かが変わった更新を先に残し、足りなければ残りの更新を足す。返すのは通し番号の順。 */
	static List<TickEvent> pickUpdates(List<TickEvent> updates, int max) {
		if (updates.size() <= max) {
			return updates;
		}
		List<TickEvent> picked = new ArrayList<>();
		for (TickEvent event : updates) {
			if (event.changed() && picked.size() < max) {
				picked.add(event);
			}
		}
		for (TickEvent event : updates) {
			if (!event.changed() && picked.size() < max) {
				picked.add(event);
			}
		}
		picked.sort((a, b) -> Integer.compare(a.seq(), b.seq()));
		return picked;
	}

	/** 更新の出所を、届いた先から見た向き（隣のとき）か相対座標で。出所が分からないときは「出所不明」。 */
	static Component updateFrom(TickEvent event) {
		if (!event.hasOrigin()) {
			return Component.translatable("tickreel.log.from_unknown");
		}
		int dx = TickEvent.originDx(event.b());
		int dy = TickEvent.originDy(event.b());
		int dz = TickEvent.originDz(event.b());
		String side = null;
		if (Math.abs(dx) + Math.abs(dy) + Math.abs(dz) == 1) {
			side = dx < 0 ? "west" : dx > 0 ? "east" : dy < 0 ? "down" : dy > 0 ? "up" : dz < 0 ? "north" : "south";
		}
		return side != null ? Component.translatable("tickreel.log.from." + side)
				: Component.translatable("tickreel.log.from_offset", dx, dy, dz);
	}

	private static Row phase(Component text) {
		return new Row(RowKind.PHASE, text, COLOR_PHASE, 0, 0, null, null, NO_POS);
	}

	private static Row note(Component text) {
		return new Row(RowKind.NOTE, text, COLOR_DIM, 0, 0, null, null, NO_POS);
	}

	private static Row budRow(BudEntry bud) {
		Component name = EventText.blockName(bud.block());
		Component text = Component.translatable(
				bud.kind() == BudMath.POWERED_IDLE ? "tickreel.log.bud_idle" : "tickreel.log.bud_active", name);
		Component tag = bud.viaQc() ? Component.translatable("tickreel.log.qc") : null;
		return new Row(RowKind.WARN, text, COLOR_WARN, 0, 0, null, tag, bud.pos());
	}

	/** 1 つの出来事の並び（events か pending）を、フェーズごとに、原因 → 結果の入れ子で並べる。randomUnchanged < 0 は変わらなかった RT を出さない。 */
	private static void appendEvents(List<Row> rows, List<TickEvent> events, int randomUnchanged) {
		Map<Integer, TickEvent> bySeq = new HashMap<>();
		for (TickEvent event : events) {
			bySeq.put(event.seq(), event);
		}
		Map<Integer, List<TickEvent>> children = new HashMap<>();
		List<List<TickEvent>> phases = new ArrayList<>();
		for (int i = 0; i < PHASE_KEYS.length; i++) {
			phases.add(new ArrayList<>());
		}
		for (TickEvent event : events) {
			// 近隣更新・形の更新（段 7）は、ここでは並べず、ログの終わりの節（appendUpdates）に出す。間に挟まっているときは、
			// その外側の原因（予約 tick の実行など）につなぐので、ブロックの変化は原因の出来事の下に並んだまま
			if (event.kind().isUpdate()) {
				continue;
			}
			int parent = event.parent();
			while (parent >= 0 && bySeq.containsKey(parent) && bySeq.get(parent).kind().isUpdate()) {
				parent = bySeq.get(parent).parent();
			}
			if (parent >= 0 && bySeq.containsKey(parent)) {
				children.computeIfAbsent(parent, k -> new ArrayList<>()).add(event);
			} else {
				phases.get(phaseOf(event)).add(event);
			}
		}
		Map<Integer, Integer> numbers = OverlayMarks.blockNumbers(events);
		for (int phase = 0; phase < PHASE_KEYS.length; phase++) {
			List<TickEvent> top = phases.get(phase);
			boolean randomNote = phase == RANDOM_PHASE && randomUnchanged > 0;
			if (top.isEmpty() && !randomNote) {
				continue;
			}
			// 積んだ編集（randomUnchanged < 0）は、見出しの下にそのまま並べる（フェーズの見出しは付けない）
			if (randomUnchanged >= 0) {
				rows.add(phase(Component.translatable("tickreel.log.phase." + PHASE_KEYS[phase])));
			}
			for (TickEvent event : top) {
				appendNode(rows, event, 0, children, numbers);
			}
			if (randomNote) {
				rows.add(note(Component.translatable("tickreel.log.random_unchanged", randomUnchanged)));
			}
		}
	}

	private static final String[] PHASE_KEYS = {"scheduled", "random", "block_event", "player", "other"};
	private static final int RANDOM_PHASE = 1;

	private static int phaseOf(TickEvent event) {
		return switch (event.kind()) {
			case SCHEDULED_BLOCK, SCHEDULED_FLUID -> 0;
			case RANDOM_TICK -> 1;
			case BLOCK_EVENT_QUEUED, BLOCK_EVENT_RUN -> 2;
			case PLAYER -> 3;
			case BLOCK, NEIGHBOR_UPDATE, SHAPE_UPDATE -> 4;
		};
	}

	private static void appendNode(List<Row> rows, TickEvent event, int depth, Map<Integer, List<TickEvent>> children,
			Map<Integer, Integer> numbers) {
		rows.add(eventRow(event, depth, numbers));
		List<TickEvent> kids = children.get(event.seq());
		if (kids != null) {
			for (TickEvent kid : kids) {
				appendNode(rows, kid, depth + 1, children, numbers);
			}
		}
	}

	private static Row eventRow(TickEvent event, int depth, Map<Integer, Integer> numbers) {
		Component none = Component.translatable("tickreel.log.unchanged");
		return switch (event.kind()) {
			case BLOCK -> new Row(RowKind.EVENT, EventText.describeChange(event.a(), event.b()), COLOR_TEXT, depth, 0,
					Component.literal(OverlayMarks.circled(numbers.getOrDefault(event.seq(), 0))), null, event.pos());
			case SCHEDULED_BLOCK, SCHEDULED_FLUID -> new Row(RowKind.EVENT,
					EventText.targetName(event.a(), event.kind() == TickEvent.Kind.SCHEDULED_FLUID), COLOR_SCHEDULE, depth, COLOR_SCHEDULE,
					null, event.b() == 0 ? Component.translatable("tickreel.log.stale") : event.changed() ? null : none, event.pos());
			case RANDOM_TICK -> new Row(RowKind.EVENT, EventText.targetName(event.a(), event.b() == 1), COLOR_RANDOM, depth, COLOR_RANDOM,
					null, null, event.pos());
			case BLOCK_EVENT_QUEUED -> new Row(RowKind.EVENT,
					Component.translatable("tickreel.log.queued", EventText.blockName(event.a()),
							EventText.blockEventLabel(event.a(), event.b())),
					COLOR_DIM, depth, COLOR_BLOCK_EVENT, null, null, event.pos());
			case BLOCK_EVENT_RUN -> new Row(RowKind.EVENT,
					Component.translatable("tickreel.log.block_event", EventText.blockName(event.a()),
							EventText.blockEventLabel(event.a(), event.b())),
					COLOR_BLOCK_EVENT, depth, COLOR_BLOCK_EVENT, null, event.changed() ? null : none, event.pos());
			case PLAYER -> new Row(RowKind.EVENT,
					Component.translatable("tickreel.log.player",
							Component.translatable("tickreel.event.action." + EventText.actionKey(event.a())),
							event.b() == 0 ? Component.empty() : EventText.blockName(event.b())),
					COLOR_PLAYER, depth, COLOR_PLAYER, null, null, event.pos());
			// 近隣更新・形の更新は appendEvents では並べない（appendUpdates で出す）ので、ここには来ない
			case NEIGHBOR_UPDATE, SHAPE_UPDATE -> new Row(RowKind.EVENT, Component.empty(), COLOR_DIM, depth, 0, null, null,
					event.pos());
		};
	}

	// ---- 配置 ----

	/** ログの幅: バーの横に収まる幅（狭い画面でも MIN_W は確保する）。 */
	static int width(int guiW, int barW) {
		int beside = guiW - barW - 3 * MARGIN;
		// バーの横に入らないときは上下へ逃がす（{@link LogPlacement}）ので、画面の幅を使える
		return Math.min(MAX_W, beside >= MIN_W ? beside : guiW - 2 * MARGIN);
	}

	static Layout layout(Font font, BarCorner barCorner, int guiW, int guiH, PlaybackBar.Rect bar, int total, boolean folded) {
		int w = width(guiW, bar.w());
		BarCorner corner = barCorner.mirrorH();
		// 下の隅に置くときの下端（アクションバーに横が重なるときは持ち上がる）
		BarCorner bottomCorner = corner.isRight() ? BarCorner.BOTTOM_RIGHT : BarCorner.BOTTOM_LEFT;
		PlaybackBar.Rect r = PlaybackBar.anchor(bottomCorner, guiW, guiH, w, 0);
		LogPlacement p = LogPlacement.of(guiH, corner.isBottom(), r.x(), w, r.y(), bar.x(), bar.y(), bar.w(), bar.h(), total, folded);
		Rect panel = new Rect(r.x(), p.y(), w, p.h());
		Rect header = new Rect(panel.x(), panel.y(), panel.w(), HEADER_H);
		return new Layout(panel, header, panel.x() + PAD, panel.y() + HEADER_H + 2, w - 2 * PAD, p.lines(), p.footer(), total,
				p.maxScroll(), folded);
	}

	/** 見出し（たたむ・ひらくボタン）の上か。 */
	static boolean onHeader(Layout layout, double x, double y) {
		return layout.header().contains(x, y);
	}

	static boolean onPanel(Layout layout, double x, double y) {
		return layout.panel().contains(x, y);
	}

	/** ホイールで動かす。delta > 0 で下へ。動いたら true。 */
	static boolean scrollBy(Layout layout, TickEventsPayload payload, int delta) {
		syncScroll(payload, layout);
		int before = scroll;
		scroll = Math.max(0, Math.min(layout.maxScroll(), scroll + delta));
		return scroll != before;
	}

	/** 見ている tick・payload が変わったら先頭へ戻す。 */
	private static void syncScroll(TickEventsPayload payload, Layout layout) {
		if (scrollFor != payload) {
			scrollFor = payload;
			scroll = 0;
		}
		scroll = Math.max(0, Math.min(layout.maxScroll(), scroll));
	}

	static int scrollOffset() {
		return scroll;
	}

	// ---- 描画 ----

	static void draw(GuiGraphicsExtractor g, Font font, Layout layout, TickEventsPayload payload, List<Row> rows, boolean live) {
		syncScroll(payload, layout);
		Rect p = layout.panel();
		g.fill(p.x(), p.y(), p.x() + p.w(), p.y() + p.h(), 0xDB0E1014);
		g.outline(p.x(), p.y(), p.w(), p.h(), 0x38FFFFFF);

		// 見出し: ▾ / ▸（たたむ状態）と tick
		int tx = p.x() + PAD;
		int cy = p.y() + HEADER_H / 2;
		if (layout.folded()) {
			for (int i = 0; i < 4; i++) {
				g.fill(tx + i, cy - 3 + i, tx + i + 1, cy + 4 - i, COLOR_PHASE);
			}
		} else {
			for (int i = 0; i < 4; i++) {
				g.fill(tx - 1 + i, cy - 2 + i, tx + 8 - i, cy - 1 + i, COLOR_PHASE);
			}
		}
		Component title = Component.translatable("tickreel.log.title", payload.tick());
		g.text(font, title, tx + 10, p.y() + (HEADER_H - font.lineHeight) / 2 + 1, COLOR_TITLE, true);
		if (layout.folded()) {
			return;
		}
		g.fill(p.x() + 1, p.y() + HEADER_H - 1, p.x() + p.w() - 1, p.y() + HEADER_H, 0x14FFFFFF);

		int first = Math.min(scroll, layout.maxScroll());
		int y = layout.bodyY();
		for (int i = 0; i < layout.lines() && first + i < rows.size(); i++) {
			drawRow(g, font, layout, rows.get(first + i), y);
			y += LINE_H;
		}
		if (layout.footer()) {
			int rest = layout.total() - (first + layout.lines());
			Component text;
			if (first > 0 && rest > 0) {
				text = Component.translatable("tickreel.log.scroll_both", first, rest);
			} else if (rest > 0) {
				text = Component.translatable("tickreel.log.more", rest);
			} else {
				text = Component.translatable("tickreel.log.scroll_up", first);
			}
			g.text(font, text, layout.bodyX(), y + 1, COLOR_WARN, true);
			if (live && layout.maxScroll() > 0) {
				Component hint = Component.translatable("tickreel.log.wheel");
				int hx = layout.bodyX() + layout.bodyW() - font.width(hint);
				if (hx > layout.bodyX() + font.width(text) + 6) {
					g.text(font, hint, hx, y + 1, COLOR_DIM, true);
				}
			}
		}
	}

	private static void drawRow(GuiGraphicsExtractor g, Font font, Layout layout, Row row, int y) {
		int x = layout.bodyX();
		int right = x + layout.bodyW();
		int textY = y + 1;
		if (row.kind() == RowKind.PHASE) {
			g.text(font, row.text(), x, textY, row.color(), false);
			g.fill(x, y + LINE_H - 1, right, y + LINE_H, 0x14FFFFFF);
			return;
		}
		if (row.kind() == RowKind.WARN) {
			g.fill(x - 2, y, right + 2, y + LINE_H, COLOR_WARN_BG);
		}
		int cx = x + row.indent() * INDENT;
		if (row.number() != null) {
			g.text(font, row.number(), cx, textY, COLOR_ORDER, false);
			cx += Math.max(9, font.width(row.number()) + 2);
		} else if (row.swatch() != 0) {
			g.fill(cx + 1, y + 3, cx + 5, y + 7, row.swatch());
			cx += 8;
		} else if (row.kind() == RowKind.WARN) {
			g.text(font, "!", cx + 1, textY, COLOR_WARN, false);
			cx += 8;
		}
		// 右の補足（変化なし・実行されず・あと n tick・QC）。その左に座標（入るときだけ）
		int limit = right;
		if (row.tag() != null) {
			int tw = font.width(row.tag());
			g.text(font, row.tag(), right - tw, textY, row.kind() == RowKind.WARN ? COLOR_WARN : COLOR_DIM, false);
			limit = right - tw - 4;
		}
		String text = row.text().getString();
		int avail = limit - cx;
		int textW = font.width(text);
		if (row.pos() != NO_POS && row.kind() != RowKind.WARN) {
			String coords = coords(row.pos());
			int cw = font.width(coords);
			if (cx + textW + 6 + cw <= limit) {
				g.text(font, coords, limit - cw, textY, COLOR_DIM, false);
			}
		}
		if (textW > avail) {
			text = font.plainSubstrByWidth(text, Math.max(0, avail - font.width("…"))) + "…";
		}
		g.text(font, text, cx, textY, row.color(), false);
	}

	static String coords(long pos) {
		BlockPos p = BlockPos.of(pos);
		return p.getX() + "," + p.getY() + "," + p.getZ();
	}

	/** gametest 用: 行の数。 */
	static int rowCount(TickEventsPayload payload) {
		return rows(payload).size();
	}
}
