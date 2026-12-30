package io.github.tep3idev.tickreel;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;

/** config/tickreel.json。記録の範囲（半径）・長さ・メモリの上限と、再生バーの位置。Cloth Config は使わず Gson で自前に持つ。 */
public final class StepConfig {
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

	/** プレイヤーの周りのチャンク半径 */
	private int radius = StepMath.DEFAULT_RADIUS;
	/** 記録する tick 数 */
	private int history = StepMath.DEFAULT_HISTORY;
	/** 記録が使うメモリの上限（メガバイト。見積もり） */
	private int memoryMb = StepMath.DEFAULT_MEMORY_MB;
	/** 再生バーを置く隅（クライアント側の見た目の設定。tl / tr / bl / br） */
	private String barCorner = BarCorner.DEFAULT.id();
	/** 再生バーを小さくする（トラックとボタンの一部を隠す。バーの ▭ ボタンで切り替える） */
	private boolean compactBar = false;
	/** カーソルを出すキーの使い方（hold = 押している間 / toggle = 切り替え） */
	private String cursorMode = CursorMode.DEFAULT.id();
	/** 表示モードの on / off（キーは {@link DisplayMode#id()}。書かれていないものは既定）。再生バーのボタン・Alt+1〜8 で切り替える */
	private Map<String, Boolean> displayModes = new LinkedHashMap<>();
	/** 1 tick 内ログをたたんでいる（見出しだけにする） */
	private boolean logFolded = false;

	private static StepConfig instance = new StepConfig();

	public static StepConfig get() {
		return instance;
	}

	public int radius() {
		return StepMath.clampRadius(radius);
	}

	public int history() {
		return StepMath.clampHistory(history);
	}

	public int memoryMb() {
		return StepMath.clampMemoryMb(memoryMb);
	}

	public long memoryLimitBytes() {
		return StepMath.memoryBytes(memoryMb());
	}

	public BarCorner barCorner() {
		return BarCorner.fromId(barCorner);
	}

	public CursorMode cursorMode() {
		return CursorMode.fromId(cursorMode);
	}

	public void setCursorMode(CursorMode value) {
		cursorMode = value.id();
		save();
	}

	public boolean compactBar() {
		return compactBar;
	}

	public void setCompactBar(boolean value) {
		compactBar = value;
		save();
	}

	/** その表示モードが on か。まだ実装していないモード（段 7）は常に off。 */
	public boolean modeOn(DisplayMode mode) {
		if (!mode.implemented()) {
			return false;
		}
		Boolean value = displayModes == null ? null : displayModes.get(mode.id());
		return value != null ? value : mode.defaultOn();
	}

	public void setMode(DisplayMode mode, boolean on) {
		if (displayModes == null) {
			displayModes = new LinkedHashMap<>();
		}
		displayModes.put(mode.id(), on);
		save();
	}

	/** 切り替えて、切り替えたあとの値を返す。まだ実装していないモードは何もしない（false を返す）。 */
	public boolean toggleMode(DisplayMode mode) {
		if (!mode.implemented()) {
			return false;
		}
		boolean now = !modeOn(mode);
		setMode(mode, now);
		return now;
	}

	public boolean logFolded() {
		return logFolded;
	}

	public void setLogFolded(boolean value) {
		logFolded = value;
		save();
	}

	public void setBarCorner(BarCorner value) {
		barCorner = value.id();
		save();
	}

	public void setMemoryMb(int value) {
		memoryMb = StepMath.clampMemoryMb(value);
		save();
	}

	public void setRadius(int value) {
		radius = StepMath.clampRadius(value);
		save();
	}

	public void setHistory(int value) {
		history = StepMath.clampHistory(value);
		save();
	}

	private static Path path() {
		return FabricLoader.getInstance().getConfigDir().resolve("tickreel.json");
	}

	public static void load() {
		Path path = path();
		if (Files.exists(path)) {
			try (Reader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
				StepConfig loaded = GSON.fromJson(reader, StepConfig.class);
				if (loaded != null) {
					instance = loaded;
				}
			} catch (IOException | RuntimeException e) {
				TickReel.LOGGER.warn("tickreel.json を読めませんでした（既定値を使います）", e);
			}
		}
		instance.radius = instance.radius();
		instance.history = instance.history();
		instance.memoryMb = instance.memoryMb();
		instance.barCorner = instance.barCorner().id();
		instance.cursorMode = instance.cursorMode().id();
		if (instance.displayModes == null) {
			instance.displayModes = new LinkedHashMap<>();
		}
		if (!Files.exists(path)) {
			instance.save();
		}
	}

	public void save() {
		Path path = path();
		try {
			Files.createDirectories(path.getParent());
			try (Writer writer = Files.newBufferedWriter(path, StandardCharsets.UTF_8)) {
				GSON.toJson(this, writer);
			}
		} catch (IOException e) {
			TickReel.LOGGER.warn("tickreel.json を書けませんでした", e);
		}
	}
}
