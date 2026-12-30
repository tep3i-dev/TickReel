package io.github.tep3idev.tickreel;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class PlaybackClockTest {
	private static final double[] SPEEDS = {0.25, 0.5, 1, 2, 5, 10, 20};

	/** n サーバー tick 回して、動いた frame の数を返す。 */
	private static int run(PlaybackClock clock, int ticks) {
		int frames = 0;
		for (int i = 0; i < ticks; i++) {
			if (clock.tick(false) != PlaybackClock.Due.NONE) {
				frames++;
			}
		}
		return frames;
	}

	@Test
	void speedStepsAreTheSevenDocumentedValues() {
		assertEquals(SPEEDS.length, PlaybackClock.SPEED_COUNT);
		for (int i = 0; i < SPEEDS.length; i++) {
			assertEquals(SPEEDS[i], PlaybackClock.speed(i));
			assertEquals(i, PlaybackClock.indexOf(SPEEDS[i]));
		}
		assertEquals(-1, PlaybackClock.indexOf(3));
		assertEquals(-1, PlaybackClock.indexOf(0.3));
	}

	@Test
	void indexIsClamped() {
		assertEquals(0, PlaybackClock.clampIndex(-3));
		assertEquals(PlaybackClock.SPEED_COUNT - 1, PlaybackClock.clampIndex(99));
		PlaybackClock clock = new PlaybackClock();
		clock.setSpeedIndex(99);
		assertEquals(20.0, clock.speed());
		clock.setSpeedIndex(-1);
		assertEquals(0.25, clock.speed());
	}

	@Test
	void formatsSpeeds() {
		assertEquals("0.25", PlaybackClock.format(0));
		assertEquals("0.5", PlaybackClock.format(1));
		assertEquals("1", PlaybackClock.format(2));
		assertEquals("20", PlaybackClock.format(6));
	}

	@Test
	void startsStopped() {
		PlaybackClock clock = new PlaybackClock();
		assertEquals(PlaybackClock.Mode.STOPPED, clock.mode());
		assertEquals(PlaybackClock.DEFAULT_SPEED_INDEX, clock.speedIndex());
		assertEquals(0, run(clock, 200));
	}

	@Test
	void speed20MovesOneFramePerServerTick() {
		PlaybackClock clock = new PlaybackClock();
		clock.setSpeedIndex(6);
		clock.start(PlaybackClock.Mode.FORWARD);
		for (int i = 0; i < 100; i++) {
			assertEquals(PlaybackClock.Due.FORWARD, clock.tick(false));
		}
	}

	@Test
	void everySpeedMovesExactlySpeedTimesFourFramesPer80Ticks() {
		// 80 サーバー tick（4 秒）に、速度（tick/秒）× 4 frame。小数の誤差で 1 つずれたりしない
		for (int i = 0; i < SPEEDS.length; i++) {
			PlaybackClock clock = new PlaybackClock();
			clock.setSpeedIndex(i);
			clock.start(PlaybackClock.Mode.FORWARD);
			assertEquals((int) (SPEEDS[i] * 4), run(clock, 80), "speed " + SPEEDS[i]);
			assertEquals((int) (SPEEDS[i] * 4), run(clock, 80), "speed " + SPEEDS[i] + " (second 80 ticks)");
		}
	}

	@Test
	void firstFrameComesRightAfterStarting() {
		// 一番遅い速度でも、押してすぐ最初の 1 frame が動く（その次は 4 秒後）
		PlaybackClock clock = new PlaybackClock();
		clock.setSpeedIndex(0);
		clock.start(PlaybackClock.Mode.FORWARD);
		assertEquals(PlaybackClock.Due.FORWARD, clock.tick(false));
		for (int i = 0; i < 79; i++) {
			assertEquals(PlaybackClock.Due.NONE, clock.tick(false));
		}
		assertEquals(PlaybackClock.Due.FORWARD, clock.tick(false));
	}

	@Test
	void speed10AlternatesEveryOtherTick() { // 始めた最初の tick で 1 frame 動き、その後は 1 tick おき
		PlaybackClock clock = new PlaybackClock();
		clock.setSpeedIndex(5);
		clock.start(PlaybackClock.Mode.FORWARD);
		assertEquals(PlaybackClock.Due.FORWARD, clock.tick(false));
		assertEquals(PlaybackClock.Due.NONE, clock.tick(false));
		assertEquals(PlaybackClock.Due.FORWARD, clock.tick(false));
		assertEquals(PlaybackClock.Due.NONE, clock.tick(false));
	}

	@Test
	void reverseReturnsBackAndForwardReturnsForward() {
		PlaybackClock clock = new PlaybackClock();
		clock.setSpeedIndex(6);
		clock.start(PlaybackClock.Mode.REVERSE);
		assertEquals(PlaybackClock.Due.BACK, clock.tick(false));
		clock.start(PlaybackClock.Mode.FORWARD);
		assertEquals(PlaybackClock.Due.FORWARD, clock.tick(false));
	}

	@Test
	void reverseStopsByItselfAtTheOldestRecord() {
		PlaybackClock clock = new PlaybackClock();
		clock.setSpeedIndex(6);
		clock.start(PlaybackClock.Mode.REVERSE);
		assertEquals(PlaybackClock.Due.BACK, clock.tick(false));
		// 1 frame 戻した結果、一番古い位置に着いた: 次の tick を待たずに止める
		assertTrue(clock.settle(true));
		assertEquals(PlaybackClock.Mode.STOPPED, clock.mode());
		assertEquals(PlaybackClock.Due.NONE, clock.tick(true));
	}

	@Test
	void reverseAtTheOldestRecordDoesNotMoveAtAll() {
		PlaybackClock clock = new PlaybackClock();
		clock.start(PlaybackClock.Mode.REVERSE);
		assertEquals(PlaybackClock.Due.NONE, clock.tick(true));
		assertEquals(PlaybackClock.Mode.STOPPED, clock.mode());
	}

	@Test
	void forwardDoesNotStopAtTheOldestRecord() {
		// 前へ進む再生は、一番古い位置にいても止まらない（先端を越えても計算しながら続く）
		PlaybackClock clock = new PlaybackClock();
		clock.setSpeedIndex(6);
		clock.start(PlaybackClock.Mode.FORWARD);
		assertFalse(clock.settle(true));
		assertEquals(PlaybackClock.Due.FORWARD, clock.tick(true));
		assertEquals(PlaybackClock.Mode.FORWARD, clock.mode());
	}

	@Test
	void stopClearsTheState() {
		PlaybackClock clock = new PlaybackClock();
		clock.setSpeedIndex(2);
		clock.start(PlaybackClock.Mode.FORWARD);
		run(clock, 7);
		clock.stop();
		assertEquals(PlaybackClock.Mode.STOPPED, clock.mode());
		assertEquals(0, run(clock, 100));
		// 止めても速度の段階は残る
		assertEquals(2, clock.speedIndex());
	}

	@Test
	void changingSpeedWhilePlayingTakesEffectWithoutBursts() {
		PlaybackClock clock = new PlaybackClock();
		clock.setSpeedIndex(0);
		clock.start(PlaybackClock.Mode.FORWARD);
		run(clock, 1); // 最初の 1 frame
		clock.setSpeedIndex(6); // 20 tick/秒へ
		// 以降は毎 tick 1 frame（溜まっていた量で 2 frame 一度には動かない）
		for (int i = 0; i < 10; i++) {
			assertEquals(PlaybackClock.Due.FORWARD, clock.tick(false));
		}
	}

	@Test
	void modeIdRoundTrips() {
		for (PlaybackClock.Mode mode : PlaybackClock.Mode.values()) {
			assertEquals(mode, PlaybackClock.Mode.fromId(mode.id()));
		}
		assertEquals(PlaybackClock.Mode.STOPPED, PlaybackClock.Mode.fromId(99));
	}
}
