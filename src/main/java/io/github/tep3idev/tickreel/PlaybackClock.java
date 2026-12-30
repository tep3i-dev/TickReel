package io.github.tep3idev.tickreel;

import java.util.Locale;

/**
 * 再生の時計の純粋な部分（Minecraft に依らない）。状態は停止中・再生・逆再生の 3 つと、速度の段階。
 *
 * サーバー tick は停止中も 20 回/秒で回るので、毎 tick {@link #tick} を呼ぶ。速度（tick/秒）÷ 20 を足していき、
 * 1 以上になるたびに 1 frame ぶん動かす（{@link Due}）。速度は最大 20 tick/秒なので、1 回の呼び出しで 2 frame 以上は動かない。
 * 小数の足し算の誤差が出ないように、速度の 4 倍を整数で持ち、しきい値も 4 倍（80）で比べる。
 * 始めた直後の最初の tick で 1 frame 動く（遅い速度でも押してすぐ動くように）。
 */
public final class PlaybackClock {
	public enum Mode {
		STOPPED(0),
		FORWARD(1),
		REVERSE(2);

		private final int id;

		Mode(int id) {
			this.id = id;
		}

		public int id() {
			return id;
		}

		/** 知らない id は停止中として扱う。 */
		public static Mode fromId(int id) {
			for (Mode mode : values()) {
				if (mode.id == id) {
					return mode;
				}
			}
			return STOPPED;
		}
	}

	/** 1 回の {@link #tick} で動かす frame。 */
	public enum Due {
		NONE,
		/** 1 frame 進む（記録の範囲内ならなぞり、先端の先なら実際に計算する） */
		FORWARD,
		/** 1 frame 戻る */
		BACK
	}

	/** 速度の段階（tick/秒）の 4 倍: 0.25 / 0.5 / 1 / 2 / 5 / 10 / 20。 */
	private static final int[] QUARTERS = {1, 2, 4, 8, 20, 40, 80};
	/** 1 frame ぶんに必要な量。20 サーバー tick/秒 × 4。 */
	private static final int THRESHOLD = 80;
	public static final int SPEED_COUNT = QUARTERS.length;
	public static final int DEFAULT_SPEED_INDEX = 3;

	private Mode mode = Mode.STOPPED;
	private int speedIndex = DEFAULT_SPEED_INDEX;
	private int accumulated;

	public Mode mode() {
		return mode;
	}

	public int speedIndex() {
		return speedIndex;
	}

	/** いまの速度（tick/秒）。 */
	public double speed() {
		return speed(speedIndex);
	}

	public static double speed(int index) {
		return QUARTERS[clampIndex(index)] / 4.0;
	}

	public static int clampIndex(int index) {
		return Math.max(0, Math.min(SPEED_COUNT - 1, index));
	}

	/** 速度（tick/秒）から段階の番号を探す。段階に無い値は -1。 */
	public static int indexOf(double speed) {
		for (int i = 0; i < SPEED_COUNT; i++) {
			if (speed(i) == speed) {
				return i;
			}
		}
		return -1;
	}

	/** 表示用（0.25・0.5・1・2…）。 */
	public static String format(int index) {
		double speed = speed(index);
		return speed == Math.rint(speed) ? String.valueOf((long) speed) : String.format(Locale.ROOT, "%s", speed);
	}

	/** 再生・逆再生を始める。最初の tick で 1 frame 動く。 */
	public void start(Mode newMode) {
		if (newMode == Mode.STOPPED) {
			stop();
			return;
		}
		mode = newMode;
		accumulated = THRESHOLD - QUARTERS[speedIndex];
	}

	/** 止める（手動の操作・分岐・編集・再開・端に着いたとき）。 */
	public void stop() {
		mode = Mode.STOPPED;
		accumulated = 0;
	}

	/** 速度の段階を変える（再生中でもよい）。 */
	public void setSpeedIndex(int index) {
		speedIndex = clampIndex(index);
		// 速くしたあとに溜まった量が 1 frame 以上にならないよう、しきい値の手前に収める
		accumulated = Math.min(accumulated, THRESHOLD - 1);
	}

	/**
	 * 逆再生で一番古い記録に着いていたら止める。止めたら true。
	 * 逆再生の 1 frame を動かした直後にも呼ぶ（次の tick まで待たずに止まる）。
	 */
	public boolean settle(boolean atOldest) {
		if (mode == Mode.REVERSE && atOldest) {
			stop();
			return true;
		}
		return false;
	}

	/** サーバー tick の終わりごとに 1 回呼ぶ。動かす frame を返す。 */
	public Due tick(boolean atOldest) {
		if (mode == Mode.STOPPED || settle(atOldest)) {
			return Due.NONE;
		}
		accumulated += QUARTERS[speedIndex];
		if (accumulated < THRESHOLD) {
			return Due.NONE;
		}
		accumulated -= THRESHOLD;
		return mode == Mode.FORWARD ? Due.FORWARD : Due.BACK;
	}
}
