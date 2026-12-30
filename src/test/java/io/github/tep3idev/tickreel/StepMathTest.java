package io.github.tep3idev.tickreel;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;

class StepMathTest {
	@Test
	void clampStepsKeepsRange() {
		assertEquals(1, StepMath.clampSteps(1));
		assertEquals(10, StepMath.clampSteps(10));
		assertEquals(StepMath.MAX_STEPS, StepMath.clampSteps(StepMath.MAX_STEPS));
	}

	@Test
	void clampStepsFixesOutOfRange() {
		assertEquals(1, StepMath.clampSteps(0));
		assertEquals(1, StepMath.clampSteps(-5));
		assertEquals(StepMath.MAX_STEPS, StepMath.clampSteps(Integer.MAX_VALUE));
	}

	@Test
	void actionIdRoundTrips() {
		for (StepAction action : StepAction.values()) {
			assertEquals(action, StepAction.fromId(action.id()));
		}
	}

	@Test
	void unknownActionIdIsNull() {
		assertNull(StepAction.fromId(-1));
		assertNull(StepAction.fromId(99));
	}

	@Test
	void clampRadiusAndHistory() {
		assertEquals(1, StepMath.clampRadius(0));
		assertEquals(StepMath.DEFAULT_RADIUS, StepMath.clampRadius(StepMath.DEFAULT_RADIUS));
		assertEquals(StepMath.MAX_RADIUS, StepMath.clampRadius(1000));
		assertEquals(1, StepMath.clampHistory(-1));
		assertEquals(StepMath.DEFAULT_HISTORY, StepMath.clampHistory(StepMath.DEFAULT_HISTORY));
		assertEquals(StepMath.MAX_HISTORY, StepMath.clampHistory(Integer.MAX_VALUE));
	}

	@Test
	void memoryLimitIsClampedAndConvertedToBytes() {
		assertEquals(StepMath.MIN_MEMORY_MB, StepMath.clampMemoryMb(0));
		assertEquals(256, StepMath.clampMemoryMb(256));
		assertEquals(StepMath.MAX_MEMORY_MB, StepMath.clampMemoryMb(Integer.MAX_VALUE));
		assertEquals(256L * 1024 * 1024, StepMath.memoryBytes(StepMath.DEFAULT_MEMORY_MB));
		// int に収まらない大きさでも溢れない
		assertEquals(16384L * 1024 * 1024, StepMath.memoryBytes(StepMath.MAX_MEMORY_MB));
	}
}
