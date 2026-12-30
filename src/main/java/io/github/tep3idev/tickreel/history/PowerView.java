package io.github.tep3idev.tickreel.history;

import java.util.List;

/**
 * カーソルの位置の tick（いま見ている tick）の通電・方向のデータ（段 7）。クライアントへ送る payload（PowerPayload）の元。
 * entries は位置の順で、多すぎるときは total より短い（{@link PowerMath#MAX_ENTRIES} 件まで）。
 */
public record PowerView(long tick, int total, List<PowerEntry> entries) {
}
