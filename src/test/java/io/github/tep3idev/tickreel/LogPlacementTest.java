package io.github.tep3idev.tickreel;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class LogPlacementTest {
	@Test
	void noHorizontalOverlapKeepsTheEdge() {
		// 640x360、バーは右下、ログは左下
		LogPlacement p = LogPlacement.of(360, true, 6, 230, 354, 364, 254, 270, 100, 40, false);
		assertEquals(354, p.y() + p.h());
		assertEquals(15, p.lines());
		assertTrue(p.footer());
		assertEquals(25, p.maxScroll());
	}

	@Test
	void overlapMovesAboveABottomBar() {
		// 320x240、持ち上げた下のバー（y = 64）
		LogPlacement p = LogPlacement.of(240, true, 6, 120, 164, 60, 64, 254, 100, 40, false);
		assertTrue(p.y() >= 0 && p.y() + p.h() <= 64);
		assertEquals(2, p.lines());
		assertEquals(38, p.maxScroll());
	}

	@Test
	void overlapMovesBelowATopBar() {
		LogPlacement p = LogPlacement.of(240, false, 6, 120, 164, 60, 6, 254, 100, 40, false);
		assertTrue(p.y() >= 106);
		assertTrue(p.y() + p.h() <= 164);
		assertTrue(p.lines() > 0);
	}

	@Test
	void onlyTheHeaderWhenThereIsNoRoom() {
		LogPlacement p = LogPlacement.of(240, true, 6, 120, 164, 60, 24, 254, 140, 40, false);
		assertEquals(LogPlacement.HEADER_H, p.h());
		assertEquals(0, p.lines());
		assertEquals(0, p.maxScroll());
		assertTrue(p.y() >= 0 && p.y() + p.h() <= 24);
	}

	@Test
	void foldedIsOnlyTheHeader() {
		LogPlacement p = LogPlacement.of(240, true, 6, 120, 164, 60, 64, 254, 100, 40, true);
		assertEquals(LogPlacement.HEADER_H, p.h());
		assertEquals(64 - 4, p.y() + p.h());
	}
}
