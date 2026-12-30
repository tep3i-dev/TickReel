package io.github.tep3idev.tickreel;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

import io.github.tep3idev.tickreel.history.TrackMarks;

class TrackDotsTest {
	@Test
	void priorityIsBudThenRandomThenChange() {
		assertEquals(0, TrackDots.priority(0));
		assertEquals(1, TrackDots.priority(TrackMarks.CHANGE));
		assertEquals(2, TrackDots.priority(TrackMarks.CHANGE | TrackMarks.RANDOM));
		assertEquals(3, TrackDots.priority(TrackMarks.RANDOM | TrackMarks.BUD));
		assertEquals(TrackMarks.BUD, TrackDots.dominant(TrackMarks.CHANGE | TrackMarks.BUD));
		assertEquals(TrackMarks.RANDOM, TrackDots.dominant(TrackMarks.CHANGE | TrackMarks.RANDOM));
		assertEquals(TrackMarks.CHANGE, TrackDots.dominant(TrackMarks.CHANGE));
	}

	@Test
	void sparseMarksAreAllDrawn() {
		// 幅 100 に 100 tick（1 tick = 1 px）。10 tick おきなら全部打つ
		long[] ticks = {0, 10, 20, 30};
		int[] marks = {1, 2, 4, 1};
		List<TrackDots.Dot> dots = TrackDots.thin(ticks, marks, 0, 100, 100, TrackDots.MIN_GAP);
		assertEquals(4, dots.size());
		assertEquals(10, dots.get(1).px());
		assertEquals(TrackMarks.RANDOM, dots.get(1).marks());
		assertEquals(TrackMarks.BUD, dots.get(2).marks());
	}

	@Test
	void denseMarksAreThinnedToTheMinimumGap() {
		// 幅 50 に 500 tick（10 tick が 1 px）。毎 tick に変化の印があっても、点は 3 px 以上あく
		long[] ticks = new long[500];
		int[] marks = new int[500];
		for (int i = 0; i < 500; i++) {
			ticks[i] = i;
			marks[i] = TrackMarks.CHANGE;
		}
		List<TrackDots.Dot> dots = TrackDots.thin(ticks, marks, 0, 500, 50, 3);
		assertTrue(dots.size() <= 17, "dots: " + dots.size());
		assertTrue(dots.size() >= 15, "dots: " + dots.size());
		for (int i = 1; i < dots.size(); i++) {
			assertTrue(dots.get(i).px() - dots.get(i - 1).px() >= 3);
		}
	}

	@Test
	void higherPriorityMarksAreNotThinnedAway() {
		// 同じ 2 px の中に 変化 → BUD。BUD は間引かれずに打たれる。そのあとの変化は BUD の近くなので打たれない
		long[] ticks = {100, 101, 102};
		int[] marks = {TrackMarks.CHANGE, TrackMarks.BUD, TrackMarks.CHANGE};
		List<TrackDots.Dot> dots = TrackDots.thin(ticks, marks, 0, 200, 200, 3);
		assertEquals(2, dots.size());
		assertEquals(TrackMarks.CHANGE, dots.get(0).marks());
		assertEquals(TrackMarks.BUD, dots.get(1).marks());
	}

	@Test
	void sameColumnIsReplacedByTheHigherPriority() {
		long[] ticks = {100, 100};
		int[] marks = {TrackMarks.CHANGE, TrackMarks.RANDOM};
		List<TrackDots.Dot> dots = TrackDots.thin(ticks, marks, 0, 200, 200, 3);
		assertEquals(1, dots.size());
		assertEquals(TrackMarks.RANDOM, dots.get(0).marks());
	}

	@Test
	void marksOutsideTheViewAreSkipped() {
		long[] ticks = {5, 50, 500};
		int[] marks = {1, 1, 1};
		List<TrackDots.Dot> dots = TrackDots.thin(ticks, marks, 10, 100, 90, 3);
		assertEquals(1, dots.size());
		assertEquals(40, dots.get(0).px());
	}

	@Test
	void emptyOrZeroMarksGiveNoDots() {
		assertTrue(TrackDots.thin(new long[0], new int[0], 0, 100, 100, 3).isEmpty());
		assertTrue(TrackDots.thin(new long[] {5}, new int[] {0}, 0, 100, 100, 3).isEmpty());
	}
}
