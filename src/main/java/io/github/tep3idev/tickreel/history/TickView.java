package io.github.tep3idev.tickreel.history;

import java.util.List;

/**
 * カーソルの位置の tick（いま見ている tick）の 1 tick 内の出来事・予約の残り・BUD の一覧（段 6）。
 * クライアントへ送る payload（TickEventsPayload）と /treel events の元。
 *
 * events はカーソルの位置の frame（その tick の中の出来事。記録したもの）、pending は先端で停止中に編集して
 * まだ次の tick に取り込まれていない出来事（プレイヤー操作など）。
 * live = true は、schedules・buds を記録ではなく今の世界から読んだこと（記録の一番古い位置・停止中の編集が積まれているとき）。
 * schedules は、あと何 tick で動くか（remaining）の小さい順で、多すぎるときは schedulesTotal より短い。
 * dropped は上限で記録しなかった出来事の数（近隣更新・形の更新の別枠の上限で捨てた分も含む）。
 * neighborQuiet・shapeQuiet は、何も起きなかった近隣更新・形の更新の数（段 7。位置は持たず数だけ。空気への更新は数えない）。
 */
public record TickView(long tick, boolean live, int randomUnchanged, int neighborQuiet, int shapeQuiet, int dropped,
		int schedulesTotal, List<TickEvent> events, List<TickEvent> pending, List<ScheduledEntry> schedules,
		List<BudEntry> buds) {
	/** 送る・見せる予約 tick の上限件数。 */
	public static final int MAX_SCHEDULES = 512;
	/** 送る出来事の上限件数（frame の記録の上限 {@link EventBuffer#MAX_EVENTS} とは別に、payload の大きさを抑える）。 */
	public static final int MAX_SENT_EVENTS = 2048;
	public static final int MAX_BUDS = 256;
}
