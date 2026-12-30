package io.github.tep3idev.tickreel;

import java.util.ArrayList;
import java.util.List;

/**
 * 設定画面の純粋な計算（Minecraft に依らない）。サーバー側の 3 つの値（半径・記録の長さ・メモリの上限）の入力の丸め・範囲の判定・
 * ワールドに入っているときに送る {@code /treel config ...} の組み立て。範囲は {@link StepMath} の clamp と同じ。
 */
public final class SettingsMath {
	private SettingsMath() {
	}

	/** サーバー側の設定項目。command は {@code /treel config <command> <値>} の名前。 */
	public enum Field {
		RADIUS("radius", StepMath.MIN_RADIUS, StepMath.MAX_RADIUS),
		HISTORY("history", StepMath.MIN_HISTORY, StepMath.MAX_HISTORY),
		MEMORY("memory", StepMath.MIN_MEMORY_MB, StepMath.MAX_MEMORY_MB);

		private final String command;
		private final int min;
		private final int max;

		Field(String command, int min, int max) {
			this.command = command;
			this.min = min;
			this.max = max;
		}

		public String command() {
			return command;
		}

		public int min() {
			return min;
		}

		public int max() {
			return max;
		}

		/** 入力欄に入れられる桁数（上限の桁数）。 */
		public int maxLength() {
			return Integer.toString(max).length();
		}

		public int clamp(int value) {
			return Math.max(min, Math.min(max, value));
		}
	}

	/** サーバー側の 3 つの値。 */
	public record Server(int radius, int history, int memoryMb) {
		public static Server of(StepConfig config) {
			return new Server(config.radius(), config.history(), config.memoryMb());
		}

		public int get(Field field) {
			return switch (field) {
				case RADIUS -> radius;
				case HISTORY -> history;
				case MEMORY -> memoryMb;
			};
		}

		public Server with(Field field, int value) {
			int v = field.clamp(value);
			return switch (field) {
				case RADIUS -> new Server(v, history, memoryMb);
				case HISTORY -> new Server(radius, v, memoryMb);
				case MEMORY -> new Server(radius, history, v);
			};
		}
	}

	/** 数字（0〜9）だけを残し、その項目の最大の桁数で切る。入力欄の応答で使う。 */
	public static String digitsOnly(String text, Field field) {
		StringBuilder out = new StringBuilder();
		if (text != null) {
			for (int i = 0; i < text.length() && out.length() < field.maxLength(); i++) {
				char c = text.charAt(i);
				if (c >= '0' && c <= '9') {
					out.append(c);
				}
			}
		}
		return out.toString();
	}

	/** 入力が数字として読めるか（空でなく、数字だけ）。 */
	public static boolean isNumber(String text) {
		if (text == null || text.isEmpty()) {
			return false;
		}
		for (int i = 0; i < text.length(); i++) {
			char c = text.charAt(i);
			if (c < '0' || c > '9') {
				return false;
			}
		}
		return true;
	}

	/** 入力が範囲の中の数字か（範囲外・空・数字でないものは false。画面で範囲の表示を赤くする）。 */
	public static boolean inRange(String text, Field field) {
		if (!isNumber(text) || text.length() > 9) {
			return false;
		}
		int value = Integer.parseInt(text);
		return value >= field.min() && value <= field.max();
	}

	/** 入力を値にする。空・数字でないものは fallback、範囲外は範囲に丸める（StepMath の clamp と同じ）。 */
	public static int parse(String text, Field field, int fallback) {
		if (!isNumber(text)) {
			return fallback;
		}
		if (text.length() > 9) {
			return field.max();
		}
		return field.clamp(Integer.parseInt(text));
	}

	/** 3 つの入力欄の文字から、確定する値を作る（読めない欄は now のまま、範囲外は丸める）。 */
	public static Server parse(Server now, String radius, String history, String memory) {
		return new Server(parse(radius, Field.RADIUS, now.radius()), parse(history, Field.HISTORY, now.history()),
				parse(memory, Field.MEMORY, now.memoryMb()));
	}

	/** その値を設定する {@code /treel config ...}（先頭の / なし。{@code ClientPacketListener#sendCommand} に渡す形）。 */
	public static String command(Field field, int value) {
		return "treel config " + field.command() + " " + field.clamp(value);
	}

	/** before から after へ変えるために送るコマンド（変わった項目だけ。順番は半径・長さ・メモリ）。 */
	public static List<String> commands(Server before, Server after) {
		List<String> out = new ArrayList<>();
		for (Field field : Field.values()) {
			if (before.get(field) != after.get(field)) {
				out.add(command(field, after.get(field)));
			}
		}
		return out;
	}
}
