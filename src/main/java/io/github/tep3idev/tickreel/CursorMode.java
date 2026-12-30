package io.github.tep3idev.tickreel;

/** 再生バーのカーソルを出すキーの使い方。設定ファイルには id（hold / toggle）で載せる。 */
public enum CursorMode {
	/** 押している間だけ出る */
	HOLD("hold"),
	/** 押すたびに出る・消える */
	TOGGLE("toggle");

	public static final CursorMode DEFAULT = HOLD;

	private final String id;

	CursorMode(String id) {
		this.id = id;
	}

	public String id() {
		return id;
	}

	/** 知らない値・null は既定（押している間）。 */
	public static CursorMode fromId(String id) {
		if (id != null) {
			for (CursorMode mode : values()) {
				if (mode.id.equalsIgnoreCase(id.trim())) {
					return mode;
				}
			}
		}
		return DEFAULT;
	}
}
