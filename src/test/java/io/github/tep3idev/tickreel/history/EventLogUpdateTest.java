package io.github.tep3idev.tickreel.history;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

/** 段 7: 近隣更新（NC）・形の更新（PP）の記録（出所・原因の結びつき・何も起きなかったものの数・別枠の上限）。 */
class EventLogUpdateTest {
	private final EventLog log = new EventLog();
	private final EventBuffer buffer = new EventBuffer();

	private List<TickEvent> events() {
		return buffer.list();
	}

	/** BlockPos#asLong と同じ詰め方（x: 上位 26 bit、z: 次の 26 bit、y: 下位 12 bit）。 */
	private static long pos(int x, int y, int z) {
		return ((long) (x & 0x3FFFFFF) << 38) | ((long) (z & 0x3FFFFFF) << 12) | (y & 0xFFF);
	}

	@Test
	void originRoundTripsThroughThePackedOffset() {
		int packed = TickEvent.packOrigin(-1, 2, 0);
		assertTrue(TickEvent.hasOrigin(packed));
		assertEquals(-1, TickEvent.originDx(packed));
		assertEquals(2, TickEvent.originDy(packed));
		assertEquals(0, TickEvent.originDz(packed));
		assertEquals(-127, TickEvent.originDx(TickEvent.packOrigin(-127, 127, -127)));
		assertEquals(127, TickEvent.originDy(TickEvent.packOrigin(-127, 127, -127)));
		assertFalse(TickEvent.hasOrigin(TickEvent.NO_ORIGIN));
		// 離れすぎていたら出所不明
		assertFalse(TickEvent.hasOrigin(TickEvent.packOrigin(128, 0, 0)));
	}

	@Test
	void updateKindsAreMarkedAsUpdates() {
		assertTrue(TickEvent.Kind.NEIGHBOR_UPDATE.isUpdate());
		assertTrue(TickEvent.Kind.SHAPE_UPDATE.isUpdate());
		assertFalse(TickEvent.Kind.BLOCK.isUpdate());
		assertFalse(TickEvent.Kind.SCHEDULED_BLOCK.isUpdate());
	}

	@Test
	void unpackedCoordinatesMatchBlockPosPacking() {
		long packed = pos(-5, 70, 12);
		assertEquals(-5, EventLog.unpackX(packed));
		assertEquals(70, EventLog.unpackY(packed));
		assertEquals(12, EventLog.unpackZ(packed));
		long negY = pos(30000000, -60, -30000000);
		assertEquals(30000000, EventLog.unpackX(negY));
		assertEquals(-60, EventLog.unpackY(negY));
		assertEquals(-30000000, EventLog.unpackZ(negY));
	}

	@Test
	void quietLazyUpdatesAreOnlyCounted() {
		long target = pos(1, 64, 0);
		for (int i = 0; i < 3; i++) {
			log.exit(log.enterUpdate(buffer, TickEvent.Kind.NEIGHBOR_UPDATE, target, 5, pos(0, 64, 0), true));
		}
		log.exit(log.enterUpdate(buffer, TickEvent.Kind.SHAPE_UPDATE, target, 5, pos(0, 64, 0), true));
		assertTrue(events().isEmpty());
		assertEquals(3, buffer.neighborQuiet());
		assertEquals(1, buffer.shapeQuiet());
	}

	@Test
	void eagerUpdateIsRecordedEvenIfNothingHappened() {
		long target = pos(1, 64, 0);
		long origin = pos(0, 64, 0);
		log.exit(log.enterUpdate(buffer, TickEvent.Kind.NEIGHBOR_UPDATE, target, 7, origin, false));
		assertEquals(1, events().size());
		TickEvent update = events().get(0);
		assertEquals(TickEvent.Kind.NEIGHBOR_UPDATE, update.kind());
		assertFalse(update.changed());
		assertEquals(target, update.pos());
		assertEquals(7, update.a());
		assertTrue(update.hasOrigin());
		// 出所は届いた先からの相対座標（出所 − 届いた先）
		assertEquals(-1, TickEvent.originDx(update.b()));
		assertEquals(0, TickEvent.originDy(update.b()));
		assertEquals(0, buffer.neighborQuiet());
	}

	@Test
	void lazyUpdateBecomesAnEventWhenSomethingHappensInsideIt() {
		long origin = pos(0, 64, 0);
		long target = pos(1, 64, 0);
		EventLog.Scope update = log.enterUpdate(buffer, TickEvent.Kind.NEIGHBOR_UPDATE, target, 7, origin, true);
		log.block(buffer, target, 10, 11);
		log.exit(update);

		assertEquals(0, buffer.neighborQuiet());
		assertEquals(2, events().size());
		TickEvent nc = events().get(0);
		TickEvent block = events().get(1);
		assertEquals(TickEvent.Kind.NEIGHBOR_UPDATE, nc.kind());
		assertTrue(nc.changed());
		// 届いた先で起きた変化は、その更新の子
		assertEquals(nc.seq(), block.parent());
		assertTrue(nc.seq() < block.seq());
	}

	@Test
	void updateIsCausedByTheBlockChangeAtItsOrigin() {
		// 予約 tick → ① 出所のブロックが変わる → その近隣更新が隣へ届く → ② 隣が変わる
		long origin = pos(0, 64, 0);
		long target = pos(1, 64, 0);
		EventLog.Scope tick = log.enter(buffer, TickEvent.Kind.SCHEDULED_BLOCK, origin, 1, 1, false);
		log.block(buffer, origin, 1, 2);
		log.exit(tick);
		// 更新は予約 tick の外（あとから実行される）でも、出所の変化につながる
		EventLog.Scope nc = log.enterUpdate(buffer, TickEvent.Kind.NEIGHBOR_UPDATE, target, 1, origin, true);
		log.block(buffer, target, 3, 4);
		log.exit(nc);

		TickEvent scheduled = events().get(0);
		TickEvent first = events().get(1);
		TickEvent update = events().get(2);
		TickEvent second = events().get(3);
		assertEquals(TickEvent.Kind.SCHEDULED_BLOCK, scheduled.kind());
		assertEquals(scheduled.seq(), first.parent());
		assertEquals(first.seq(), update.parent());
		assertEquals(update.seq(), second.parent());
	}

	@Test
	void updateWithUnknownOriginIsTiedToTheRunningScope() {
		long target = pos(1, 64, 0);
		EventLog.Scope tick = log.enter(buffer, TickEvent.Kind.SCHEDULED_BLOCK, pos(5, 64, 5), 1, 1, false);
		EventLog.Scope nc = log.enterUpdate(buffer, TickEvent.Kind.NEIGHBOR_UPDATE, target, 1, EventLog.NO_POS, true);
		log.block(buffer, target, 3, 4);
		log.exit(nc);
		log.exit(tick);

		assertFalse(events().get(1).hasOrigin());
		assertEquals(0, events().get(1).parent());
		assertEquals(1, events().get(2).parent());
	}

	@Test
	void updateOriginUsesTheLatestChangeAtThatPosition() {
		long origin = pos(0, 64, 0);
		log.block(buffer, origin, 1, 2);
		log.block(buffer, origin, 2, 3);
		EventLog.Scope nc = log.enterUpdate(buffer, TickEvent.Kind.NEIGHBOR_UPDATE, pos(0, 65, 0), 1, origin, false);
		log.exit(nc);
		assertEquals(1, events().get(2).parent());
	}

	@Test
	void changeInsideAnUpdateMarksOuterScopesToo() {
		EventLog.Scope outer = log.enter(buffer, TickEvent.Kind.SCHEDULED_BLOCK, 1L, 7, 1, false);
		EventLog.Scope nc = log.enterUpdate(buffer, TickEvent.Kind.NEIGHBOR_UPDATE, pos(1, 64, 0), 1, EventLog.NO_POS, true);
		log.block(buffer, pos(1, 64, 0), 1, 2);
		log.exit(nc);
		log.exit(outer);
		assertTrue(events().get(0).changed());
		assertTrue(events().get(1).changed());
	}

	@Test
	void updatesHaveTheirOwnLimitAndDoNotPushOutOtherEvents() {
		for (int i = 0; i < EventBuffer.MAX_UPDATES + 7; i++) {
			log.exit(log.enterUpdate(buffer, TickEvent.Kind.NEIGHBOR_UPDATE, i, 1, EventLog.NO_POS, false));
		}
		assertEquals(EventBuffer.MAX_UPDATES, buffer.size());
		assertEquals(7, buffer.updatesDropped());
		assertEquals(0, buffer.dropped());
		// 別枠なので、ブロックの変化はまだ入る
		for (int i = 0; i < EventBuffer.MAX_EVENTS; i++) {
			log.block(buffer, i, 1, 2);
		}
		assertEquals(EventBuffer.MAX_UPDATES + EventBuffer.MAX_EVENTS, buffer.size());
		log.block(buffer, 99L, 1, 2);
		assertEquals(1, buffer.dropped());
		assertEquals(7, buffer.updatesDropped());
	}

	@Test
	void childOfADroppedUpdateFallsBackToTheOuterScope() {
		for (int i = 0; i < EventBuffer.MAX_UPDATES; i++) {
			log.exit(log.enterUpdate(buffer, TickEvent.Kind.NEIGHBOR_UPDATE, i, 1, EventLog.NO_POS, false));
		}
		EventLog.Scope outer = log.enter(buffer, TickEvent.Kind.SCHEDULED_BLOCK, 1L, 7, 1, false);
		// 上限で足せなかった更新の中の変化は、更新ではなくその外側（予約 tick の実行）につなぐ
		EventLog.Scope dropped = log.enterUpdate(buffer, TickEvent.Kind.NEIGHBOR_UPDATE, 5000L, 1, EventLog.NO_POS, false);
		log.block(buffer, 5000L, 1, 2);
		log.exit(dropped);
		log.exit(outer);

		TickEvent block = events().get(events().size() - 1);
		assertEquals(TickEvent.Kind.BLOCK, block.kind());
		assertEquals(outer.seq(), block.parent());
		// 足せなかった更新は、何も起きなかったものとしては数えない（捨てた数に入っている）
		assertEquals(0, buffer.neighborQuiet());
		assertEquals(1, buffer.updatesDropped());
	}

	@Test
	void endTickForgetsTheOriginTable() {
		long origin = pos(0, 64, 0);
		log.block(buffer, origin, 1, 2);
		buffer.endTick();
		EventLog.Scope nc = log.enterUpdate(buffer, TickEvent.Kind.NEIGHBOR_UPDATE, pos(1, 64, 0), 1, origin, false);
		log.exit(nc);
		assertEquals(-1, events().get(1).parent());
	}

	@Test
	void updateKindIdsRoundTrip() {
		assertEquals(TickEvent.Kind.NEIGHBOR_UPDATE, TickEvent.Kind.fromId(TickEvent.Kind.NEIGHBOR_UPDATE.id()));
		assertEquals(TickEvent.Kind.SHAPE_UPDATE, TickEvent.Kind.fromId(TickEvent.Kind.SHAPE_UPDATE.id()));
	}
}
