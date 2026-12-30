package io.github.tep3idev.tickreel.gametest;

import static io.github.tep3idev.tickreel.gametest.GameTestSupport.setGuiScale;
import static io.github.tep3idev.tickreel.gametest.GameTestSupport.setLanguage;
import static io.github.tep3idev.tickreel.gametest.GameTestSupport.shot;
import static io.github.tep3idev.tickreel.gametest.GameTestSupport.stepOne;

import java.util.List;
import java.util.Locale;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

import io.github.tep3idev.tickreel.BarCorner;
import io.github.tep3idev.tickreel.DisplayMode;
import io.github.tep3idev.tickreel.StepConfig;

/**
 * 解説ページ（docs/study/smallest-3x3.md）の画像の撮影（./gradlew runClientGameTest -Pgametest=shots。指定なしでは流れない）。題材は {@link StudyCircuits} の
 * 3x3 ピストンドア。1920x1080・GUI 倍率 2・日本語で、build/run/clientGameTest/screenshots/ の study_*.png に出る。
 * docs/images/study/ へは、先頭の study_ を取った名前で写す。
 * <p>
 * 回路は原点を (0, 0, 0) に建てるので、画面の一覧に出る座標の x・y が解説の（列, 高さ）と同じになる。
 * 撮る tick ごとに、写っているはずのブロックの状態を docs/study/smallest-3x3-ticks.md の表と突き合わせる。
 */
public class TickReelStudyShotTest implements FabricClientGameTest {
	private static final GameTestSupport T = new GameTestSupport("[tickreel-studyshot] ");
	private static final BlockPos ORIGIN = BlockPos.ZERO;

	/** 開くときの tick（レバーを切ってから） */
	private int tick;

	@Override
	public void runTest(ClientGameTestContext context) {
		setLanguage(context, "ja_jp");
		StepConfig config = StepConfig.get();
		config.setCompactBar(false);
		config.setBarCorner(BarCorner.BOTTOM_RIGHT);
		config.setLogFolded(false);
		context.getInput().resizeWindow(1920, 1080);
		setGuiScale(context, 2);

		try (TestSingleplayerContext world = context.worldBuilder().create()) {
			TestServerContext server = world.getServer();
			GameTestSupport.prepareWorld(context, server);
			server.runCommand("gamemode spectator @p");
			server.runCommand("gamerule random_tick_speed 0");
			server.runCommand("treel config radius 4");
			server.runCommand("treel config history 600");
			server.runCommand("treel config memory 256");
			// 南（裏）から見る。画面の左右が、解説の表の列の順と同じになる
			server.runCommand(String.format(Locale.ROOT, "tp @p %.2f %.2f %.2f %.1f %.1f", 3.5, 4.8 - 1.62, 8.5, 180.0, 5.7));
			context.waitTicks(40);
			DemoCircuits.Door door = StudyCircuits.buildSacred3x3(context, server, ORIGIN);
			context.waitTicks(20);

			overviewShots(context, server, door);
			openingShots(context, server, door);
		}

		for (DisplayMode mode : DisplayMode.values()) {
			config.setMode(mode, mode.defaultOn());
		}
		setGuiScale(context, 0);
		context.getInput().resizeWindow(854, 480);
		context.waitTicks(5);
		T.log("ALL CHECKS PASSED");
	}

	/** 閉じた状態と開いた状態の全体。止めていないので、mod の表示は出ない。 */
	private void overviewShots(ClientGameTestContext context, TestServerContext server, DemoCircuits.Door door) {
		only();
		T.check("closed", server.computeOnServer(s -> door.isClosed(s.overworld())));
		shot(context, "study_closed");
		DemoCircuits.pullLever(server, door);
		context.waitTicks(door.openTicks() + 20);
		T.check("open", server.computeOnServer(s -> door.isOpen(s.overworld())));
		shot(context, "study_open");
		DemoCircuits.pullLever(server, door);
		context.waitTicks(door.closeTicks() + 20);
		T.check("closed again", server.computeOnServer(s -> door.isClosed(s.overworld())));
	}

	/** 開くときの見どころ。1 tick ずつ進めながら撮る。 */
	private void openingShots(ClientGameTestContext context, TestServerContext server, DemoCircuits.Door door) {
		server.runCommand("treel freeze");
		context.waitTicks(5);
		stepOne(context, server);
		DemoCircuits.pullLever(server, door);
		context.waitTicks(2);
		tick = 0;

		// 見どころ 1: オブザーバーのパルスの連鎖
		advanceTo(context, server, 2);
		T.check("tick 2: comparator (6,7) is off", !flag(server, 6, 7, BlockStateProperties.POWERED));
		modeShot(context, "study_pulse_1", DisplayMode.ORDER, DisplayMode.SCHEDULE);
		advanceTo(context, server, 4);
		T.check("tick 4: observer (6,6) is on", flag(server, 6, 6, BlockStateProperties.POWERED));
		modeShot(context, "study_pulse_2", DisplayMode.ORDER, DisplayMode.SCHEDULE);
		// この時点で (6,3) は、真上の (6,4) の隣のドロッパー (6,5) が通電していて準接続の受電中。更新が来ていないので動かない
		T.check("tick 4: (6,3) is quasi-powered but still retracted",
				!powered(server, 6, 3) && powered(server, 6, 4) && !flag(server, 6, 3, BlockStateProperties.EXTENDED));
		modeShot(context, "study_qc_1", DisplayMode.POWER, DisplayMode.BUD);
		advanceTo(context, server, 6);
		T.check("tick 6: observer (6,4) is on", flag(server, 6, 4, BlockStateProperties.POWERED));
		modeShot(context, "study_pulse_3", DisplayMode.ORDER, DisplayMode.SCHEDULE);

		// 見どころ 2: QC だけで伸びるピストン
		T.check("tick 6: pistons (6,3) and (6,2) are extending",
				flag(server, 6, 3, BlockStateProperties.EXTENDED) && flag(server, 6, 2, BlockStateProperties.EXTENDED));
		T.check("tick 6: (6,3) is powered directly, (6,2) is not", powered(server, 6, 3) && !powered(server, 6, 2));
		modeShot(context, "study_qc_2", DisplayMode.POWER, DisplayMode.DIRECTION);

		// 見どころ 3 と 4: 途中で縮んでブロックを置いてくる動きと、上の 2 段ピストン
		advanceTo(context, server, 14);
		T.check("tick 14: piston (3,7) is extending", flag(server, 3, 7, BlockStateProperties.EXTENDED));
		modeShot(context, "study_double_1");
		advanceTo(context, server, 16);
		T.check("tick 16: (3,7) has retracted", !flag(server, 3, 7, BlockStateProperties.EXTENDED));
		T.check("tick 16: the orange block is left at (4,4)", state(server, 4, 4).is(Blocks.CONCRETE.orange()));
		modeShot(context, "study_drop");
		advanceTo(context, server, 17);
		T.check("tick 17: piston (3,5) is extending without direct power",
				flag(server, 3, 5, BlockStateProperties.EXTENDED) && !powered(server, 3, 5));
		modeShot(context, "study_double_2", DisplayMode.ORDER);
		advanceTo(context, server, 21);
		T.check("tick 21: piston (3,5) has retracted", !flag(server, 3, 5, BlockStateProperties.EXTENDED));
		modeShot(context, "study_double_3", DisplayMode.ORDER);
	}

	private void advanceTo(ClientGameTestContext context, TestServerContext server, int target) {
		while (tick < target) {
			stepOne(context, server);
			tick++;
		}
	}

	private static void modeShot(ClientGameTestContext context, String name, DisplayMode... modes) {
		only(modes);
		context.waitTicks(8);
		shot(context, name);
	}

	private static BlockState state(TestServerContext server, int x, int y) {
		return server.computeOnServer(s -> s.overworld().getBlockState(ORIGIN.offset(x, y, 0)));
	}

	private static boolean flag(TestServerContext server, int x, int y,
			net.minecraft.world.level.block.state.properties.BooleanProperty property) {
		BlockState state = state(server, x, y);
		return state.hasProperty(property) && state.getValue(property);
	}

	/** そのマス自身が通電を受けているか（真上のマス経由の準接続は含まない）。 */
	private static boolean powered(TestServerContext server, int x, int y) {
		return server.computeOnServer(s -> s.overworld().hasNeighborSignal(ORIGIN.offset(x, y, 0)));
	}

	private static void only(DisplayMode... modes) {
		List<DisplayMode> on = List.of(modes);
		for (DisplayMode mode : DisplayMode.values()) {
			StepConfig.get().setMode(mode, on.contains(mode));
		}
	}
}
