package io.github.tep3idev.tickreel.client;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.client.Minecraft;

import io.github.tep3idev.tickreel.DisplayMode;
import io.github.tep3idev.tickreel.StepConfig;
import io.github.tep3idev.tickreel.TickEventsPayload;

/**
 * gametest が世界の表示・1 tick 内ログ・表示モードのボタンを確かめるための入口（ゲーム本体は使わない）。
 * 位置は GUI 座標（x, y, 幅, 高さ）。
 */
public final class OverlayProbe {
	private OverlayProbe() {
	}

	/** 直近のフレームで世界に描いた印の数。mode は {@link DisplayMode} の定数名（ORDER, SCHEDULE, RANDOM, BUD）。 */
	public static int drawn(String mode) {
		return WorldOverlay.lastCount(DisplayMode.valueOf(mode));
	}

	/** 直近のフレームでそのモードの印を描いたブロックの位置（{@code BlockPos#asLong}）。 */
	public static java.util.Set<Long> drawnPositions(String mode) {
		return WorldOverlay.lastPositions(DisplayMode.valueOf(mode));
	}

	/** 直近のフレームで描いた向き（位置 {@code BlockPos#asLong} → 矢印の向きの {@code Direction#ordinal}）。 */
	public static java.util.Map<Long, Integer> drawnFacings() {
		return WorldOverlay.lastFacings();
	}

	/** 直近のフレームで描いた遅延の数字（位置 {@code BlockPos#asLong} → 「4t」の形の文字）。 */
	public static java.util.Map<Long, String> drawnDelays() {
		return WorldOverlay.lastDelays();
	}

	/** 表示モードのボタンの位置（小さくしているときは null）。 */
	public static int[] chip(Minecraft mc, String mode) {
		PlaybackBar.Rect r = layoutBar(mc).chips().get(DisplayMode.valueOf(mode));
		return r == null ? null : new int[] {r.x(), r.y(), r.w(), r.h()};
	}

	private static PlaybackBar.Layout layoutBar(Minecraft mc) {
		return PlaybackBar.layout(mc.font, StepConfig.get().barCorner(), StepConfig.get().compactBar(), mc.getWindow().getGuiScaledWidth(),
				mc.getWindow().getGuiScaledHeight());
	}

	/** ログが出ているか（見ている tick の出来事が届いていて、バーが出ているとき）。 */
	public static boolean logShown(Minecraft mc) {
		return StepHud.currentEvents(mc) != null;
	}

	/** ログのパネルの位置。出ていないときは null。 */
	public static int[] logPanel(Minecraft mc) {
		TickEventsPayload events = StepHud.currentEvents(mc);
		if (events == null) {
			return null;
		}
		TickLog.Layout l = StepHud.logLayout(mc.font, mc.getWindow().getGuiScaledWidth(), mc.getWindow().getGuiScaledHeight(), events);
		return new int[] {l.panel().x(), l.panel().y(), l.panel().w(), l.panel().h()};
	}

	/** ログの見出し（たたむ・ひらくボタン）の位置。出ていないときは null。 */
	public static int[] logHeader(Minecraft mc) {
		TickEventsPayload events = StepHud.currentEvents(mc);
		if (events == null) {
			return null;
		}
		TickLog.Layout l = StepHud.logLayout(mc.font, mc.getWindow().getGuiScaledWidth(), mc.getWindow().getGuiScaledHeight(), events);
		return new int[] {l.header().x(), l.header().y(), l.header().w(), l.header().h()};
	}

	/** ログの全行（スクロールで隠れているものも含む）。「インデント + 番号 + 本文」の文字列。 */
	public static List<String> logRows(Minecraft mc) {
		TickEventsPayload events = StepHud.currentEvents(mc);
		List<String> out = new ArrayList<>();
		if (events == null) {
			return out;
		}
		for (TickLog.Row row : TickLog.rows(events)) {
			out.add("  ".repeat(row.indent()) + (row.number() != null ? row.number().getString() + " " : "") + row.text().getString());
		}
		return out;
	}

	/** ログの表示で切られて、スクロールしないと見えない行があるか。 */
	public static boolean logOverflows(Minecraft mc) {
		TickEventsPayload events = StepHud.currentEvents(mc);
		return events != null && StepHud.logLayout(mc.font, mc.getWindow().getGuiScaledWidth(), mc.getWindow().getGuiScaledHeight(), events)
				.footer();
	}

	/**
	 * いまトラックに打たれている点の数 {変化（白）, RT（緑）, BUD（橙）}。小さくしているとき・記録が届いていないときは 0。
	 * 表示範囲はバーの描画と同じ（一番古い tick 〜 先端の少し先）。
	 */
	public static int[] trackDots(Minecraft mc) {
		int[] counts = new int[3];
		io.github.tep3idev.tickreel.StatusPayload status = StepClientState.status();
		PlaybackBar.Rect track = layoutBar(mc).track();
		if (status == null || track == null) {
			return counts;
		}
		long viewEnd = io.github.tep3idev.tickreel.PlaybackBarMath.viewEnd(status.oldest(), status.tip());
		for (io.github.tep3idev.tickreel.TrackDots.Dot dot : PlaybackBar.dots(track.w(), status.oldest(), viewEnd)) {
			switch (dot.marks()) {
				case io.github.tep3idev.tickreel.history.TrackMarks.CHANGE -> counts[0]++;
				case io.github.tep3idev.tickreel.history.TrackMarks.RANDOM -> counts[1]++;
				case io.github.tep3idev.tickreel.history.TrackMarks.BUD -> counts[2]++;
				default -> {
				}
			}
		}
		return counts;
	}

	public static int logScroll() {
		return TickLog.scrollOffset();
	}
}
