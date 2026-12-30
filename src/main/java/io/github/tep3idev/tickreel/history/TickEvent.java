package io.github.tep3idev.tickreel.history;

/**
 * 1 tick の中で起きた出来事 1 件（段 6）。Minecraft に依らない（ブロック・状態は registry の id で持つ）。
 *
 * seq は、その tick の中（ディメンションごと）の通し番号。parent は、この出来事の「原因」の出来事の seq
 * （例: 予約 tick の実行 → その中で起きたブロックの変化。無ければ -1）。
 * a・b の意味は種類ごと:
 * <ul>
 * <li>BLOCK: a = 変わる前の BlockState の id、b = 変わった後の BlockState の id</li>
 * <li>SCHEDULED_BLOCK / SCHEDULED_FLUID: a = 予約されていたブロック（液体）の registry id、b = 1 なら実行した（0 は、その位置のブロックが変わっていて実行されなかった）</li>
 * <li>RANDOM_TICK: a = ブロックの registry id（液体なら液体の id）、b = 0 ブロック / 1 液体</li>
 * <li>BLOCK_EVENT_QUEUED / BLOCK_EVENT_RUN: a = ブロックの registry id、b = (種類 b0 &lt;&lt; 16) | (b1 の下位 16 bit)。ピストンは b0 = 0 伸びる・1 縮む・2 縮む（すぐ完了）、b1 = 向き</li>
 * <li>PLAYER: a = 操作（{@link #PLAYER_DESTROY} / {@link #PLAYER_USE_BLOCK} / {@link #PLAYER_USE_ITEM}）、b = 対象のブロックの registry id（無ければ 0）</li>
 * <li>NEIGHBOR_UPDATE（近隣更新 NC。段 7）: pos = 届いた先、a = 変わったブロック（出所）の registry id、b = 出所の位置の相対座標（{@link #packOrigin}。不明なら {@link #NO_ORIGIN}）</li>
 * <li>SHAPE_UPDATE（形の更新 PP。段 7）: pos = 届いた先（形を更新されるブロック）、a = 変わった隣（出所）のブロックの registry id、b = 出所の位置の相対座標（{@link #packOrigin}）</li>
 * </ul>
 * changed は、その出来事の間（子の出来事を含む）にブロックの変化があったか。BLOCK 自身は常に true。
 */
public record TickEvent(int seq, Kind kind, int parent, long pos, int a, int b, boolean changed) {
	public static final int PLAYER_DESTROY = 0;
	public static final int PLAYER_USE_BLOCK = 1;
	public static final int PLAYER_USE_ITEM = 2;

	public enum Kind {
		BLOCK(0),
		SCHEDULED_BLOCK(1),
		SCHEDULED_FLUID(2),
		RANDOM_TICK(3),
		BLOCK_EVENT_QUEUED(4),
		BLOCK_EVENT_RUN(5),
		PLAYER(6),
		NEIGHBOR_UPDATE(7),
		SHAPE_UPDATE(8);

		private final int id;

		Kind(int id) {
			this.id = id;
		}

		public int id() {
			return id;
		}

		/** 近隣更新・形の更新（段 7）。件数が多いので、frame の中で別枠の上限と「何も起きなかった数」を持つ。 */
		public boolean isUpdate() {
			return this == NEIGHBOR_UPDATE || this == SHAPE_UPDATE;
		}

		/** 知らない id は null。 */
		public static Kind fromId(int id) {
			for (Kind kind : values()) {
				if (kind.id == id) {
					return kind;
				}
			}
			return null;
		}
	}

	public TickEvent withChanged(boolean value) {
		return new TickEvent(seq, kind, parent, pos, a, b, value);
	}

	public static int packBlockEvent(int b0, int b1) {
		return (b0 << 16) | (b1 & 0xFFFF);
	}

	public static int blockEventType(int packed) {
		return packed >> 16;
	}

	public static int blockEventData(int packed) {
		return packed & 0xFFFF;
	}

	// ---- 近隣更新・形の更新の出所（届いた先からの相対座標。各軸 -127〜127）----

	/** 出所が分からない（Level#neighborChanged を直接呼ぶ更新など）。 */
	public static final int NO_ORIGIN = 0;
	private static final int ORIGIN_KNOWN = 1 << 24;

	/** 出所の位置（届いた先との差。各軸 -127〜127）を 1 つの int にする。範囲を超えたら出所不明にする。 */
	public static int packOrigin(int dx, int dy, int dz) {
		if (Math.abs(dx) > 127 || Math.abs(dy) > 127 || Math.abs(dz) > 127) {
			return NO_ORIGIN;
		}
		return ORIGIN_KNOWN | ((dx & 0xFF) << 16) | ((dy & 0xFF) << 8) | (dz & 0xFF);
	}

	public static boolean hasOrigin(int packed) {
		return (packed & ORIGIN_KNOWN) != 0;
	}

	public static int originDx(int packed) {
		return (byte) (packed >> 16);
	}

	public static int originDy(int packed) {
		return (byte) (packed >> 8);
	}

	public static int originDz(int packed) {
		return (byte) packed;
	}

	/** 近隣更新・形の更新の出所が分かるか。 */
	public boolean hasOrigin() {
		return kind.isUpdate() && hasOrigin(b);
	}
}
