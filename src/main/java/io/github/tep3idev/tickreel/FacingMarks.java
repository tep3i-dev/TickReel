package io.github.tep3idev.tickreel;

/**
 * 「向き」の表示の矢印と印の位置を、装置の種類とブロックの状態の向きから計算する。Minecraft に依らない。
 * 向きは Direction#ordinal の順（{@link PosMath} と同じ。0 下・1 上・2 北・3 南・4 西・5 東）。座標はブロックの下面の角（最小の x・y・z）から。
 * <ul>
 * <li>矢印は出す側・動かす側へ向ける。リピーター・コンパレーター・オブザーバーの向きのプロパティは入力側（見ている側）なので、反対側へ出す。
 * ピストン・ディスペンサー・ドロッパー・クラフターはプロパティの向き、ホッパーは送り先</li>
 * <li>オブザーバーは、見ている面（プロパティの側）にも印を付ける</li>
 * <li>「方向」の矢印（ブロックの中心の列・下端 + 0.22）と同時に出しても重ならないように、高くして横へずらす</li>
 * <li>リピーター・コンパレーター・オブザーバーには遅延（ゲーム tick）を「4t」の形で添える。中心の列は変化順・予約・通電の文字が使うので、
 * 矢印と反対の側の角に置く</li>
 * </ul>
 */
public final class FacingMarks {
	/** 矢印の高さ（ブロックの下面から）。上下向きの矢印は、この高さを中心に縦に伸びる。 */
	public static final double ARROW_Y = 0.55;
	/** 矢印に直角（水平）な向きへずらす幅。上下向きは x・z の両方へずらす（東西・南北のどちらから見ても中心の列から離れる）。 */
	public static final double SIDE_OFFSET = 0.24;
	public static final double VERTICAL_OFFSET = 0.2;
	/** 矢印の始点・終点（ブロックの中心からの距離。負は後ろ側）。装置の中から前へ少し突き出す。 */
	public static final double ARROW_START = -0.25;
	public static final double ARROW_END = 0.65;
	/** 見ている面の印は、面から少し外に置く（ブロックの中心からの距離）。 */
	public static final double WATCH_DISTANCE = 0.52;

	/** 遅延の数字の位置: 矢印と反対の側と、矢印の前後へずらす幅（中心の列から）、文字の下端の高さ（ブロックの下面から）。 */
	public static final double DELAY_OFFSET = 0.36;
	public static final double DELAY_Y = 0.62;

	private FacingMarks() {
	}

	public enum Device {
		REPEATER, COMPARATOR, OBSERVER, PISTON, DISPENSER, DROPPER, HOPPER, CRAFTER
	}

	/** arrow = 矢印の向き。watch = 見ている面の向き（印を付けないものは {@link #NONE}）。delay = 遅延の tick 数（出さないものは 0）。 */
	public record Mark(int arrow, int watch, int delay) {
		/** 矢印が上か下を向くか。 */
		public boolean vertical() {
			return arrow < 2;
		}
	}

	public static final int NONE = -1;

	public record Point(double x, double y, double z) {
	}

	public record Segment(Point start, Point end) {
	}

	/**
	 * facing = ブロックの状態の向きのプロパティ（クラフターは ORIENTATION の front）。setting = リピーターの DELAY（1〜4。ほかの装置では使わない）。
	 */
	public static Mark of(Device device, int facing, int setting) {
		int delay = delayTicks(device, setting);
		return switch (device) {
			case REPEATER, COMPARATOR -> new Mark(opposite(facing), NONE, delay);
			case OBSERVER -> new Mark(opposite(facing), facing, delay);
			case PISTON, DISPENSER, DROPPER, HOPPER, CRAFTER -> new Mark(facing, NONE, delay);
		};
	}

	/** 装置の遅延（ゲーム tick）。リピーターは DELAY の 1 段が 2 tick、コンパレーターとオブザーバーは 2 tick で固定。ほかは 0（出さない）。 */
	public static int delayTicks(Device device, int setting) {
		return switch (device) {
			case REPEATER -> setting * 2;
			case COMPARATOR, OBSERVER -> 2;
			case PISTON, DISPENSER, DROPPER, HOPPER, CRAFTER -> 0;
		};
	}

	/** 数字の表記（日英同じ）。 */
	public static String delayLabel(int ticks) {
		return ticks + "t";
	}

	/**
	 * 水平向きの装置の遅延の数字の位置（下端の中央）。矢印と反対の側の角で、前後は画面の上になる方（通電の文字が下に出るため）。
	 * upX・upZ はカメラの上向きの水平成分。前後のどちらでもないとき（矢印が画面の左右を向くとき）は、入力側にする。
	 */
	public static Point delayPoint(int direction, double upX, double upZ) {
		double dx = step(direction, 0);
		double dz = step(direction, 2);
		double along = dx * upX + dz * upZ > 0.1 ? DELAY_OFFSET : -DELAY_OFFSET;
		return new Point(0.5 + dz * DELAY_OFFSET + dx * along, DELAY_Y, 0.5 - dx * DELAY_OFFSET + dz * along);
	}

	/** 反対の向き（下⇔上・北⇔南・西⇔東は、番号が 2 つずつの組）。 */
	public static int opposite(int direction) {
		return direction ^ 1;
	}

	public static Segment arrow(int direction) {
		double dx = step(direction, 0);
		double dy = step(direction, 1);
		double dz = step(direction, 2);
		// 水平向きは、矢印の向きに対して同じ側へずらす
		double cx = 0.5 + (dy != 0 ? VERTICAL_OFFSET : -dz * SIDE_OFFSET);
		double cy = ARROW_Y;
		double cz = 0.5 + (dy != 0 ? VERTICAL_OFFSET : dx * SIDE_OFFSET);
		return new Segment(new Point(cx + dx * ARROW_START, cy + dy * ARROW_START, cz + dz * ARROW_START),
				new Point(cx + dx * ARROW_END, cy + dy * ARROW_END, cz + dz * ARROW_END));
	}

	/** 上下向きの「上」「下」の文字の位置（下端の中央）。矢印と反対の角へずらして重ねない。 */
	public static Point verticalLabel() {
		return new Point(0.5 - VERTICAL_OFFSET, ARROW_Y - 0.15, 0.5 - VERTICAL_OFFSET);
	}

	/** 見ている面の印の位置（面の中心の少し外）。 */
	public static Point watchPoint(int direction) {
		return new Point(0.5 + step(direction, 0) * WATCH_DISTANCE, 0.5 + step(direction, 1) * WATCH_DISTANCE,
				0.5 + step(direction, 2) * WATCH_DISTANCE);
	}

	private static int step(int direction, int axis) {
		long at = PosMath.neighbor(PosMath.pack(0, 0, 0), direction);
		return axis == 0 ? PosMath.x(at) : axis == 1 ? PosMath.y(at) : PosMath.z(at);
	}
}
