package io.github.tep3idev.tickreel;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

import io.github.tep3idev.tickreel.history.PowerEntry;
import io.github.tep3idev.tickreel.history.PowerMath;

/** 段 7: 「方向」の矢印（通電のデータから）。向きは Direction#ordinal（0 下・1 上・2 北・3 南・4 西・5 東）。 */
class PowerLinesTest {
	private static PowerEntry wire(int x, int y, int z, int level) {
		return new PowerEntry(PosMath.pack(x, y, z), 1, PowerMath.WIRE, level, 0);
	}

	private static PowerEntry source(int x, int y, int z, int level, int dirs) {
		return new PowerEntry(PosMath.pack(x, y, z), 2, PowerMath.SOURCE, level, dirs);
	}

	@Test
	void wiresFlowFromTheStrongerSideToTheWeakerSide() {
		PowerLines.Result r = PowerLines.build(List.of(wire(1, 0, 0, 15), wire(2, 0, 0, 14), wire(3, 0, 0, 13)));
		assertEquals(List.of(
				new PowerLines.Arrow(PosMath.pack(1, 0, 0), PosMath.pack(2, 0, 0)),
				new PowerLines.Arrow(PosMath.pack(2, 0, 0), PosMath.pack(3, 0, 0))), r.wireFlows());
		assertTrue(r.outputs().isEmpty());
		assertTrue(r.radiating().isEmpty());
	}

	@Test
	void wiresOfTheSameStrengthOrFarApartInStrengthHaveNoArrow() {
		// 同じ強さ・差が 2 以上は、つながったワイヤーではありえない（別の配線・段差で切れている）
		assertTrue(PowerLines.build(List.of(wire(1, 0, 0, 15), wire(2, 0, 0, 15))).wireFlows().isEmpty());
		assertTrue(PowerLines.build(List.of(wire(1, 0, 0, 15), wire(2, 0, 0, 12))).wireFlows().isEmpty());
	}

	@Test
	void deadWiresHaveNoArrowsAndAnArrowNeverPointsToAStrongerWire() {
		assertTrue(PowerLines.build(List.of(wire(1, 0, 0, 0), wire(2, 0, 0, 0))).wireFlows().isEmpty());
		PowerLines.Result r = PowerLines.build(List.of(wire(1, 0, 0, 14), wire(2, 0, 0, 15)));
		assertEquals(List.of(new PowerLines.Arrow(PosMath.pack(2, 0, 0), PosMath.pack(1, 0, 0))), r.wireFlows());
	}

	@Test
	void wiresOnASlopeAreConnectedOneStepUpAndDown() {
		PowerLines.Result r = PowerLines.build(List.of(wire(1, 0, 0, 15), wire(2, 1, 0, 14), wire(3, 0, 0, 13)));
		assertEquals(List.of(
				new PowerLines.Arrow(PosMath.pack(1, 0, 0), PosMath.pack(2, 1, 0)),
				new PowerLines.Arrow(PosMath.pack(2, 1, 0), PosMath.pack(3, 0, 0))), r.wireFlows());
	}

	@Test
	void aRepeaterGetsOneArrowInItsOutputDirection() {
		// 東へ出すリピーター（dirs の bit 5）
		PowerLines.Result r = PowerLines.build(List.of(source(5, 0, 0, 15, PowerMath.dirBit(5))));
		assertEquals(List.of(new PowerLines.Arrow(PosMath.pack(5, 0, 0), PosMath.pack(6, 0, 0))), r.outputs());
		assertTrue(r.radiating().isEmpty());
	}

	@Test
	void sourcesThatRadiateInManyDirectionsGetARingNotArrows() {
		int torchDirs = PowerMath.ALL_DIRS & ~PowerMath.dirBit(0);
		PowerLines.Result r = PowerLines.build(List.of(source(9, 0, 3, 15, torchDirs), source(0, 0, 0, 15, PowerMath.ALL_DIRS)));
		assertTrue(r.outputs().isEmpty());
		assertEquals(List.of(PosMath.pack(9, 0, 3), PosMath.pack(0, 0, 0)), r.radiating());
	}

	@Test
	void sourcesThatAreOffOrOutputNowhereGetNothing() {
		PowerLines.Result r = PowerLines.build(List.of(source(1, 0, 0, 0, 0), source(2, 0, 0, 15, 0)));
		assertTrue(r.outputs().isEmpty());
		assertTrue(r.radiating().isEmpty());
	}

	@Test
	void markableDropsOffSourcesAndBlocksUnderWires() {
		PowerEntry live = wire(1, 5, 0, 15);
		PowerEntry under = new PowerEntry(PosMath.pack(1, 4, 0), 3, PowerMath.STRONG, 15, 0);
		PowerEntry besideRepeater = new PowerEntry(PosMath.pack(8, 5, 0), 3, PowerMath.STRONG, 15, 0);
		PowerEntry weakNearby = new PowerEntry(PosMath.pack(9, 5, 0), 3, PowerMath.WEAK, 14, 0);
		PowerEntry offLever = source(2, 5, 0, 0, 0);
		PowerEntry onRepeater = source(3, 5, 0, 15, PowerMath.dirBit(5));
		PowerEntry lamp = new PowerEntry(PosMath.pack(1, 5, 5), 4, PowerMath.RECEIVER, 15, 0);
		List<PowerEntry> all = List.of(under, live, offLever, onRepeater, besideRepeater, weakNearby, lamp);
		assertEquals(List.of(live, onRepeater, besideRepeater, weakNearby, lamp), PowerLines.markable(all));
	}

	@Test
	void poweredBlocksAreNotPartOfTheArrows() {
		PowerLines.Result r = PowerLines.build(List.of(
				new PowerEntry(PosMath.pack(1, 0, 0), 3, PowerMath.STRONG, 15, 0),
				new PowerEntry(PosMath.pack(2, 0, 0), 3, PowerMath.WEAK, 14, 0),
				new PowerEntry(PosMath.pack(3, 0, 0), 4, PowerMath.RECEIVER, 15, 0)));
		assertTrue(r.wireFlows().isEmpty() && r.outputs().isEmpty() && r.radiating().isEmpty());
	}
}
