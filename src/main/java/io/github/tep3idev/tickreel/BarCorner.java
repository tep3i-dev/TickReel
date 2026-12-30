package io.github.tep3idev.tickreel;

/** 再生バー（と「記録中」の表示）を置く画面の隅。設定ファイル・コマンドには id（tl / tr / bl / br）で載せる。 */
public enum BarCorner {
	TOP_LEFT("tl"),
	TOP_RIGHT("tr"),
	BOTTOM_LEFT("bl"),
	BOTTOM_RIGHT("br");

	public static final BarCorner DEFAULT = BOTTOM_RIGHT;

	private final String id;

	BarCorner(String id) {
		this.id = id;
	}

	public String id() {
		return id;
	}

	public boolean isRight() {
		return this == TOP_RIGHT || this == BOTTOM_RIGHT;
	}

	public boolean isBottom() {
		return this == BOTTOM_LEFT || this == BOTTOM_RIGHT;
	}

	/** 左右だけ反対の隅（上下は同じ）。再生バーと反対側に出す 1 tick 内ログの置き場所。 */
	public BarCorner mirrorH() {
		return switch (this) {
			case TOP_LEFT -> TOP_RIGHT;
			case TOP_RIGHT -> TOP_LEFT;
			case BOTTOM_LEFT -> BOTTOM_RIGHT;
			case BOTTOM_RIGHT -> BOTTOM_LEFT;
		};
	}

	/** 知らない値・null は既定（右下）。 */
	public static BarCorner fromId(String id) {
		if (id != null) {
			for (BarCorner corner : values()) {
				if (corner.id.equalsIgnoreCase(id.trim())) {
					return corner;
				}
			}
		}
		return DEFAULT;
	}
}
