package io.github.tep3idev.tickreel;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import io.github.tep3idev.tickreel.history.PowerEntry;
import io.github.tep3idev.tickreel.history.PowerMath;

/**
 * 「方向」の表示（段 7）の矢印を、通電のデータ（{@link PowerEntry}）から作る。Minecraft に依らない。
 * <ul>
 * <li>ワイヤーの流れ: 強さが 1 だけ違う、隣り合うワイヤー（同じ高さ・1 段上・1 段下）の、強い側 → 弱い側。ワイヤーは隣のワイヤーを
 * 「最大の強さ − 1」で更新するので、つながったワイヤーの強さの差は 1 以下になる。差が 1 より大きい組はつながっていない
 * （段差で切れている・別の配線）ので矢印にしない。同じ強さの組も矢印にしない</li>
 * <li>部品の出力の向き: 信号を出している信号源（リピーター・コンパレーター・オブザーバーなど）のうち、出す向きが 1〜2 のものは、その向きの矢印</li>
 * <li>全方向へ出す信号源（出す向きが {@value #RADIATE_MIN_DIRS} 以上。トーチ・レバー・レッドストーンブロックなど）は、矢印にせず
 * 「放射」の印（輪）にする。向きを 5〜6 本の矢印にすると回路が見えなくなるため</li>
 * </ul>
 */
public final class PowerLines {
	/** 出す向きがこれ以上ある信号源は、矢印ではなく放射の印にする。 */
	public static final int RADIATE_MIN_DIRS = 3;

	private PowerLines() {
	}

	/** 隣り合う 2 つのブロック（from → to）の矢印。 */
	public record Arrow(long from, long to) {
	}

	public record Result(List<Arrow> wireFlows, List<Arrow> outputs, List<Long> radiating) {
	}

	public static Result build(List<PowerEntry> entries) {
		Map<Long, Integer> wires = new HashMap<>();
		for (PowerEntry entry : entries) {
			if (entry.kind() == PowerMath.WIRE) {
				wires.put(entry.pos(), entry.level());
			}
		}
		List<Arrow> flows = new ArrayList<>();
		List<Arrow> outputs = new ArrayList<>();
		List<Long> radiating = new ArrayList<>();
		for (PowerEntry entry : entries) {
			if (entry.kind() == PowerMath.WIRE) {
				wireFlows(entry, wires, flows);
			} else if (entry.kind() == PowerMath.SOURCE && entry.level() > 0 && entry.dirs() != 0) {
				if (Integer.bitCount(entry.dirs()) >= RADIATE_MIN_DIRS) {
					radiating.add(entry.pos());
				} else {
					for (int d = 0; d < 6; d++) {
						if (PowerMath.hasDir(entry.dirs(), d)) {
							outputs.add(new Arrow(entry.pos(), PosMath.neighbor(entry.pos(), d)));
						}
					}
				}
			}
		}
		return new Result(flows, outputs, radiating);
	}

	/**
	 * 「通電」の印を付けるエントリ。切れている信号源（出力 0）は出さない（回路の中に切れたレバー・リピーターが多いと印だらけになる）。
	 * ワイヤーが乗っているブロック（真下）が受ける動力（vanilla ではワイヤーが真下のブロックを強く動かす）は、ワイヤーの数字と
	 * 重なって読めなくなるので出さない（ワイヤーの強さがそのまま分かる）。位置の順は保つ。
	 */
	public static List<PowerEntry> markable(List<PowerEntry> entries) {
		java.util.Set<Long> wires = new java.util.HashSet<>();
		for (PowerEntry entry : entries) {
			if (entry.kind() == PowerMath.WIRE) {
				wires.add(entry.pos());
			}
		}
		List<PowerEntry> out = new ArrayList<>();
		for (PowerEntry entry : entries) {
			if (entry.kind() == PowerMath.SOURCE && entry.level() <= 0) {
				continue;
			}
			if ((entry.kind() == PowerMath.STRONG || entry.kind() == PowerMath.WEAK) && wires.contains(PosMath.neighbor(entry.pos(), 1))) {
				continue;
			}
			out.add(entry);
		}
		return out;
	}

	private static void wireFlows(PowerEntry wire, Map<Long, Integer> wires, List<Arrow> out) {
		if (wire.level() <= 0) {
			return;
		}
		for (int d = 2; d < 6; d++) {
			long side = PosMath.neighbor(wire.pos(), d);
			for (int dy = -1; dy <= 1; dy++) {
				long other = dy == 0 ? side : PosMath.offset(side, 0, dy, 0);
				Integer level = wires.get(other);
				if (level != null && level == wire.level() - 1) {
					out.add(new Arrow(wire.pos(), other));
				}
			}
		}
	}
}
