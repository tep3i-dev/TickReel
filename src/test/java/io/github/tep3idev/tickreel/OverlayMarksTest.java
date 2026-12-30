package io.github.tep3idev.tickreel;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import io.github.tep3idev.tickreel.history.BudEntry;
import io.github.tep3idev.tickreel.history.BudMath;
import io.github.tep3idev.tickreel.history.ScheduledEntry;
import io.github.tep3idev.tickreel.history.TickEvent;

class OverlayMarksTest {
	private static TickEvent block(int seq, int parent, long pos) {
		return new TickEvent(seq, TickEvent.Kind.BLOCK, parent, pos, 1, 2, true);
	}

	@Test
	void blockNumbersCountOnlyBlockChangesInSeqOrder() {
		List<TickEvent> events = List.of(
				new TickEvent(0, TickEvent.Kind.SCHEDULED_BLOCK, -1, 10, 1, 1, true),
				block(1, 0, 10),
				new TickEvent(2, TickEvent.Kind.BLOCK_EVENT_RUN, -1, 20, 1, 0, true),
				block(3, 2, 20),
				block(4, 2, 21));
		Map<Integer, Integer> numbers = OverlayMarks.blockNumbers(events);
		assertEquals(3, numbers.size());
		assertEquals(1, numbers.get(1));
		assertEquals(2, numbers.get(3));
		assertEquals(3, numbers.get(4));
		assertNull(numbers.get(0));
	}

	@Test
	void blockNumbersAreStableWhenTheListIsOutOfOrder() {
		Map<Integer, Integer> numbers = OverlayMarks.blockNumbers(List.of(block(5, -1, 1), block(2, -1, 2)));
		assertEquals(1, numbers.get(2));
		assertEquals(2, numbers.get(5));
	}

	@Test
	void markersGroupEverythingAtOnePosition() {
		List<TickEvent> events = List.of(
				block(0, -1, 100),
				block(1, -1, 200),
				block(2, -1, 100),
				new TickEvent(3, TickEvent.Kind.RANDOM_TICK, -1, 300, 5, 0, true),
				new TickEvent(4, TickEvent.Kind.RANDOM_TICK, -1, 400, 5, 0, false));
		List<ScheduledEntry> schedules = List.of(new ScheduledEntry(100, 7, false, 2, 0), new ScheduledEntry(500, 7, false, 1, 0));
		List<BudEntry> buds = List.of(new BudEntry(200, 9, BudMath.POWERED_IDLE, true));
		List<OverlayMarks.Marker> markers = OverlayMarks.build(events, schedules, buds);

		// 位置の最初に出てきた順: 100, 200, 300, 500（変わらなかった RT の位置 400 は出さない）
		assertEquals(List.of(100L, 200L, 300L, 500L), markers.stream().map(OverlayMarks.Marker::pos).toList());
		OverlayMarks.Marker at100 = markers.get(0);
		assertEquals(List.of(1, 3), at100.order());
		assertEquals(1, at100.schedules().size());
		assertEquals(2, at100.schedules().get(0).remaining());
		assertFalse(at100.random());
		assertNull(at100.bud());
		OverlayMarks.Marker at200 = markers.get(1);
		assertEquals(List.of(2), at200.order());
		assertNotNull(at200.bud());
		assertTrue(at200.bud().viaQc());
		assertTrue(markers.get(2).random());
		assertTrue(markers.get(2).order().isEmpty());
		assertEquals(1, markers.get(3).schedules().size());
	}

	@Test
	void noEventsMeansNoMarkers() {
		assertTrue(OverlayMarks.build(List.of(), List.of(), List.of()).isEmpty());
	}

	@Test
	void circledNumbersUseTheEnclosedDigitsUpToTwenty() {
		assertEquals("\u2460", OverlayMarks.circled(1));
		assertEquals("\u2461", OverlayMarks.circled(2));
		assertEquals("\u2473", OverlayMarks.circled(20));
		assertEquals("(21)", OverlayMarks.circled(21));
		assertEquals("(0)", OverlayMarks.circled(0));
	}

	@Test
	void orderLabelJoinsRepeatedChangesIntoOneLabel() {
		assertEquals("", OverlayMarks.orderLabel(List.of()));
		assertEquals("\u2462", OverlayMarks.orderLabel(List.of(3)));
		assertEquals("\u2460\u2463", OverlayMarks.orderLabel(List.of(1, 4)));
		assertEquals("\u2460\u2461\u2462", OverlayMarks.orderLabel(List.of(1, 2, 3)));
	}

	@Test
	void orderLabelCutsLongListsWithAPlus() {
		assertEquals("\u2460\u2461\u2462+", OverlayMarks.orderLabel(List.of(1, 2, 3, 4)));
		assertEquals("\u2467(21)(22)+", OverlayMarks.orderLabel(List.of(8, 21, 22, 30, 31)));
	}
}
