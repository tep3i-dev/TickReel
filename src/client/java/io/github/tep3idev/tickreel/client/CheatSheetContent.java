package io.github.tep3idev.tickreel.client;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import net.minecraft.client.KeyMapping;
import net.minecraft.network.chat.Component;

import io.github.tep3idev.tickreel.CursorMode;
import io.github.tep3idev.tickreel.DisplayMode;
import io.github.tep3idev.tickreel.PlaybackClock;
import io.github.tep3idev.tickreel.StepConfig;

/**
 * チートシート（{@link CheatSheetScreen}）の説明の対応表。キーの表示と文は、開くたびにいまの割り当てと設定から作る。
 * <p>
 * 「部分」は、バーのボタン・時間の帯・表示モードなどの 1 つを指す名前（{@link #element} と {@link DisplayMode#id}、
 * {@link #TRACK}・{@link #CURSOR}・{@link #JUMP}・{@link #LOG}）。「項目」（{@link Topic}）は 1 つ以上の部分をまとめて説明し、
 * 選ぶとその部分と、同じ部分を含む説明がまとめて光る。
 */
final class CheatSheetContent {
	static final String TRACK = "track";
	/** バーの一番下の案内の文。 */
	static final String CURSOR = "cursor";
	/** tick を選んで移動する画面（バーには無い）。 */
	static final String JUMP = "jump";
	static final String LOG = "log";
	/** 表示モード全部の項目。 */
	static final String MODES = "modes";

	/** キーの表示。element = この表示だけを選ぶときの部分（無ければ null）。unbound = 割り当てなし。 */
	record KeyCap(String element, Component text, boolean unbound) {
	}

	/** バーの横（狭い画面では上）の説明の 1 つ。joiner = キーの表示の間に入れる文字（無ければ null）。 */
	record Note(String topic, Component label, List<KeyCap> caps, String joiner) {
	}

	/** 選んだときに出す、少し詳しい説明。text は無ければ null。 */
	record Topic(String id, Set<String> elements, Component title, Component text, List<KeyCap> caps) {
	}

	private final Map<String, Topic> topics = new LinkedHashMap<>();
	/** バーの段（状態・時間の帯・操作・表示モード・案内）ごとの説明。 */
	final List<List<Note>> rows = new ArrayList<>();

	static String element(PlaybackBar.Button button) {
		return button.name().toLowerCase(Locale.ROOT);
	}

	Topic topic(String id) {
		return id == null ? null : topics.get(id);
	}

	Collection<Topic> topics() {
		return topics.values();
	}

	static CheatSheetContent create() {
		CheatSheetContent content = new CheatSheetContent();
		content.build();
		return content;
	}

	private void build() {
		KeyCap freeze = cap("resume", "toggle_freeze");
		KeyCap settings = cap("settings", "open_settings");
		KeyCap first = cap("first", "seek_first");
		KeyCap last = cap("last", "seek_last");
		KeyCap jump = cap(JUMP, "timeline");
		KeyCap back = cap("back", "step_back");
		KeyCap forward = cap("forward", "step_forward");
		KeyCap reverse = cap("reverse", "reverse");
		KeyCap play = cap("play", "play");
		KeyCap slower = cap("speed_down", "speed_down");
		KeyCap faster = cap("speed_up", "speed_up");
		KeyCap branch = branchCap();
		KeyCap cursor = cap(CURSOR, "cursor");
		KeyCap help = cap("help", "open_help");

		add("resume", set("resume"), List.of(freeze));
		add("settings", set("settings"), List.of(settings));
		add("compact", set("compact"), List.of());
		add(TRACK, set(TRACK), List.of());
		add("first", set("first"), null, List.of(first));
		add("last", set("last"), null, List.of(last));
		add("ends", set("first", "last"), List.of(first, last));
		add(JUMP, set(JUMP), List.of(jump));
		add("reverse", set("reverse"), text("toggle_again"), List.of(reverse));
		add("play", set("play"), text("toggle_again"), List.of(play));
		add("revplay", set("reverse", "play"), text("toggle_again"), List.of(reverse, play));
		add("back", set("back"), text("shift_steps"), List.of(back));
		add("forward", set("forward"), text("shift_steps"), List.of(forward));
		add("step", set("back", "forward"), text("shift_steps"), List.of(back, forward));
		add("pause", set("pause"), List.of());
		Component range = text("speed.range", PlaybackClock.format(0), PlaybackClock.format(PlaybackClock.SPEED_COUNT - 1));
		add("speed_down", set("speed_down"), range, List.of(slower));
		add("speed_up", set("speed_up"), range, List.of(faster));
		add("speed", set("speed_down", "speed_up"), range, List.of(slower, faster));
		add("help", set("help"), List.of(help));
		add("branch", set("branch"), List.of(branch));

		KeyMapping cursorKey = StepKeys.cursorKey();
		boolean toggle = StepConfig.get().cursorMode() == CursorMode.TOGGLE;
		String how = cursorKey.isUnbound() ? "unbound" : toggle ? "toggle" : "hold";
		add(CURSOR, set(CURSOR), text("cursor.text." + how), List.of(cursor));
		add(LOG, set(LOG), List.of());

		// 表示モード。カーソルを出すキーが無いと、バーでは切り替えられない
		Set<String> all = new LinkedHashSet<>();
		List<KeyCap> modeCaps = cursorKey.isUnbound() ? List.of(new KeyCap(null, cursorKey.getTranslatedKeyMessage(), true))
				: List.of(new KeyCap(null, cursorKey.getTranslatedKeyMessage(), false),
						new KeyCap(null, Component.literal("1\u301c" + DisplayMode.values().length), false));
		for (DisplayMode mode : DisplayMode.values()) {
			all.add(mode.id());
			List<KeyCap> caps = cursorKey.isUnbound() ? List.of() : List.of(new KeyCap(null,
					Component.literal(cursorKey.getTranslatedKeyMessage().getString() + "+" + mode.number()), false));
			topics.put(mode.id(), new Topic(mode.id(), set(mode.id()), PlaybackBar.chipLabel(mode), text("mode." + mode.id()),
					caps));
		}
		topics.put(MODES, new Topic(MODES, all, text("modes.title"),
				text(cursorKey.isUnbound() ? "modes.text_unbound" : "modes.text"), modeCaps));

		rows.add(List.of(note("resume", List.of(freeze)), note("settings", List.of(settings)), note("compact", List.of())));
		rows.add(List.of(note(TRACK, List.of()), note("ends", List.of(first, last)), note(JUMP, List.of(jump))));
		rows.add(List.of(note("step", List.of(back, forward)), note("revplay", List.of(reverse, play)),
				note("speed", List.of(slower, faster)), note("branch", List.of(branch))));
		rows.add(List.of(new Note(MODES, text("modes.note"), modeCaps, "+")));
		rows.add(List.of(new Note(CURSOR, text("cursor.note." + how), List.of(cursor), null)));
	}

	private Note note(String topic, List<KeyCap> caps) {
		return new Note(topic, text(topic + ".note"), caps, null);
	}

	private void add(String id, Set<String> elements, List<KeyCap> caps) {
		add(id, elements, text(id + ".text"), caps);
	}

	private void add(String id, Set<String> elements, Component text, List<KeyCap> caps) {
		topics.put(id, new Topic(id, elements, text(id + ".title"), text, caps));
	}

	private static Set<String> set(String... elements) {
		return new LinkedHashSet<>(List.of(elements));
	}

	static Component text(String key, Object... args) {
		return Component.translatable("tickreel.help." + key, args);
	}

	private static KeyMapping mapping(String id) {
		for (KeyMapping mapping : StepKeys.own()) {
			if (mapping.getName().equals("key.tickreel." + id)) {
				return mapping;
			}
		}
		throw new IllegalArgumentException(id);
	}

	/** いまの割り当て。 */
	private static KeyCap cap(String element, String id) {
		KeyMapping mapping = mapping(id);
		return new KeyCap(element, mapping.getTranslatedKeyMessage(), mapping.isUnbound());
	}

	/** やり直すのキーは Shift を押しながら。 */
	private static KeyCap branchCap() {
		return mapping("branch").isUnbound() ? cap("branch", "branch")
				: new KeyCap("branch", StepKeys.branchKeyName(), false);
	}
}
