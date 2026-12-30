package io.github.tep3idev.tickreel;

import java.util.ArrayList;
import java.util.List;

import io.github.tep3idev.tickreel.history.TickEvent;

/**
 * 「更新」の表示（段 7）の印を、1 tick の出来事から作る。Minecraft に依らない。
 * <ul>
 * <li>矢印: 近隣更新（NC）・形の更新（PP）のうち、出所が分かるもの。出所 → 届いた先。changed = その更新で何か変わった</li>
 * <li>輪: 出所が分からない NC（届いた先だけ）、ブロックイベントの予約（QUEUED）と実行（RUN）</li>
 * </ul>
 * 数だけにした更新（何も起きなかったもの）は位置を持たないので描けない（ログに件数が出る）。
 */
public final class UpdateMarks {
	private UpdateMarks() {
	}

	/** 出所 → 届いた先の矢印。pp = 形の更新（false なら近隣更新）。 */
	public record Flow(long from, long to, boolean pp, boolean changed) {
	}

	public enum RingKind {
		/** 出所不明の近隣更新が届いた先 */
		NC_UNKNOWN,
		/** ブロックイベントの予約 */
		QUEUED,
		/** ブロックイベントの実行 */
		RUN
	}

	public record Ring(long pos, RingKind kind) {
	}

	public record Result(List<Flow> flows, List<Ring> rings) {
	}

	public static Result build(List<TickEvent> events) {
		List<Flow> flows = new ArrayList<>();
		List<Ring> rings = new ArrayList<>();
		for (TickEvent event : events) {
			switch (event.kind()) {
				case NEIGHBOR_UPDATE, SHAPE_UPDATE -> {
					boolean pp = event.kind() == TickEvent.Kind.SHAPE_UPDATE;
					if (event.hasOrigin()) {
						long from = PosMath.offset(event.pos(), TickEvent.originDx(event.b()), TickEvent.originDy(event.b()),
								TickEvent.originDz(event.b()));
						flows.add(new Flow(from, event.pos(), pp, event.changed()));
					} else if (!pp) {
						rings.add(new Ring(event.pos(), RingKind.NC_UNKNOWN));
					}
				}
				case BLOCK_EVENT_QUEUED -> rings.add(new Ring(event.pos(), RingKind.QUEUED));
				case BLOCK_EVENT_RUN -> rings.add(new Ring(event.pos(), RingKind.RUN));
				default -> {
				}
			}
		}
		return new Result(flows, rings);
	}
}
