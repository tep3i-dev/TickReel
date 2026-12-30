package io.github.tep3idev.tickreel;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import io.github.tep3idev.tickreel.FacingMarks.Device;
import io.github.tep3idev.tickreel.FacingMarks.Mark;
import io.github.tep3idev.tickreel.FacingMarks.Point;
import io.github.tep3idev.tickreel.FacingMarks.Segment;

/** 「向き」の矢印と印。向きは Direction#ordinal（0 下・1 上・2 北・3 南・4 西・5 東）。 */
class FacingMarksTest {
	private static final int DOWN = 0;
	private static final int UP = 1;
	private static final int NORTH = 2;
	private static final int SOUTH = 3;
	private static final int WEST = 4;
	private static final int EAST = 5;
	private static final int[] OPPOSITE = {UP, DOWN, SOUTH, NORTH, EAST, WEST};
	private static final int[][] STEP = {{0, -1, 0}, {0, 1, 0}, {0, 0, -1}, {0, 0, 1}, {-1, 0, 0}, {1, 0, 0}};

	@Test
	void repeatersAndComparatorsPointAwayFromTheirFacing() {
		for (Device device : new Device[] {Device.REPEATER, Device.COMPARATOR}) {
			for (int facing = NORTH; facing <= EAST; facing++) {
				assertEquals(new Mark(OPPOSITE[facing], FacingMarks.NONE, delayOf(device)), FacingMarks.of(device, facing, 1), device + " " + facing);
			}
		}
	}

	@Test
	void observersOutputBehindAndMarkTheWatchedFace() {
		for (int facing = DOWN; facing <= EAST; facing++) {
			assertEquals(new Mark(OPPOSITE[facing], facing, 2), FacingMarks.of(Device.OBSERVER, facing, 0), "facing " + facing);
		}
	}

	@Test
	void pistonsDispensersDroppersCraftersAndHoppersPointTheirOwnFacing() {
		for (Device device : new Device[] {Device.PISTON, Device.DISPENSER, Device.DROPPER, Device.CRAFTER}) {
			for (int facing = DOWN; facing <= EAST; facing++) {
				assertEquals(new Mark(facing, FacingMarks.NONE, 0), FacingMarks.of(device, facing, 0), device + " " + facing);
			}
		}
		// ホッパーは下か横だけ
		for (int facing : new int[] {DOWN, NORTH, SOUTH, WEST, EAST}) {
			assertEquals(new Mark(facing, FacingMarks.NONE, 0), FacingMarks.of(Device.HOPPER, facing, 0), "hopper " + facing);
		}
	}

	private static int delayOf(Device device) {
		return device == Device.REPEATER || device == Device.COMPARATOR || device == Device.OBSERVER ? 2 : 0;
	}

	@Test
	void repeaterDelaysAreTwoTicksPerStep() {
		for (int setting = 1; setting <= 4; setting++) {
			assertEquals(setting * 2, FacingMarks.delayTicks(Device.REPEATER, setting));
			assertEquals(setting * 2, FacingMarks.of(Device.REPEATER, NORTH, setting).delay());
		}
		assertEquals("8t", FacingMarks.delayLabel(8));
	}

	@Test
	void comparatorsAndObserversAreTwoTicksAndOthersHaveNoDelay() {
		assertEquals(2, FacingMarks.delayTicks(Device.COMPARATOR, 0));
		assertEquals(2, FacingMarks.delayTicks(Device.OBSERVER, 0));
		for (Device device : new Device[] {Device.PISTON, Device.DISPENSER, Device.DROPPER, Device.HOPPER, Device.CRAFTER}) {
			assertEquals(0, FacingMarks.delayTicks(device, 0), device.toString());
		}
	}

	@Test
	void theDelaySitsOnTheOtherSideOfTheArrowTowardTheTopOfTheScreen() {
		for (int d = NORTH; d <= EAST; d++) {
			Point arrow = FacingMarks.arrow(d).start();
			for (double[] up : new double[][] {{0, 1}, {0, -1}, {1, 0}, {-1, 0}}) {
				Point p = FacingMarks.delayPoint(d, up[0], up[1]);
				// 矢印に直角な向きでは、中心を挟んで反対側
				boolean alongX = STEP[d][0] != 0;
				double arrowSide = alongX ? arrow.z() - 0.5 : arrow.x() - 0.5;
				double side = alongX ? p.z() - 0.5 : p.x() - 0.5;
				assertEquals(-Math.signum(arrowSide) * 0.36, side, 1e-9, "side " + d);
				// 矢印に沿う向きでは、画面の上が分かるときはそちら、左右のときは入力側
				double dot = STEP[d][0] * up[0] + STEP[d][2] * up[1];
				double along = (p.x() - 0.5) * STEP[d][0] + (p.z() - 0.5) * STEP[d][2];
				assertEquals(dot > 0 ? 0.36 : -0.36, along, 1e-9, "along " + d);
			}
		}
	}

	@Test
	void theArrowRunsAlongItsDirection() {
		for (int d = DOWN; d <= EAST; d++) {
			Segment s = FacingMarks.arrow(d);
			double length = FacingMarks.ARROW_END - FacingMarks.ARROW_START;
			assertEquals(STEP[d][0] * length, s.end().x() - s.start().x(), 1e-9, "x " + d);
			assertEquals(STEP[d][1] * length, s.end().y() - s.start().y(), 1e-9, "y " + d);
			assertEquals(STEP[d][2] * length, s.end().z() - s.start().z(), 1e-9, "z " + d);
			assertTrue(new Mark(d, FacingMarks.NONE, 0).vertical() == (d == DOWN || d == UP));
		}
	}

	@Test
	void theArrowStaysClearOfTheDirectionArrow() {
		// 「方向」の矢印はブロックの中心の列（水平向きは下端 + 0.22）。上から見ても（水平の距離）、横から見ても（高さ）離れている
		for (int d = NORTH; d <= EAST; d++) {
			Point start = FacingMarks.arrow(d).start();
			double across = Math.abs(STEP[d][0] != 0 ? start.z() - 0.5 : start.x() - 0.5);
			assertTrue(across >= 0.2, "across " + d + " " + across);
			assertTrue(start.y() - 0.22 >= 0.3, "height " + d);
		}
		for (int d : new int[] {DOWN, UP}) {
			Point start = FacingMarks.arrow(d).start();
			assertEquals(0.2, start.x() - 0.5, 1e-9, "vertical x " + d);
			assertEquals(0.2, start.z() - 0.5, 1e-9, "vertical z " + d);
		}
	}

	@Test
	void theUpDownLabelSitsAcrossTheBlockFromTheVerticalArrow() {
		Point label = FacingMarks.verticalLabel();
		Point arrow = FacingMarks.arrow(UP).start();
		assertEquals(0.4, arrow.x() - label.x(), 1e-9);
		assertEquals(0.4, arrow.z() - label.z(), 1e-9);
	}

	@Test
	void theWatchMarkSitsJustOutsideTheWatchedFace() {
		for (int d = DOWN; d <= EAST; d++) {
			Point p = FacingMarks.watchPoint(d);
			assertEquals(0.5 + STEP[d][0] * 0.52, p.x(), 1e-9);
			assertEquals(0.5 + STEP[d][1] * 0.52, p.y(), 1e-9);
			assertEquals(0.5 + STEP[d][2] * 0.52, p.z(), 1e-9);
		}
	}
}
