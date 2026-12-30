package io.github.tep3idev.tickreel.history;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;

class ByteLedgerTest {
	/** 数え方を試すための、Minecraft に依らない frame の代わり。own = その frame だけの分、shared = 共有される物（バイト数つき）。 */
	private record Frame(long own, List<Object> shared) {
	}

	private static final class Blob {
		final long bytes;

		Blob(long bytes) {
			this.bytes = bytes;
		}
	}

	private static void retain(ByteLedger ledger, Frame frame) {
		ledger.add(frame.own());
		for (Object o : frame.shared()) {
			ledger.retain(o, () -> ((Blob) o).bytes);
		}
	}

	private static void release(ByteLedger ledger, Frame frame) {
		ledger.add(-frame.own());
		for (Object o : frame.shared()) {
			ledger.release(o);
		}
	}

	@Test
	void ownBytesAddAndSubtract() {
		ByteLedger ledger = new ByteLedger();
		ledger.add(64);
		ledger.add(64);
		assertEquals(128, ledger.total());
		ledger.add(-64);
		assertEquals(64, ledger.total());
	}

	@Test
	void sharedObjectIsCountedOnce() {
		ByteLedger ledger = new ByteLedger();
		Blob nbt = new Blob(1000);
		assertTrue(ledger.retain(nbt, () -> nbt.bytes));
		assertFalse(ledger.retain(nbt, () -> nbt.bytes));
		assertFalse(ledger.retain(nbt, () -> nbt.bytes));
		assertEquals(1000, ledger.total());
	}

	@Test
	void sharedObjectIsSubtractedWhenTheLastReferenceGoes() {
		ByteLedger ledger = new ByteLedger();
		Blob nbt = new Blob(1000);
		ledger.retain(nbt, () -> nbt.bytes);
		ledger.retain(nbt, () -> nbt.bytes);
		assertFalse(ledger.release(nbt));
		assertEquals(1000, ledger.total());
		assertTrue(ledger.release(nbt));
		assertEquals(0, ledger.total());
		assertEquals(0, ledger.sharedCount());
	}

	@Test
	void identicalButDistinctObjectsAreCountedSeparately() {
		// 同じ中身でも別の物（equals が true でも同一でない NBT）は別々に数える
		ByteLedger ledger = new ByteLedger();
		String a = new String("same");
		String b = new String("same");
		ledger.retain(a, () -> 10);
		ledger.retain(b, () -> 10);
		assertEquals(20, ledger.total());
	}

	@Test
	void sizeIsComputedOnlyOnFirstReference() {
		ByteLedger ledger = new ByteLedger();
		Object key = new Object();
		AtomicInteger calls = new AtomicInteger();
		ledger.retain(key, () -> {
			calls.incrementAndGet();
			return 500;
		});
		ledger.retain(key, () -> {
			calls.incrementAndGet();
			return 500;
		});
		assertEquals(1, calls.get());
	}

	@Test
	void releasingUnknownKeyChangesNothing() {
		ByteLedger ledger = new ByteLedger();
		ledger.add(10);
		assertFalse(ledger.release(new Object()));
		assertEquals(10, ledger.total());
	}

	@Test
	void incrementalTotalMatchesRecountAfterAddsAndRemovals() {
		// frame k の after と frame k+1 の before が同じ NBT という並びを作り、増分の合計が数え直しと一致すること
		ByteLedger ledger = new ByteLedger();
		Blob n0 = new Blob(100);
		Blob n1 = new Blob(200);
		Blob n2 = new Blob(300);
		Frame f1 = new Frame(64, List.of(n0, n1)); // before n0, after n1
		Frame f2 = new Frame(64, List.of(n1, n2)); // before n1（f1 の after と共有）, after n2
		Frame f3 = new Frame(128, List.of(n2));
		retain(ledger, f1);
		retain(ledger, f2);
		retain(ledger, f3);
		assertEquals(64 + 64 + 128 + 100 + 200 + 300, ledger.total());
		release(ledger, f1);
		// n0 は f1 だけ、n1 は f2 が持ち続ける
		assertEquals(64 + 128 + 200 + 300, ledger.total());
		release(ledger, f3);
		assertEquals(64 + 200 + 300, ledger.total());
		release(ledger, f2);
		assertEquals(0, ledger.total());
		assertEquals(0, ledger.sharedCount());
	}

	private static RingBuffer<Frame> filled(ByteLedger ledger, int count, long own) {
		RingBuffer<Frame> buffer = new RingBuffer<>(1000);
		for (int i = 0; i < count; i++) {
			Frame frame = new Frame(own, List.of());
			retain(ledger, frame);
			buffer.add(frame);
		}
		return buffer;
	}

	@Test
	void trimDoesNothingUnderTheLimit() {
		ByteLedger ledger = new ByteLedger();
		RingBuffer<Frame> buffer = filled(ledger, 5, 100);
		assertEquals(0, ledger.trim(buffer, 500, f -> release(ledger, f)));
		assertEquals(5, buffer.size());
		assertEquals(500, ledger.total());
	}

	@Test
	void trimDropsOldestUntilWithinTheLimit() {
		ByteLedger ledger = new ByteLedger();
		RingBuffer<Frame> buffer = filled(ledger, 10, 100);
		// 1000 B → 上限 450 B なら 6 つ捨てて 400 B
		List<Frame> dropped = new ArrayList<>();
		int removed = ledger.trim(buffer, 450, f -> {
			dropped.add(f);
			release(ledger, f);
		});
		assertEquals(6, removed);
		assertEquals(4, buffer.size());
		assertEquals(400, ledger.total());
		assertEquals(6, dropped.size());
	}

	@Test
	void trimDropsOldestFirst() {
		ByteLedger ledger = new ByteLedger();
		RingBuffer<Frame> buffer = new RingBuffer<>(100);
		Frame oldest = new Frame(100, List.of());
		Frame middle = new Frame(100, List.of());
		Frame newest = new Frame(100, List.of());
		for (Frame f : List.of(oldest, middle, newest)) {
			retain(ledger, f);
			buffer.add(f);
		}
		List<Frame> dropped = new ArrayList<>();
		ledger.trim(buffer, 250, f -> {
			dropped.add(f);
			release(ledger, f);
		});
		assertEquals(List.of(oldest), dropped);
		assertEquals(middle, buffer.peekFirst());
		assertEquals(newest, buffer.peekLast());
	}

	@Test
	void trimKeepsOneFrameEvenWhenItAloneIsOverTheLimit() {
		ByteLedger ledger = new ByteLedger();
		RingBuffer<Frame> buffer = filled(ledger, 3, 100);
		Frame huge = new Frame(10_000, List.of());
		retain(ledger, huge);
		buffer.add(huge);
		ledger.trim(buffer, 500, f -> release(ledger, f));
		assertEquals(1, buffer.size());
		assertEquals(huge, buffer.peekLast());
		assertEquals(10_000, ledger.total());
	}

	@Test
	void trimThroughSharedBlobsOnlyFreesTheUnsharedPart() {
		ByteLedger ledger = new ByteLedger();
		RingBuffer<Frame> buffer = new RingBuffer<>(100);
		Blob shared = new Blob(1000);
		Frame f1 = new Frame(0, List.of(shared));
		Frame f2 = new Frame(0, List.of(shared));
		retain(ledger, f1);
		buffer.add(f1);
		retain(ledger, f2);
		buffer.add(f2);
		assertEquals(1000, ledger.total());
		// f1 を捨てても共有の NBT は f2 が持っているので、合計は減らない → 上限を超えたままで 1 つ残る
		ledger.trim(buffer, 500, f -> release(ledger, f));
		assertEquals(1, buffer.size());
		assertEquals(1000, ledger.total());
	}

	@Test
	void trimKeepsTheCursorOnTheSameFrame() {
		// 戻してあっても（カーソルが手前でも）、古い側から捨てるとカーソルは同じ frame を指し続ける
		ByteLedger ledger = new ByteLedger();
		RingBuffer<Frame> buffer = filled(ledger, 6, 100);
		buffer.stepBack();
		buffer.stepBack(); // カーソル 4（6 つのうち 2 つが未来）
		ledger.trim(buffer, 300, f -> release(ledger, f));
		assertEquals(3, buffer.size());
		assertEquals(2, buffer.future());
		assertEquals(1, buffer.cursor());
	}
}
