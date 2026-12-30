package io.github.tep3idev.tickreel;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class DisplayModeTest {
	@Test
	void eightModesInTheOrderOfAltDigits() {
		DisplayMode[] all = DisplayMode.values();
		assertEquals(8, all.length);
		assertEquals(DisplayMode.POWER, DisplayMode.byNumber(1));
		assertEquals(DisplayMode.DIRECTION, DisplayMode.byNumber(2));
		assertEquals(DisplayMode.ORDER, DisplayMode.byNumber(3));
		assertEquals(DisplayMode.FLOW, DisplayMode.byNumber(4));
		assertEquals(DisplayMode.SCHEDULE, DisplayMode.byNumber(5));
		assertEquals(DisplayMode.RANDOM, DisplayMode.byNumber(6));
		assertEquals(DisplayMode.BUD, DisplayMode.byNumber(7));
		assertEquals(DisplayMode.FACING, DisplayMode.byNumber(8));
		for (DisplayMode mode : all) {
			assertEquals(mode.ordinal() + 1, mode.number());
			assertSame(mode, DisplayMode.byId(mode.id()));
		}
		assertNull(DisplayMode.byNumber(0));
		assertNull(DisplayMode.byNumber(9));
		assertNull(DisplayMode.byId("nope"));
	}

	@Test
	void allModesAreImplementedAndOnlyUpdatesAndFacingAreOffByDefault() {
		for (DisplayMode mode : DisplayMode.values()) {
			assertTrue(mode.implemented(), mode.id());
			assertEquals(mode != DisplayMode.FLOW && mode != DisplayMode.FACING, mode.defaultOn(), mode.id());
		}
	}

	@Test
	void aConfigFileWithoutFacingKeepsItOff() {
		StepConfig old = new com.google.gson.Gson().fromJson("{\"displayModes\":{\"power\":false,\"flow\":true}}", StepConfig.class);
		assertFalse(old.modeOn(DisplayMode.FACING));
		assertFalse(old.modeOn(DisplayMode.POWER));
		assertTrue(old.modeOn(DisplayMode.FLOW));
	}

	@Test
	void barCornerMirrorKeepsTheSideOfTheScreenTopOrBottom() {
		assertEquals(BarCorner.BOTTOM_LEFT, BarCorner.BOTTOM_RIGHT.mirrorH());
		assertEquals(BarCorner.BOTTOM_RIGHT, BarCorner.BOTTOM_LEFT.mirrorH());
		assertEquals(BarCorner.TOP_LEFT, BarCorner.TOP_RIGHT.mirrorH());
		assertEquals(BarCorner.TOP_RIGHT, BarCorner.TOP_LEFT.mirrorH());
	}
}
