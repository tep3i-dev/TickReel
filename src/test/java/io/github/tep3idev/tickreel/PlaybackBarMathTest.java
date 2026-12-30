package io.github.tep3idev.tickreel;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class PlaybackBarMathTest {
	@Test
	void badgeDistinguishesTraceAndComputeByTip() {
		assertEquals(PlaybackBarMath.Badge.TRACE, PlaybackBarMath.badge(PlaybackClock.Mode.FORWARD, 10, 20));
		assertEquals(PlaybackBarMath.Badge.COMPUTE, PlaybackBarMath.badge(PlaybackClock.Mode.FORWARD, 20, 20));
		assertEquals(PlaybackBarMath.Badge.COMPUTE, PlaybackBarMath.badge(PlaybackClock.Mode.FORWARD, 25, 25));
	}

	@Test
	void badgeReverseIgnoresPosition() {
		assertEquals(PlaybackBarMath.Badge.REVERSE, PlaybackBarMath.badge(PlaybackClock.Mode.REVERSE, 10, 20));
		assertEquals(PlaybackBarMath.Badge.REVERSE, PlaybackBarMath.badge(PlaybackClock.Mode.REVERSE, 20, 20));
	}

	@Test
	void badgePausedIgnoresPosition() {
		assertEquals(PlaybackBarMath.Badge.PAUSED, PlaybackBarMath.badge(PlaybackClock.Mode.STOPPED, 19, 20));
		assertEquals(PlaybackBarMath.Badge.PAUSED, PlaybackBarMath.badge(PlaybackClock.Mode.STOPPED, 20, 20));
	}

	@Test
	void viewEndLeavesRoomBeyondTheTip() {
		// 記録が短いときは先端の 12 tick 先まで
		assertEquals(112, PlaybackBarMath.viewEnd(100, 100));
		assertEquals(112, PlaybackBarMath.viewEnd(95, 100));
		// 長いときは記録の長さの 22%（切り上げ）
		assertEquals(600 + 132, PlaybackBarMath.viewEnd(0, 600));
		assertEquals(1000 + 220, PlaybackBarMath.viewEnd(0, 1000));
		assertEquals(1001 + 221, PlaybackBarMath.viewEnd(0, 1001));
	}

	@Test
	void fractionIsClampedToTheTrack() {
		assertEquals(0.0, PlaybackBarMath.fraction(0, 0, 100));
		assertEquals(0.5, PlaybackBarMath.fraction(50, 0, 100));
		assertEquals(1.0, PlaybackBarMath.fraction(100, 0, 100));
		assertEquals(0.0, PlaybackBarMath.fraction(-5, 0, 100));
		assertEquals(1.0, PlaybackBarMath.fraction(500, 0, 100));
		assertEquals(0.0, PlaybackBarMath.fraction(7, 10, 10));
	}

	@Test
	void pixelRoundsToTheTrackWidth() {
		assertEquals(0, PlaybackBarMath.pixel(0, 0, 100, 200));
		assertEquals(100, PlaybackBarMath.pixel(50, 0, 100, 200));
		assertEquals(200, PlaybackBarMath.pixel(100, 0, 100, 200));
		// 先端は表示の右端より必ず手前
		long oldest = 0;
		long tip = 600;
		assertEquals(true, PlaybackBarMath.pixel(tip, oldest, PlaybackBarMath.viewEnd(oldest, tip), 200) < 200);
	}

	@Test
	void tickAtIsTheInverseOfPixel() {
		long oldest = 1000;
		long tip = 1600;
		long viewEnd = PlaybackBarMath.viewEnd(oldest, tip);
		int w = 220;
		assertEquals(oldest, PlaybackBarMath.tickAt(0, w, oldest, viewEnd));
		assertEquals(viewEnd, PlaybackBarMath.tickAt(w, w, oldest, viewEnd));
		// 表示した位置から戻すと、トラックの 1 ピクセル（約 3 tick）以内で元に戻る
		double perPixel = (viewEnd - oldest) / (double) w;
		for (long tick = oldest; tick <= viewEnd; tick += 37) {
			int px = PlaybackBarMath.pixel(tick, oldest, viewEnd, w);
			assertEquals(true, Math.abs(PlaybackBarMath.tickAt(px, w, oldest, viewEnd) - tick) <= Math.ceil(perPixel));
		}
	}

	@Test
	void tickAtClampsToTheTrack() {
		assertEquals(0, PlaybackBarMath.tickAt(-30, 100, 0, 50));
		assertEquals(50, PlaybackBarMath.tickAt(500, 100, 0, 50));
		assertEquals(25, PlaybackBarMath.tickAt(50, 100, 0, 50));
		// 幅 0・範囲 0 でも落ちない
		assertEquals(7, PlaybackBarMath.tickAt(10, 0, 7, 50));
		assertEquals(7, PlaybackBarMath.tickAt(10, 100, 7, 7));
	}

	@Test
	void tickAtReachesBeyondTheTip() {
		long oldest = 0;
		long tip = 100;
		long viewEnd = PlaybackBarMath.viewEnd(oldest, tip); // 122
		int w = 244;
		// 右端付近は先端より右の tick になる
		assertEquals(true, PlaybackBarMath.tickAt(w - 2, w, oldest, viewEnd) > tip);
		assertEquals(true, PlaybackBarMath.tickAt(PlaybackBarMath.pixel(tip, oldest, viewEnd, w) - 3, w, oldest, viewEnd) <= tip);
	}

	@Test
	void shiftSpeedStopsAtTheEnds() {
		assertEquals(4, PlaybackBarMath.shiftSpeed(3, 1));
		assertEquals(2, PlaybackBarMath.shiftSpeed(3, -1));
		assertEquals(0, PlaybackBarMath.shiftSpeed(0, -1));
		assertEquals(PlaybackClock.SPEED_COUNT - 1, PlaybackBarMath.shiftSpeed(PlaybackClock.SPEED_COUNT - 1, 1));
	}

	@Test
	void stepCountIsTenWithShift() {
		assertEquals(1, PlaybackBarMath.stepCount(false));
		assertEquals(10, PlaybackBarMath.stepCount(true));
	}

	@Test
	void cornerFromIdFallsBackToBottomRight() {
		assertEquals(BarCorner.TOP_LEFT, BarCorner.fromId("tl"));
		assertEquals(BarCorner.TOP_RIGHT, BarCorner.fromId("TR"));
		assertEquals(BarCorner.BOTTOM_LEFT, BarCorner.fromId(" bl "));
		assertEquals(BarCorner.BOTTOM_RIGHT, BarCorner.fromId("br"));
		assertEquals(BarCorner.BOTTOM_RIGHT, BarCorner.fromId("center"));
		assertEquals(BarCorner.BOTTOM_RIGHT, BarCorner.fromId(null));
	}

	@Test
	void cornerSides() {
		assertEquals(true, BarCorner.TOP_RIGHT.isRight());
		assertEquals(false, BarCorner.TOP_RIGHT.isBottom());
		assertEquals(false, BarCorner.BOTTOM_LEFT.isRight());
		assertEquals(true, BarCorner.BOTTOM_LEFT.isBottom());
	}
}
