package io.github.tep3idev.tickreel.history;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * BUD 状態（動力を受けている判定と、今の状態が食い違っている）の判定。Minecraft に依らない。
 *
 * 対象はピストン（active = 伸びている）と、ディスペンサー・ドロッパー（active = triggered）。vanilla はどちらも、
 * 近隣更新が来たときにだけ「動力を受けているか」を調べて状態を変える。準接続（QC。真上のマスの隣の動力でも受電と判定される）は
 * 近隣更新を起こさないので、受電の判定と状態が食い違ったまま残ることがある。それを frame の終わりに拾う。
 */
public final class BudMath {
	/** 食い違っていない */
	public static final int NONE = 0;
	/** 動力を受けていると判定されるのに、動いていない（ピストンは縮んだまま・ディスペンサーは triggered が false） */
	public static final int POWERED_IDLE = 1;
	/** 動力を受けていないのに、動いた状態のまま（ピストンは伸びたまま・ディスペンサーは triggered が true） */
	public static final int UNPOWERED_ACTIVE = 2;

	private BudMath() {
	}

	/**
	 * 食い違いの種類を返す。
	 * <ul>
	 * <li>powered: いま動力を受けていると判定されるか（準接続を含む）</li>
	 * <li>active: 今の状態は「動いた」側か</li>
	 * <li>canAct: 動力を受けたら動けるか（ピストンは押す先が詰まっていれば動けない = 正常な待ち。ディスペンサーは常に true）</li>
	 * <li>inMotion: 動き途中か（ピストンの先が moving_piston の間は状態が揃うまでの過渡なので判定しない）</li>
	 * </ul>
	 */
	public static int judge(boolean powered, boolean active, boolean canAct, boolean inMotion) {
		if (inMotion) {
			return NONE;
		}
		if (powered && !active) {
			return canAct ? POWERED_IDLE : NONE;
		}
		if (!powered && active) {
			return UNPOWERED_ACTIVE;
		}
		return NONE;
	}

	/** 受電の判定が、準接続（真上のマスの隣の動力）だけによるか。 */
	public static boolean viaQc(boolean powered, boolean directPowered) {
		return powered && !directPowered;
	}

	/** now に、before には無かった BUD（同じ位置・同じ種類）が 1 つでもあるか。= BUD の始まりがあるか。 */
	public static boolean hasNewEntry(List<BudEntry> now, List<BudEntry> before) {
		if (now.isEmpty()) {
			return false;
		}
		Set<Key> seen = new HashSet<>();
		for (BudEntry entry : before) {
			seen.add(new Key(entry.pos(), entry.kind()));
		}
		for (BudEntry entry : now) {
			if (!seen.contains(new Key(entry.pos(), entry.kind()))) {
				return true;
			}
		}
		return false;
	}

	private record Key(long pos, int kind) {
	}
}
