package io.github.tep3idev.tickreel.history;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

class EventLogTest {
	private final EventLog log = new EventLog();
	private final EventBuffer buffer = new EventBuffer();

	private List<TickEvent> events() {
		return buffer.list();
	}

	@Test
	void blockChangesGetConsecutiveSequenceNumbers() {
		log.block(buffer, 1L, 10, 11);
		log.block(buffer, 2L, 20, 21);
		assertEquals(List.of(0, 1), events().stream().map(TickEvent::seq).toList());
		assertEquals(-1, events().get(0).parent());
	}

	@Test
	void scheduledTickIsTheParentOfTheBlockChangesInsideIt() {
		EventLog.Scope scope = log.enter(buffer, TickEvent.Kind.SCHEDULED_BLOCK, 5L, 7, 1, false);
		log.block(buffer, 5L, 1, 2);
		log.block(buffer, 6L, 3, 4);
		log.exit(scope);
		log.block(buffer, 9L, 5, 6);

		assertEquals(4, events().size());
		TickEvent tick = events().get(0);
		assertEquals(TickEvent.Kind.SCHEDULED_BLOCK, tick.kind());
		assertEquals(0, tick.seq());
		assertEquals(0, events().get(1).parent());
		assertEquals(0, events().get(2).parent());
		// スコープの外のブロックの変化は、その出来事の結果ではない
		assertEquals(-1, events().get(3).parent());
		// 順番は 予約 tick → ① → ② → （外の変化）
		assertEquals(List.of(0, 1, 2, 3), events().stream().map(TickEvent::seq).toList());
	}

	@Test
	void eagerScopeRecordsWhetherAnythingChanged() {
		EventLog.Scope quiet = log.enter(buffer, TickEvent.Kind.SCHEDULED_BLOCK, 1L, 7, 1, false);
		log.exit(quiet);
		EventLog.Scope busy = log.enter(buffer, TickEvent.Kind.SCHEDULED_BLOCK, 2L, 7, 1, false);
		log.block(buffer, 2L, 1, 2);
		log.exit(busy);

		assertFalse(events().get(0).changed());
		assertTrue(events().get(1).changed());
	}

	@Test
	void changeMarksOuterScopesToo() {
		EventLog.Scope outer = log.enter(buffer, TickEvent.Kind.PLAYER, 1L, 0, 0, true);
		EventLog.Scope inner = log.enter(buffer, TickEvent.Kind.BLOCK_EVENT_RUN, 1L, 0, 0, false);
		log.block(buffer, 1L, 1, 2);
		log.exit(inner);
		log.exit(outer);

		// 外側（プレイヤー操作）は遅延だったが、内側が足されるときに先に足される
		TickEvent player = events().get(0);
		TickEvent run = events().get(1);
		assertEquals(TickEvent.Kind.PLAYER, player.kind());
		assertEquals(TickEvent.Kind.BLOCK_EVENT_RUN, run.kind());
		assertEquals(player.seq(), run.parent());
		assertEquals(run.seq(), events().get(2).parent());
		assertTrue(player.changed());
		assertTrue(run.changed());
	}

	@Test
	void randomTickWithoutChangeIsOnlyCounted() {
		for (int i = 0; i < 3; i++) {
			EventLog.Scope scope = log.enter(buffer, TickEvent.Kind.RANDOM_TICK, i, 5, 0, true);
			log.exit(scope);
		}
		assertTrue(events().isEmpty());
		assertEquals(3, buffer.randomUnchanged());
	}

	@Test
	void randomTickThatChangedBecomesAnEventWithItsPosition() {
		EventLog.Scope quiet = log.enter(buffer, TickEvent.Kind.RANDOM_TICK, 1L, 5, 0, true);
		log.exit(quiet);
		EventLog.Scope grew = log.enter(buffer, TickEvent.Kind.RANDOM_TICK, 2L, 5, 0, true);
		log.block(buffer, 2L, 100, 101);
		log.exit(grew);

		assertEquals(1, buffer.randomUnchanged());
		assertEquals(2, events().size());
		assertEquals(TickEvent.Kind.RANDOM_TICK, events().get(0).kind());
		assertEquals(2L, events().get(0).pos());
		assertTrue(events().get(0).changed());
		assertEquals(events().get(0).seq(), events().get(1).parent());
	}

	@Test
	void blockEventQueuedInsideAnEventPointsToIt() {
		EventLog.Scope tick = log.enter(buffer, TickEvent.Kind.SCHEDULED_BLOCK, 1L, 7, 1, false);
		int queued = log.point(buffer, TickEvent.Kind.BLOCK_EVENT_QUEUED, 2L, 9, TickEvent.packBlockEvent(0, 1));
		log.exit(tick);

		assertEquals(1, queued);
		assertEquals(0, events().get(1).parent());
		// 予約しただけではブロックは変わっていない
		assertFalse(events().get(0).changed());
		assertFalse(events().get(1).changed());
	}

	@Test
	void vanillaOrderIsKeptInTheSequence() {
		// 予約 tick → ランダム tick → ブロックイベント の順に、通し番号が増える
		EventLog.Scope tick = log.enter(buffer, TickEvent.Kind.SCHEDULED_BLOCK, 1L, 7, 1, false);
		log.point(buffer, TickEvent.Kind.BLOCK_EVENT_QUEUED, 2L, 9, 0);
		log.exit(tick);
		EventLog.Scope random = log.enter(buffer, TickEvent.Kind.RANDOM_TICK, 3L, 5, 0, true);
		log.block(buffer, 3L, 1, 2);
		log.exit(random);
		EventLog.Scope run = log.enter(buffer, TickEvent.Kind.BLOCK_EVENT_RUN, 2L, 9, 0, false);
		log.block(buffer, 2L, 3, 4);
		log.exit(run);

		List<TickEvent.Kind> kinds = events().stream().map(TickEvent::kind).toList();
		assertEquals(List.of(TickEvent.Kind.SCHEDULED_BLOCK, TickEvent.Kind.BLOCK_EVENT_QUEUED, TickEvent.Kind.RANDOM_TICK,
				TickEvent.Kind.BLOCK, TickEvent.Kind.BLOCK_EVENT_RUN, TickEvent.Kind.BLOCK), kinds);
		for (int i = 0; i < events().size(); i++) {
			assertEquals(i, events().get(i).seq());
		}
	}

	@Test
	void scopesOfOtherBuffersAreNotParents() {
		EventBuffer other = new EventBuffer();
		EventLog.Scope scope = log.enter(other, TickEvent.Kind.SCHEDULED_BLOCK, 1L, 7, 1, false);
		log.block(buffer, 1L, 1, 2);
		log.exit(scope);

		assertEquals(-1, events().get(0).parent());
		assertFalse(other.list().get(0).changed());
	}

	@Test
	void exitClosesInnerScopesThatWereNotExited() {
		EventLog.Scope outer = log.enter(buffer, TickEvent.Kind.SCHEDULED_BLOCK, 1L, 7, 1, false);
		log.enter(buffer, TickEvent.Kind.BLOCK_EVENT_RUN, 2L, 9, 0, false);
		log.exit(outer);
		assertEquals(0, log.depth());
		// 次の出来事に前の親が残らない
		log.block(buffer, 3L, 1, 2);
		assertEquals(-1, events().get(2).parent());
	}

	@Test
	void exitWithNullOrUnknownScopeIsIgnored() {
		log.exit(null);
		EventLog.Scope scope = log.enter(buffer, TickEvent.Kind.SCHEDULED_BLOCK, 1L, 7, 1, false);
		log.exit(scope);
		log.exit(scope);
		assertEquals(0, log.depth());
		assertEquals(1, events().size());
	}

	@Test
	void clearDropsStaleScopes() {
		log.enter(buffer, TickEvent.Kind.SCHEDULED_BLOCK, 1L, 7, 1, false);
		log.clear();
		assertEquals(0, log.depth());
		log.block(buffer, 3L, 1, 2);
		assertEquals(-1, events().get(1).parent());
	}

	@Test
	void eventsOverTheLimitAreCountedNotStored() {
		for (int i = 0; i < EventBuffer.MAX_EVENTS + 5; i++) {
			log.block(buffer, i, 1, 2);
		}
		assertEquals(EventBuffer.MAX_EVENTS, buffer.size());
		assertEquals(5, buffer.dropped());
	}

	@Test
	void droppedParentGivesChildrenNoParent() {
		for (int i = 0; i < EventBuffer.MAX_EVENTS; i++) {
			log.block(buffer, i, 1, 2);
		}
		EventLog.Scope scope = log.enter(buffer, TickEvent.Kind.SCHEDULED_BLOCK, 1L, 7, 1, false);
		log.block(buffer, 1L, 1, 2);
		log.exit(scope);
		assertEquals(EventBuffer.MAX_EVENTS, buffer.size());
		assertEquals(2, buffer.dropped());
	}

	@Test
	void blockEventPacking() {
		int packed = TickEvent.packBlockEvent(2, 5);
		assertEquals(2, TickEvent.blockEventType(packed));
		assertEquals(5, TickEvent.blockEventData(packed));
	}

	@Test
	void kindIdsRoundTrip() {
		for (TickEvent.Kind kind : TickEvent.Kind.values()) {
			assertEquals(kind, TickEvent.Kind.fromId(kind.id()));
		}
		assertEquals(null, TickEvent.Kind.fromId(99));
	}
}
