package io.github.tep3idev.tickreel;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class DragSeekTest {
	private static final long NONE = DragSeek.NONE;

	@Test
	void pressInsideTheRecordSeeksImmediately() {
		DragSeek drag = new DragSeek();
		assertEquals(40, drag.press(40, 100));
		assertTrue(drag.active());
		assertEquals(40, drag.knob());
		assertEquals(NONE, drag.ghost());
	}

	@Test
	void movesInsideTheRecordAreSentOncePerTickWithTheLatestTarget() {
		DragSeek drag = new DragSeek();
		drag.press(40, 100);
		// 1 tick に何度動いても、送るのは tick で最後の目標 1 回だけ
		assertEquals(NONE, drag.move(41, 100));
		assertEquals(NONE, drag.move(45, 100));
		assertEquals(NONE, drag.move(43, 100));
		assertEquals(43, drag.knob());
		assertEquals(43, drag.tick());
		// 動かさなければ送らない
		assertEquals(NONE, drag.tick());
		// 動かして元の値に戻っても、前回送った値と同じなら送らない
		drag.move(50, 100);
		drag.move(43, 100);
		assertEquals(NONE, drag.tick());
	}

	@Test
	void dragBeyondTheTipOnlyShowsTheGhostUntilRelease() {
		DragSeek drag = new DragSeek();
		drag.press(90, 100);
		drag.tick();
		assertEquals(NONE, drag.move(110, 100));
		assertEquals(110, drag.ghost());
		// 先端の先は、ドラッグ中は送らない（つまみは最後の範囲内の位置）
		assertEquals(NONE, drag.tick());
		assertEquals(90, drag.knob());
		assertEquals(NONE, drag.move(118, 100));
		assertEquals(118, drag.ghost());
		// 離したときに確定して送る
		assertEquals(118, drag.release(118, 100));
		assertFalse(drag.active());
		assertEquals(NONE, drag.ghost());
	}

	@Test
	void comingBackInsideTheRecordClearsTheGhost() {
		DragSeek drag = new DragSeek();
		drag.press(90, 100);
		drag.move(115, 100);
		assertEquals(115, drag.ghost());
		drag.move(80, 100);
		assertEquals(NONE, drag.ghost());
		assertEquals(80, drag.tick());
		// 範囲内で離す: 最後の目標はすでに送ってあるので、また送らない
		assertEquals(NONE, drag.release(80, 100));
	}

	@Test
	void releaseInsideSendsTheTargetThatWasNotSentYet() {
		DragSeek drag = new DragSeek();
		drag.press(10, 100);
		drag.move(70, 100);
		// tick が来る前に離しても、最後の位置は送られる
		assertEquals(70, drag.release(70, 100));
	}

	@Test
	void pressBeyondTheTipSendsNothingUntilItComesBackOrReleases() {
		DragSeek drag = new DragSeek();
		assertEquals(NONE, drag.press(120, 100));
		assertEquals(120, drag.ghost());
		assertEquals(NONE, drag.knob());
		// 範囲内へ入った最初の動きはすぐ送る
		assertEquals(95, drag.move(95, 100));
		// クリックだけ（動かさず離す）で先端の先なら、そのまま確定する
		DragSeek click = new DragSeek();
		click.press(120, 100);
		assertEquals(120, click.release(120, 100));
	}

	@Test
	void inactiveDragIgnoresEverything() {
		DragSeek drag = new DragSeek();
		assertEquals(NONE, drag.move(5, 100));
		assertEquals(NONE, drag.tick());
		assertEquals(NONE, drag.release(5, 100));
		drag.press(5, 100);
		drag.cancel();
		assertFalse(drag.active());
		assertEquals(NONE, drag.tick());
		assertEquals(NONE, drag.release(5, 100));
	}

	@Test
	void pressingAgainStartsFresh() {
		DragSeek drag = new DragSeek();
		drag.press(40, 100);
		drag.release(40, 100);
		// 前回と同じ位置を押しても、押した最初は必ず送る（再生中に同じ位置へ戻すなど、サーバーの状態が変わっているため）
		assertEquals(40, drag.press(40, 100));
	}
}
