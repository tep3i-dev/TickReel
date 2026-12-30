package io.github.tep3idev.tickreel;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import io.github.tep3idev.tickreel.history.BudEntry;
import io.github.tep3idev.tickreel.history.ScheduledEntry;
import io.github.tep3idev.tickreel.history.TickEvent;

/**
 * 世界に重ねて描く印を、位置ごとにまとめる（段 6 コミット 2。Minecraft に依らない）。
 * 変化順（ブロックの変化の通し順の番号）・予約（あと n）・RT（ランダムティックで変わった）・BUD を、ブロック 1 つにつき 1 つの {@link Marker} へ。
 * 1 tick 内ログの ①②③ の番号（{@link #blockNumbers}）と同じ数え方を使う（ログと世界の番号が一致するように）。
 */
public final class OverlayMarks {
	private OverlayMarks() {
	}

	/** 1 つのブロックに付く印。order = そのブロックが変わった順番（通し番号。同じ位置が何度も変われば複数）。 */
	public static final class Marker {
		private final long pos;
		private final List<Integer> order = new ArrayList<>();
		private final List<ScheduledEntry> schedules = new ArrayList<>();
		private boolean random;
		private BudEntry bud;

		private Marker(long pos) {
			this.pos = pos;
		}

		public long pos() {
			return pos;
		}

		public List<Integer> order() {
			return order;
		}

		public List<ScheduledEntry> schedules() {
			return schedules;
		}

		public boolean random() {
			return random;
		}

		public BudEntry bud() {
			return bud;
		}
	}

	/**
	 * 出来事の seq → 変化順の番号（1 から）。ブロックの変化（BLOCK）だけを、通し番号（seq）の順に数える。
	 * 並びは通し番号の昇順で届くが、念のため seq でそろえる。
	 */
	public static Map<Integer, Integer> blockNumbers(List<TickEvent> events) {
		List<TickEvent> blocks = new ArrayList<>();
		for (TickEvent event : events) {
			if (event.kind() == TickEvent.Kind.BLOCK) {
				blocks.add(event);
			}
		}
		blocks.sort((a, b) -> Integer.compare(a.seq(), b.seq()));
		Map<Integer, Integer> numbers = new HashMap<>();
		int next = 1;
		for (TickEvent event : blocks) {
			numbers.put(event.seq(), next++);
		}
		return numbers;
	}

	/** 位置ごとの印。位置の最初に出てきた順に並べる。 */
	public static List<Marker> build(List<TickEvent> events, List<ScheduledEntry> schedules, List<BudEntry> buds) {
		Map<Long, Marker> byPos = new LinkedHashMap<>();
		Map<Integer, Integer> numbers = blockNumbers(events);
		for (TickEvent event : events) {
			if (event.kind() == TickEvent.Kind.BLOCK) {
				marker(byPos, event.pos()).order.add(numbers.get(event.seq()));
			} else if (event.kind() == TickEvent.Kind.RANDOM_TICK && event.changed()) {
				marker(byPos, event.pos()).random = true;
			}
		}
		for (ScheduledEntry entry : schedules) {
			marker(byPos, entry.pos()).schedules.add(entry);
		}
		for (BudEntry bud : buds) {
			marker(byPos, bud.pos()).bud = bud;
		}
		return new ArrayList<>(byPos.values());
	}

	private static Marker marker(Map<Long, Marker> byPos, long pos) {
		return byPos.computeIfAbsent(pos, Marker::new);
	}

	/** ①②③ …（20 まで）。それより大きいときは (21) の形。 */
	public static String circled(int n) {
		if (n >= 1 && n <= 20) {
			return String.valueOf((char) (0x2460 + n - 1));
		}
		return "(" + n + ")";
	}

	/** 1 つのラベルに並べる番号の最大数。それより多く変わった位置は、最初の {@value} 個の後ろに + を付ける。 */
	public static final int LABEL_MAX_NUMBERS = 3;

	/**
	 * 世界に出す番号の文字。同じ位置が何度も変わったときは、変わった順に ①②③ とまとめて 1 つのラベルにする
	 * （最大 {@link #LABEL_MAX_NUMBERS} 個。それより多いときは最初の分の後ろに +）。
	 */
	public static String orderLabel(List<Integer> order) {
		StringBuilder sb = new StringBuilder();
		for (int i = 0; i < order.size() && i < LABEL_MAX_NUMBERS; i++) {
			sb.append(circled(order.get(i)));
		}
		if (order.size() > LABEL_MAX_NUMBERS) {
			sb.append('+');
		}
		return sb.toString();
	}
}
