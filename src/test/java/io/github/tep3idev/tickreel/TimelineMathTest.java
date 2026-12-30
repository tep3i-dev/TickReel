package io.github.tep3idev.tickreel;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class TimelineMathTest {
	@Test
	void valueAndTickRoundTrip() {
		for (long tick = 100; tick <= 700; tick++) {
			assertEquals(tick, TimelineMath.toTick(TimelineMath.toValue(tick, 100, 700), 100, 700));
		}
	}

	@Test
	void valueEnds() {
		assertEquals(0.0, TimelineMath.toValue(100, 100, 700));
		assertEquals(1.0, TimelineMath.toValue(700, 100, 700));
		assertEquals(0.5, TimelineMath.toValue(400, 100, 700));
		assertEquals(0.0, TimelineMath.toValue(50, 100, 700));
		assertEquals(1.0, TimelineMath.toValue(900, 100, 700));
	}

	@Test
	void emptyRange() {
		assertEquals(1.0, TimelineMath.toValue(5, 5, 5));
		assertEquals(5, TimelineMath.toTick(0.7, 5, 5));
	}

	@Test
	void tickClamped() {
		assertEquals(100, TimelineMath.toTick(-1.0, 100, 700));
		assertEquals(700, TimelineMath.toTick(2.0, 100, 700));
		assertEquals(400, TimelineMath.toTick(0.5, 100, 700));
	}

	@Test
	void delta() {
		assertEquals(-30, TimelineMath.delta(500, 470));
		assertEquals(12, TimelineMath.delta(500, 512));
		assertEquals(0, TimelineMath.delta(500, 500));
	}

	@Test
	void parseSteps() {
		assertEquals(25, TimelineMath.parseSteps(" 25 "));
		assertEquals(-1, TimelineMath.parseSteps(""));
		assertEquals(-1, TimelineMath.parseSteps("0"));
		assertEquals(-1, TimelineMath.parseSteps("-3"));
		assertEquals(-1, TimelineMath.parseSteps("abc"));
		assertEquals(StepMath.MAX_STEPS, TimelineMath.parseSteps("99999999999"));
	}
}
