package io.github.tep3idev.tickreel;

import java.util.ArrayList;
import java.util.List;

import io.github.tep3idev.tickreel.history.TrackMarks;

/**
 * 再生バーのトラックの上の点（白 = 変化・緑 = RT・橙 = BUD の始まり）を、トラックの幅に合わせて間引く（Minecraft に依らない）。
 * 密なときに点が潰れて 1 本の線にならないよう、同じ優先度の点は minGap ピクセル以上あけて打ち、
 * 優先度の高い点（BUD > RT > 変化）は間引かずに重ねて打つ。
 */
public final class TrackDots {
	/** 点どうしの間隔の既定（ピクセル）。点の幅（2）+ すきま。 */
	public static final int MIN_GAP = 3;

	private TrackDots() {
	}

	/** px = トラックの左端からの位置、marks = {@link TrackMarks} のビットのうち、点の色を決める優先度の高いもの 1 つ。 */
	public record Dot(int px, int marks) {
	}

	/** BUD 3 > RT 2 > 変化 1 > なし 0。 */
	public static int priority(int marks) {
		if ((marks & TrackMarks.BUD) != 0) {
			return 3;
		}
		if ((marks & TrackMarks.RANDOM) != 0) {
			return 2;
		}
		return (marks & TrackMarks.CHANGE) != 0 ? 1 : 0;
	}

	/** 点の色を決める印（優先度の一番高いビット）。 */
	public static int dominant(int marks) {
		return switch (priority(marks)) {
			case 3 -> TrackMarks.BUD;
			case 2 -> TrackMarks.RANDOM;
			case 1 -> TrackMarks.CHANGE;
			default -> 0;
		};
	}

	/**
	 * 表示範囲（viewOldest〜viewEnd）に入る点を、左から順に打つ位置へ。ticks は昇順。
	 * 直前に打った点から minGap 未満しか離れていないときは、直前の点より優先度が高いときだけ打つ。
	 */
	public static List<Dot> thin(long[] ticks, int[] marks, long viewOldest, long viewEnd, int width, int minGap) {
		List<Dot> dots = new ArrayList<>();
		int lastPx = Integer.MIN_VALUE / 2;
		int lastPriority = 0;
		for (int i = 0; i < ticks.length && i < marks.length; i++) {
			int priority = priority(marks[i]);
			if (priority == 0 || ticks[i] < viewOldest || ticks[i] > viewEnd) {
				continue;
			}
			int px = PlaybackBarMath.pixel(ticks[i], viewOldest, viewEnd, width);
			if (px - lastPx >= minGap) {
				dots.add(new Dot(px, dominant(marks[i])));
			} else if (priority > lastPriority) {
				if (px == lastPx && !dots.isEmpty()) {
					dots.set(dots.size() - 1, new Dot(px, dominant(marks[i])));
				} else {
					dots.add(new Dot(px, dominant(marks[i])));
				}
			} else {
				continue;
			}
			lastPx = px;
			lastPriority = priority;
		}
		return dots;
	}
}
