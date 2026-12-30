package io.github.tep3idev.tickreel;

/**
 * 再生バーのトラックをマウスでドラッグしてシークするときの状態（Minecraft に依らない純粋な状態機械）。
 * 記録の範囲内（目標 ≦ 先端）は、ドラッグ中も目標を送る。ただし送りすぎないよう、押した最初と、{@link #tick()}（20 回/秒で呼ぶ）の
 * ときだけ、最後の目標が前回送った値と違えば 1 回送る。先端より右（先端の先）は、ドラッグ中は送らず目標（ghost）を見せるだけにして、
 * 離したとき（{@link #release}）にだけ確定して返す。
 * 返す値は「送る目標の tick」。送らないときは {@link #NONE}。
 */
public final class DragSeek {
	/** 送るものが無い・値が無い */
	public static final long NONE = Long.MIN_VALUE;

	private boolean active;
	private boolean hasSent;
	private long lastSent;
	private long pending = NONE;
	private long knob = NONE;
	private long ghost = NONE;

	public boolean active() {
		return active;
	}

	/** つまみの表示位置（最後に記録の範囲内で選んだ tick）。まだ無ければ NONE。 */
	public long knob() {
		return knob;
	}

	/** 先端の先を指しているときの目標（離したときに計算する）。範囲内なら NONE。 */
	public long ghost() {
		return ghost;
	}

	/** 押した。範囲内ならすぐに送る目標を返す（クリックだけでもシークになる）。 */
	public long press(long target, long tip) {
		active = true;
		hasSent = false;
		lastSent = NONE;
		pending = NONE;
		knob = NONE;
		ghost = NONE;
		return update(target, tip, true);
	}

	/** ドラッグで動いた。送るのは {@link #tick()} か、まだ 1 度も送っていないときだけ。 */
	public long move(long target, long tip) {
		if (!active) {
			return NONE;
		}
		return update(target, tip, false);
	}

	private long update(long target, long tip, boolean forceSend) {
		if (target > tip) {
			ghost = target;
			pending = NONE;
			return NONE;
		}
		ghost = NONE;
		knob = target;
		pending = target;
		if (forceSend || !hasSent) {
			return take();
		}
		return NONE;
	}

	/** 20 回/秒で呼ぶ。たまった最後の目標が前回送った値と違えば返す。 */
	public long tick() {
		if (!active || pending == NONE) {
			return NONE;
		}
		return take();
	}

	private long take() {
		long target = pending;
		pending = NONE;
		if (hasSent && target == lastSent) {
			return NONE;
		}
		hasSent = true;
		lastSent = target;
		return target;
	}

	/** 離した。先端の先なら確定して返す。範囲内なら、最後の目標がまだ送られていなければ返す。 */
	public long release(long target, long tip) {
		if (!active) {
			return NONE;
		}
		active = false;
		ghost = NONE;
		pending = NONE;
		if (target > tip) {
			return target;
		}
		if (hasSent && target == lastSent) {
			return NONE;
		}
		hasSent = true;
		lastSent = target;
		return target;
	}

	/** 中止（画面が閉じたなど）。何も送らない。 */
	public void cancel() {
		active = false;
		pending = NONE;
		ghost = NONE;
		knob = NONE;
	}
}
