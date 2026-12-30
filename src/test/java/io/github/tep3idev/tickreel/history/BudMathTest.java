package io.github.tep3idev.tickreel.history;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

class BudMathTest {
	@Test
	void consistentStatesAreNotBud() {
		assertEquals(BudMath.NONE, BudMath.judge(true, true, true, false));
		assertEquals(BudMath.NONE, BudMath.judge(false, false, true, false));
	}

	@Test
	void poweredButIdleIsBud() {
		assertEquals(BudMath.POWERED_IDLE, BudMath.judge(true, false, true, false));
	}

	@Test
	void unpoweredButStillActiveIsBud() {
		assertEquals(BudMath.UNPOWERED_ACTIVE, BudMath.judge(false, true, true, false));
		// 動けるかどうか（押す先が詰まっているか）は、戻る側には関係しない
		assertEquals(BudMath.UNPOWERED_ACTIVE, BudMath.judge(false, true, false, false));
	}

	@Test
	void pistonBlockedByItsStructureIsAnormalWait() {
		// 受電しているが、押す先が詰まっていて動けない（obsidian・押せる数の上限など）。BUD ではない
		assertEquals(BudMath.NONE, BudMath.judge(true, false, false, false));
	}

	@Test
	void inMotionIsNeverJudged() {
		assertEquals(BudMath.NONE, BudMath.judge(true, false, true, true));
		assertEquals(BudMath.NONE, BudMath.judge(false, true, true, true));
	}

	@Test
	void viaQcMeansPoweredOnlyThroughQuasiConnectivity() {
		assertTrue(BudMath.viaQc(true, false));
		assertFalse(BudMath.viaQc(true, true));
		assertFalse(BudMath.viaQc(false, false));
	}

	@Test
	void newEntryIsFoundOnlyWhenPositionAndKindAreNew() {
		BudEntry piston = new BudEntry(100L, 1, BudMath.POWERED_IDLE, true);
		BudEntry other = new BudEntry(200L, 1, BudMath.POWERED_IDLE, false);
		assertFalse(BudMath.hasNewEntry(List.of(), List.of(piston)));
		assertTrue(BudMath.hasNewEntry(List.of(piston), List.of()));
		// 続いている BUD は「始まり」ではない
		assertFalse(BudMath.hasNewEntry(List.of(piston), List.of(piston)));
		assertTrue(BudMath.hasNewEntry(List.of(piston, other), List.of(piston)));
		// 同じ位置でも種類が変われば新しい
		assertTrue(BudMath.hasNewEntry(List.of(new BudEntry(100L, 1, BudMath.UNPOWERED_ACTIVE, false)), List.of(piston)));
	}

	@Test
	void trackMarksCombineBits() {
		assertEquals(0, TrackMarks.of(false, false, false));
		assertEquals(TrackMarks.CHANGE | TrackMarks.BUD, TrackMarks.of(true, false, true));
		assertEquals(TrackMarks.CHANGE | TrackMarks.RANDOM | TrackMarks.BUD, TrackMarks.of(true, true, true));
	}
}
