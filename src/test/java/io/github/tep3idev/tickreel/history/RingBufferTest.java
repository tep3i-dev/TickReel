package io.github.tep3idev.tickreel.history;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

class RingBufferTest {
	private static List<Integer> contents(RingBuffer<Integer> buffer) {
		List<Integer> list = new ArrayList<>();
		buffer.forEach(list::add);
		return list;
	}

	private static RingBuffer<Integer> filled(int capacity, int count) {
		RingBuffer<Integer> buffer = new RingBuffer<>(capacity);
		for (int i = 1; i <= count; i++) {
			buffer.add(i);
		}
		return buffer;
	}

	@Test
	void evictsOldestWhenFull() {
		RingBuffer<Integer> buffer = new RingBuffer<>(3);
		assertNull(buffer.add(1));
		assertNull(buffer.add(2));
		assertNull(buffer.add(3));
		assertEquals(1, buffer.add(4));
		assertEquals(List.of(2, 3, 4), contents(buffer));
		assertEquals(3, buffer.size());
		assertTrue(buffer.atTip());
		assertEquals(3, buffer.cursor());
	}

	@Test
	void stepBackMovesOnlyTheCursor() {
		RingBuffer<Integer> buffer = filled(5, 4);
		assertEquals(4, buffer.stepBack());
		assertEquals(3, buffer.stepBack());
		// 要素は消えない。カーソルが後ろへ動いて、未来が 2 つ
		assertEquals(List.of(1, 2, 3, 4), contents(buffer));
		assertEquals(2, buffer.cursor());
		assertEquals(2, buffer.future());
		assertFalse(buffer.atTip());
	}

	@Test
	void stepBackStopsAtTheOldest() {
		RingBuffer<Integer> buffer = filled(5, 2);
		assertEquals(2, buffer.stepBack());
		assertEquals(1, buffer.stepBack());
		assertNull(buffer.stepBack());
		assertEquals(0, buffer.cursor());
		assertEquals(2, buffer.size());
	}

	@Test
	void stepForwardTracesTheSameFramesInOrder() {
		RingBuffer<Integer> buffer = filled(10, 5);
		buffer.stepBack();
		buffer.stepBack();
		buffer.stepBack();
		assertEquals(2, buffer.cursor());
		assertEquals(3, buffer.stepForward());
		assertEquals(4, buffer.stepForward());
		assertEquals(5, buffer.stepForward());
		assertTrue(buffer.atTip());
		assertNull(buffer.stepForward());
		assertEquals(List.of(1, 2, 3, 4, 5), contents(buffer));
	}

	@Test
	void stepOnEmptyReturnsNull() {
		RingBuffer<Integer> buffer = new RingBuffer<>(2);
		assertNull(buffer.stepBack());
		assertNull(buffer.stepForward());
		assertTrue(buffer.isEmpty());
		assertTrue(buffer.atTip());
	}

	/** 分岐: 戻したあとに truncateFuture すると未来が捨てられ、カーソルが先端になって、続きに新しい記録が入る。 */
	@Test
	void truncateFutureDropsOnlyTheFuture() {
		RingBuffer<Integer> buffer = filled(10, 6);
		buffer.stepBack();
		buffer.stepBack();
		buffer.stepBack();
		assertEquals(List.of(4, 5, 6), buffer.truncateFuture());
		assertEquals(List.of(1, 2, 3), contents(buffer));
		assertTrue(buffer.atTip());
		assertEquals(3, buffer.cursor());
		buffer.add(40);
		buffer.add(50);
		assertEquals(List.of(1, 2, 3, 40, 50), contents(buffer));
		assertEquals(5, buffer.cursor());
	}

	@Test
	void truncateFutureAtTipDoesNothing() {
		RingBuffer<Integer> buffer = filled(5, 3);
		assertTrue(buffer.truncateFuture().isEmpty());
		assertEquals(List.of(1, 2, 3), contents(buffer));
	}

	/** カーソルが先端でないまま add すると、未来を捨ててから足す（分岐と同じ）。 */
	@Test
	void addInThePastDiscardsTheFuture() {
		RingBuffer<Integer> buffer = filled(10, 5);
		buffer.stepBack();
		buffer.stepBack();
		assertNull(buffer.add(99));
		assertEquals(List.of(1, 2, 3, 99), contents(buffer));
		assertTrue(buffer.atTip());
		assertEquals(4, buffer.cursor());
	}

	/** 溢れ: 先端で足すと一番古いものが捨てられ、カーソルは先端のまま。 */
	@Test
	void overflowKeepsCursorAtTip() {
		RingBuffer<Integer> buffer = filled(3, 3);
		assertEquals(1, buffer.add(4));
		assertEquals(2, buffer.add(5));
		assertEquals(List.of(3, 4, 5), contents(buffer));
		assertTrue(buffer.atTip());
		// 溢れたあとも戻して、なぞり直せる
		assertEquals(5, buffer.stepBack());
		assertEquals(4, buffer.stepBack());
		assertEquals(4, buffer.stepForward());
		assertEquals(5, buffer.stepForward());
		assertTrue(buffer.atTip());
	}

	/** 戻した状態で溢れの手前を過ぎても、カーソルが指す要素が変わらない（removeFirst でカーソルがずれる）。 */
	@Test
	void removeFirstKeepsCursorOnTheSameElement() {
		RingBuffer<Integer> buffer = filled(10, 5);
		buffer.stepBack();
		buffer.stepBack(); // cursor = 3、指す要素は 4
		assertEquals(1, buffer.removeFirst());
		assertEquals(2, buffer.cursor());
		assertEquals(4, buffer.stepForward());
	}

	@Test
	void shrinkingCapacityDropsOldest() {
		RingBuffer<Integer> buffer = filled(5, 5);
		assertEquals(List.of(1, 2), buffer.setCapacity(3));
		assertEquals(List.of(3, 4, 5), contents(buffer));
		assertEquals(3, buffer.capacity());
		assertEquals(3, buffer.cursor());
		assertTrue(buffer.setCapacity(10).isEmpty());
		assertEquals(List.of(3, 4, 5), contents(buffer));
	}

	/** 戻した状態で縮める: カーソルの位置は保ち、古い側から捨てる。カーソルが 0 になったら未来の側から捨てる。 */
	@Test
	void shrinkingWhileRewoundKeepsTheCursorPosition() {
		RingBuffer<Integer> buffer = filled(6, 6);
		buffer.stepBack();
		buffer.stepBack(); // cursor = 4、指す要素は 5
		assertEquals(List.of(1, 2), buffer.setCapacity(4));
		assertEquals(List.of(3, 4, 5, 6), contents(buffer));
		assertEquals(2, buffer.cursor());
		assertEquals(5, buffer.stepForward());

		RingBuffer<Integer> low = filled(6, 6);
		for (int i = 0; i < 6; i++) {
			low.stepBack();
		}
		assertEquals(0, low.cursor());
		assertEquals(List.of(6, 5), low.setCapacity(4));
		assertEquals(List.of(1, 2, 3, 4), contents(low));
		assertEquals(0, low.cursor());
	}

	@Test
	void capacityIsAtLeastOne() {
		RingBuffer<Integer> buffer = new RingBuffer<>(0);
		assertEquals(1, buffer.capacity());
		buffer.add(1);
		assertEquals(1, buffer.add(2));
		assertEquals(1, buffer.cursor());
	}
}
