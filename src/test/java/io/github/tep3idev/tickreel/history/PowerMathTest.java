package io.github.tep3idev.tickreel.history;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

/** 段 7: 通電・方向の純粋な計算。向きは Direction#ordinal（0 DOWN・1 UP・2 NORTH・3 SOUTH・4 WEST・5 EAST）の順。 */
class PowerMathTest {
	private static final int DOWN = 0;
	private static final int UP = 1;
	private static final int NORTH = 2;
	private static final int SOUTH = 3;
	private static final int WEST = 4;
	private static final int EAST = 5;

	@Test
	void oppositeFlipsTheLowestBit() {
		assertEquals(UP, PowerMath.opposite(DOWN));
		assertEquals(DOWN, PowerMath.opposite(UP));
		assertEquals(SOUTH, PowerMath.opposite(NORTH));
		assertEquals(NORTH, PowerMath.opposite(SOUTH));
		assertEquals(EAST, PowerMath.opposite(WEST));
		assertEquals(WEST, PowerMath.opposite(EAST));
	}

	@Test
	void repeaterOutputsOppositeToTheSideItIsAskedFrom() {
		// リピーター（FACING = NORTH = 入力側）は、NORTH を聞かれたときだけ値を返す。出力は反対の SOUTH 側
		int[] signals = new int[6];
		signals[NORTH] = 15;
		assertEquals(15, PowerMath.outputLevel(signals));
		assertEquals(PowerMath.dirBit(SOUTH), PowerMath.outputDirs(signals));
		assertTrue(PowerMath.hasDir(PowerMath.outputDirs(signals), SOUTH));
		assertFalse(PowerMath.hasDir(PowerMath.outputDirs(signals), NORTH));
	}

	@Test
	void torchOutputsToEverythingExceptTheBlockItIsOn() {
		// 床のトーチ: getSignal は UP を聞かれたとき（= 下にある、付いているブロックへ出すとき）だけ 0、ほかは 15
		int[] signals = {15, 0, 15, 15, 15, 15};
		assertEquals(15, PowerMath.outputLevel(signals));
		int dirs = PowerMath.outputDirs(signals);
		assertFalse(PowerMath.hasDir(dirs, DOWN));
		assertTrue(PowerMath.hasDir(dirs, UP));
		assertTrue(PowerMath.hasDir(dirs, NORTH));
		assertEquals(5, Integer.bitCount(dirs));
	}

	@Test
	void offSourceHasNoLevelAndNoDirs() {
		int[] signals = new int[6];
		assertEquals(0, PowerMath.outputLevel(signals));
		assertEquals(0, PowerMath.outputDirs(signals));
	}

	@Test
	void strongPowerWinsOverWeak() {
		assertEquals(PowerMath.STRONG, PowerMath.poweredKind(15, 15));
		assertEquals(15, PowerMath.poweredLevel(15, 15));
		assertEquals(PowerMath.STRONG, PowerMath.poweredKind(3, 14));
		assertEquals(3, PowerMath.poweredLevel(3, 14));
	}

	@Test
	void weakPowerIsTheBestNeighborSignalWithoutDirectPower() {
		assertEquals(PowerMath.WEAK, PowerMath.poweredKind(0, 9));
		assertEquals(9, PowerMath.poweredLevel(0, 9));
	}

	@Test
	void unpoweredBlockIsNotReported() {
		assertEquals(-1, PowerMath.poweredKind(0, 0));
	}

	@Test
	void receiverIsAKindOfItsOwnAfterTheConductorKinds() {
		assertEquals(4, PowerMath.RECEIVER);
		assertTrue(PowerMath.RECEIVER > PowerMath.WEAK);
		// 同じ位置なら種類の順（WIRE < SOURCE < STRONG < WEAK < RECEIVER）。位置の順に並ぶ
		List<PowerEntry> entries = new ArrayList<>();
		entries.add(new PowerEntry(20, 1, PowerMath.RECEIVER, 15, 0));
		entries.add(new PowerEntry(10, 1, PowerMath.RECEIVER, 7, 0));
		entries.add(new PowerEntry(10, 1, PowerMath.WEAK, 7, 0));
		List<PowerEntry> sorted = PowerMath.sortedAndLimited(entries, 10);
		assertEquals(List.of(PowerMath.WEAK, PowerMath.RECEIVER, PowerMath.RECEIVER), sorted.stream().map(PowerEntry::kind).toList());
		assertEquals(List.of(10L, 10L, 20L), sorted.stream().map(PowerEntry::pos).toList());
	}

	@Test
	void entriesAreSortedByPositionThenKindAndLimited() {
		List<PowerEntry> entries = new ArrayList<>();
		entries.add(new PowerEntry(30, 1, PowerMath.WIRE, 1, 0));
		entries.add(new PowerEntry(10, 1, PowerMath.STRONG, 15, 0));
		entries.add(new PowerEntry(10, 1, PowerMath.WIRE, 2, 0));
		entries.add(new PowerEntry(20, 1, PowerMath.WIRE, 3, 0));
		List<PowerEntry> sorted = PowerMath.sortedAndLimited(entries, 10);
		assertEquals(List.of(10L, 10L, 20L, 30L), sorted.stream().map(PowerEntry::pos).toList());
		assertEquals(PowerMath.WIRE, sorted.get(0).kind());
		assertEquals(PowerMath.STRONG, sorted.get(1).kind());
		// 上限を超えたら位置の小さい側から残す
		assertEquals(List.of(10L, 10L), PowerMath.sortedAndLimited(entries, 2).stream().map(PowerEntry::pos).toList());
	}
}
