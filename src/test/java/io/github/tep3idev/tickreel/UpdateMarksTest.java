package io.github.tep3idev.tickreel;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

import io.github.tep3idev.tickreel.history.TickEvent;
import io.github.tep3idev.tickreel.history.TickEvent.Kind;

/** 段 7: 「更新」の印（NC・PP の矢印、ブロックイベントの輪）。 */
class UpdateMarksTest {
	private static TickEvent update(int seq, Kind kind, long pos, int packedOrigin, boolean changed) {
		return new TickEvent(seq, kind, -1, pos, 1, packedOrigin, changed);
	}

	@Test
	void anUpdateWithAKnownOriginIsAnArrowFromTheOriginToTheTarget() {
		long target = PosMath.pack(5, 0, 0);
		// 出所は届いた先の 1 つ西
		TickEvent nc = update(0, Kind.NEIGHBOR_UPDATE, target, TickEvent.packOrigin(-1, 0, 0), true);
		UpdateMarks.Result r = UpdateMarks.build(List.of(nc));
		assertEquals(List.of(new UpdateMarks.Flow(PosMath.pack(4, 0, 0), target, false, true)), r.flows());
		assertTrue(r.rings().isEmpty());
	}

	@Test
	void shapeUpdatesAreMarkedAsSuchAndKeepTheirChangedFlag() {
		long target = PosMath.pack(5, 0, 0);
		TickEvent pp = update(1, Kind.SHAPE_UPDATE, target, TickEvent.packOrigin(0, 1, 0), false);
		UpdateMarks.Result r = UpdateMarks.build(List.of(pp));
		assertEquals(List.of(new UpdateMarks.Flow(PosMath.pack(5, 1, 0), target, true, false)), r.flows());
	}

	@Test
	void aNeighborUpdateWithoutAnOriginIsARingAtTheTargetButAShapeUpdateIsNothing() {
		long target = PosMath.pack(5, 0, 0);
		UpdateMarks.Result r = UpdateMarks.build(List.of(
				update(0, Kind.NEIGHBOR_UPDATE, target, TickEvent.NO_ORIGIN, false),
				update(1, Kind.SHAPE_UPDATE, target, TickEvent.NO_ORIGIN, false)));
		assertTrue(r.flows().isEmpty());
		assertEquals(List.of(new UpdateMarks.Ring(target, UpdateMarks.RingKind.NC_UNKNOWN)), r.rings());
	}

	@Test
	void blockEventsBecomeRingsAndOtherEventsAreIgnored() {
		long pos = PosMath.pack(1, 2, 3);
		UpdateMarks.Result r = UpdateMarks.build(List.of(
				new TickEvent(0, Kind.BLOCK_EVENT_QUEUED, -1, pos, 1, 0, false),
				new TickEvent(1, Kind.BLOCK_EVENT_RUN, -1, pos, 1, 0, true),
				new TickEvent(2, Kind.BLOCK, -1, pos, 1, 2, true),
				new TickEvent(3, Kind.SCHEDULED_BLOCK, -1, pos, 1, 1, true),
				new TickEvent(4, Kind.RANDOM_TICK, -1, pos, 1, 0, true)));
		assertEquals(List.of(new UpdateMarks.Ring(pos, UpdateMarks.RingKind.QUEUED), new UpdateMarks.Ring(pos, UpdateMarks.RingKind.RUN)),
				r.rings());
		assertTrue(r.flows().isEmpty());
	}
}
