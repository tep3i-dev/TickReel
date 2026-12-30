package io.github.tep3idev.tickreel;

/**
 * 表示モード（再生バーの一番下の段のボタン。Alt+1〜8 で切り替え）。順番が Alt+数字の番号（1 から）。新しいモードは末尾に足す（番号を変えない）。
 * 8 つとも実装してある（implemented は、押せないモードを置くための仕組みで、今はすべて true）。
 * 色は docs/ui-mock.html の凡例（向きは後から足した桃色）（RGB。描くときに不透明度を付ける）。
 * 既定の on / off: 通電・方向・変化順・予約・RT・BUD は on、更新（NC・PP の矢印は数が多い）と向き（装置すべてに矢印が出る）は off。
 */
public enum DisplayMode {
	POWER("power", 0xFF5A3C, true, true),
	DIRECTION("direction", 0xFFD27A, true, true),
	ORDER("order", 0x5FE1FF, true, true),
	FLOW("flow", 0xFF9B3D, true, false),
	SCHEDULE("schedule", 0xFFE066, true, true),
	RANDOM("random", 0x7DFF8A, true, true),
	BUD("bud", 0xFFB020, true, true),
	FACING("facing", 0xFF8AD8, true, false);

	private final String id;
	private final int rgb;
	private final boolean implemented;
	private final boolean defaultOn;

	DisplayMode(String id, int rgb, boolean implemented, boolean defaultOn) {
		this.id = id;
		this.rgb = rgb;
		this.implemented = implemented;
		this.defaultOn = defaultOn;
	}

	public String id() {
		return id;
	}

	public int rgb() {
		return rgb;
	}

	/** この版で効くか（効かないものは押せない）。 */
	public boolean implemented() {
		return implemented;
	}

	public boolean defaultOn() {
		return defaultOn;
	}

	/** Alt+数字の番号（1〜8）。 */
	public int number() {
		return ordinal() + 1;
	}

	/** Alt+数字の番号から。範囲外は null。 */
	public static DisplayMode byNumber(int number) {
		DisplayMode[] all = values();
		return number >= 1 && number <= all.length ? all[number - 1] : null;
	}

	/** 設定ファイルの id から。知らないものは null。 */
	public static DisplayMode byId(String id) {
		for (DisplayMode mode : values()) {
			if (mode.id.equals(id)) {
				return mode;
			}
		}
		return null;
	}
}
