package io.github.tep3idev.tickreel.gametest;

import static io.github.tep3idev.tickreel.gametest.GameTestSupport.defaultModes;
import static io.github.tep3idev.tickreel.gametest.GameTestSupport.drawn;
import static io.github.tep3idev.tickreel.gametest.GameTestSupport.freeze;
import static io.github.tep3idev.tickreel.gametest.GameTestSupport.look;
import static io.github.tep3idev.tickreel.gametest.GameTestSupport.only;
import static io.github.tep3idev.tickreel.gametest.GameTestSupport.prepareShotWorld;
import static io.github.tep3idev.tickreel.gametest.GameTestSupport.setGuiScale;
import static io.github.tep3idev.tickreel.gametest.GameTestSupport.setLanguage;
import static io.github.tep3idev.tickreel.gametest.GameTestSupport.shot;
import static io.github.tep3idev.tickreel.gametest.GameTestSupport.stepOne;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.BlockPos;

import io.github.tep3idev.tickreel.BarCorner;
import io.github.tep3idev.tickreel.DisplayMode;
import io.github.tep3idev.tickreel.StepConfig;

/**
 * README の GIF の撮影（./gradlew runClientGameTest -Pgametest=ReadmeClipShot。指定なしでは流れない）。
 * README の画像と同じ 1920x1080・GUI 倍率 2 で、日本語と英語の連番の PNG と、
 * コマの並びと秒数の一覧（clip_*.txt。ffmpeg の concat 形式）を build/run/clientGameTest/screenshots/ に出す。
 * GIF には続けて {@code bash docs/make-gifs.sh} で変換する（build や別の撮影を流すと PNG は消えるので、その前に）。
 * <ul>
 * <li>arrows: 2x2 ドアのレバーを入れた tick から、方向 → 更新 → 向き と表示を切り替えながら進める</li>
 * </ul>
 * どのコマも実際の画面。実際に 1 tick 進めた後に撮る。
 * GUI 倍率 1（960x540 で撮る）は、日本語の文字が半分の大きさに間引かれて読めないので使わない。
 */
public class TickReelReadmeClipShotTest implements FabricClientGameTest {
	private static final GameTestSupport T = new GameTestSupport("[tickreel-clip] ");
	/** 撮り始める前に進めておく tick。止めた直後の数十 tick は、進めるたびに空の明るさが少しずつ変わる（ループの継ぎ目で色が跳ぶ） */
	private static final int SETTLE_TICKS = 30;

	@Override
	public void runTest(ClientGameTestContext context) {
		StepConfig config = StepConfig.get();
		config.setCompactBar(false);
		config.setBarCorner(BarCorner.BOTTOM_RIGHT);
		context.getInput().resizeWindow(1920, 1080);
		setGuiScale(context, 2);

		for (String code : new String[] {"ja_jp", "en_us"}) {
			setLanguage(context, code);
			arrowsClip(context, code.substring(0, 2));
		}

		config.setLogFolded(false);
		defaultModes();
		setLanguage(context, "ja_jp");
		setGuiScale(context, 0);
		context.getInput().resizeWindow(854, 480);
		context.waitTicks(5);
		T.log("ALL CHECKS PASSED");
	}

	/** 2x2 ドアのレバーを入れてから、表示を切り替えながら進める。 */
	private void arrowsClip(ClientGameTestContext context, String lang) {
		// ログは見出しだけにする。開いていると、近くから写した回路の左側を隠す
		StepConfig.get().setLogFolded(true);
		try (TestSingleplayerContext world = context.worldBuilder().create()) {
			TestServerContext server = world.getServer();
			BlockPos origin = prepareShotWorld(context, server);
			look(server, origin, TickReelReadmeShotTest.DOOR_2X2_CAMERA);
			DemoCircuits.Door door = DemoCircuits.buildDoor2x2(context, server, origin);
			DemoCircuits.pullLever(server, door);
			context.waitTicks(door.openTicks() + 20);
			T.check("arrows: the door is open before the lever is switched on", server.computeOnServer(s -> door.isOpen(s.overworld())));
			freeze(context, server);
			settle(context, server);
			DemoCircuits.pullLever(server, door);
			context.waitTicks(2);

			for (int t = 0; t <= ARROW_TICKS; t++) {
				if (t > 0) {
					stepOne(context, server);
				}
				for (DisplayMode mode : ARROW_MODES) {
					only(mode);
					context.waitTicks(8);
					frame(context, arrowFrame(lang, mode, t));
					T.log("arrows (" + lang + ") t" + t + " " + mode + ": drawn " + drawn(context, mode.name()));
				}
			}
			T.check("arrows: the door is closed again", server.computeOnServer(s -> door.isClosed(s.overworld())));

			List<String> list = new ArrayList<>();
			for (int[] cut : ARROW_CUTS) {
				DisplayMode mode = ARROW_MODES[cut[0]];
				entry(list, arrowFrame(lang, mode, cut[1]), cut[2] * 0.01);
			}
			write("clip_arrows_" + lang, list);
		}
	}

	private static String arrowFrame(String lang, DisplayMode mode, int t) {
		return "clip_arrows_" + lang + "_" + mode.name().toLowerCase(Locale.ROOT) + "_t" + t;
	}

	private static final DisplayMode[] ARROW_MODES = {DisplayMode.DIRECTION, DisplayMode.FLOW, DisplayMode.FACING};
	/** 撮る tick（レバーを入れた tick を 0 として）。 */
	private static final int ARROW_TICKS = 6;
	/**
	 * GIF に使うコマの順。{ARROW_MODES の番号, tick, 1/100 秒}。戸は tick 2 で閉じ切る。
	 * 更新が出るのは tick 1 と 3 だけなので、tick 2 の更新は使わない。
	 */
	private static final int[][] ARROW_CUTS = {
			{0, 0, 80}, {0, 1, 120},
			{1, 1, 180}, {1, 3, 140},
			{2, 3, 180},
	};

	/** 空の色が落ち着くまで、何も起きない tick を進める。 */
	private static void settle(ClientGameTestContext context, TestServerContext server) {
		for (int i = 0; i < SETTLE_TICKS; i++) {
			stepOne(context, server);
		}
	}

	private static String frame(ClientGameTestContext context, String name) {
		shot(context, name);
		return name;
	}

	private static void entry(List<String> list, String frame, double seconds) {
		list.add("file '" + frame + ".png'");
		list.add(String.format(Locale.ROOT, "duration %.2f", seconds));
	}

	private static void write(String name, List<String> list) {
		try {
			Path dir = FabricLoader.getInstance().getGameDir().resolve("screenshots");
			Files.write(dir.resolve(name + ".txt"), list);
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}
}
