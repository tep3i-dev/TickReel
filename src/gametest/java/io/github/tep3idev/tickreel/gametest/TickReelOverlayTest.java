package io.github.tep3idev.tickreel.gametest;

import static io.github.tep3idev.tickreel.gametest.GameTestSupport.setGuiScale;
import static io.github.tep3idev.tickreel.gametest.GameTestSupport.shot;
import static io.github.tep3idev.tickreel.gametest.GameTestSupport.tick;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import io.github.tep3idev.tickreel.BarCorner;
import io.github.tep3idev.tickreel.CursorMode;
import io.github.tep3idev.tickreel.DisplayMode;
import io.github.tep3idev.tickreel.PowerLines;
import io.github.tep3idev.tickreel.PowerPayload;
import io.github.tep3idev.tickreel.StepConfig;
import io.github.tep3idev.tickreel.StepMath;
import io.github.tep3idev.tickreel.TickEventsPayload;
import io.github.tep3idev.tickreel.TrackPayload;
import io.github.tep3idev.tickreel.UpdateMarks;
import io.github.tep3idev.tickreel.history.PowerEntry;
import io.github.tep3idev.tickreel.history.PowerMath;
import io.github.tep3idev.tickreel.client.OverlayProbe;
import io.github.tep3idev.tickreel.client.PlaybackBarProbe;
import io.github.tep3idev.tickreel.client.SettingsProbe;
import io.github.tep3idev.tickreel.client.StepClientState;
import io.github.tep3idev.tickreel.history.TickEvent;
import io.github.tep3idev.tickreel.history.TrackMarks;

/**
 * 段 6 コミット 2: 1 tick の中の出来事の表示（クライアント側）の確認と撮影（./gradlew runClientGameTest）。
 * 停止中にリピーター + ピストンの回路・準接続（QC）の BUD・小麦（ランダムティック）を動かし、次を確かめて撮る。
 * <ul>
 * <li>1 tick 内ログのパネル: 予約 tick → ブロックイベント → プレイヤー操作の順・①②③・予約中・BUD の行、バーと反対側の下に出る（四隅）</li>
 * <li>世界に重ねる表示: 変化順（枠 + 番号）・予約（あと n）・RT（緑）・BUD（橙）。表示モードごとの on / off（Alt+3・5・6・7）</li>
 * <li>表示モードのボタン（Alt+数字・クリック）・設定に残る</li>
 * <li>段 7: 通電（ワイヤーの強さ・信号源・動力を受けたブロック）・方向（矢印・輪）・更新（NC・PP の矢印・ブロックイベントの輪）の描画が、
 * payload から作った印と一致する。ログの「近隣更新・形の更新」の節。各モードの on / off（Alt+1・2・4）</li>
 * <li>ログをたたむ（見出しのクリック）・状態が設定に残る・長いときの「ほか n 件」とホイール</li>
 * <li>トラックの点（白 = 変化・緑 = RT・橙 = BUD の始まり）</li>
 * <li>向き（Alt+8・ボタン）: off では何も出ない・装置の向きの矢印（通電していなくても）・向きの変化と tick の移動への追従</li>
 * <li>古い payload（いまの tick と合わないもの）・進行中は描かない</li>
 * </ul>
 * 結果は "[tickreel-overlay]" で始まる行。PNG は build/run/clientGameTest/screenshots/（README の画像は {@link TickReelReadmeShotTest}）。
 */
public class TickReelOverlayTest implements FabricClientGameTest {
	private static final GameTestSupport T = new GameTestSupport("[tickreel-overlay] ");
	/** 26.x のマウスの左ボタン（SDL の番号） */
	private static final int LEFT = 1;
	private static final int RIGHT = 3;

	private BlockPos origin;
	private BlockPos lever;
	private BlockPos budPiston;
	private BlockPos budSource;
	private BlockPos dropper;
	private BlockPos dropperSource;
	/** 回路のピストンが伸びる tick（レバーを使ってから 4 tick 目） */
	private long circuitTick;

	@Override
	public void runTest(ClientGameTestContext context) {
		if (!"ja_jp".equals(context.computeOnClient(mc -> mc.options.languageCode))) {
			context.runOnClient(mc -> {
				mc.options.languageCode = "ja_jp";
				mc.getLanguageManager().setSelected("ja_jp");
			});
			context.runOnClient(net.minecraft.client.Minecraft::reloadResourcePacks);
			context.waitTicks(40);
		}
		StepConfig config = StepConfig.get();
		config.setCompactBar(false);
		config.setBarCorner(BarCorner.BOTTOM_RIGHT);
		config.setLogFolded(false);
		for (DisplayMode mode : DisplayMode.values()) {
			config.setMode(mode, mode.defaultOn());
		}

		try (TestSingleplayerContext world = context.worldBuilder().create()) {
			TestServerContext server = world.getServer();
			server.runCommand("difficulty peaceful");
			server.runCommand("gamerule advance_time false");
			server.runCommand("gamerule advance_weather false");
			context.waitTicks(20);
			server.runOnServer(s -> s.getPlayerList()
					.op(new net.minecraft.server.players.NameAndId(s.getPlayerList().getPlayers().get(0).getGameProfile())));
			context.waitTicks(5);

			build(server);
			context.waitTicks(30);
			server.runCommand("treel config radius 4");
			server.runCommand("treel config history 600");
			server.runCommand("gamerule random_tick_speed 0");
			context.waitTicks(3);

			server.runCommand("treel freeze");
			context.waitTicks(5);
			T.check("frozen", server.computeOnServer(s -> s.tickRateManager().isFrozen()));
			GameTestSupport.stepOne(context, server);
			context.waitTicks(3);

			// BUD を先に始めておく（以降の tick の表示すべてに BUD の印が出る。実際に遊ぶときの画面に近い）
			budStage(context, server);
			logAndOrder(context, server);
			schedule(context, server);
			randomStage(context, server);
			worldFollowsTick(context, server);
			powerStage(context, server);
			combinedScene(context, server);
			modes(context, server);
			logFold(context, server);
			logOverflow(context, server);
			corners(context, server);
			narrow(context);
			settingsScreen(context, server);
			stale(context, server);
			facingStage(context, server);

			server.runCommand("gamerule random_tick_speed 3");
		}
		// 世界を閉じたあと（タイトル画面）: Mod Menu から開いたときと同じ、設定ファイルへ直接書く経路
		settingsOutsideWorld(context);
		T.log("ALL CHECKS PASSED");
		for (DisplayMode mode : DisplayMode.values()) {
			config.setMode(mode, mode.defaultOn());
		}
		config.setLogFolded(false);
		config.setBarCorner(BarCorner.BOTTOM_RIGHT);
	}

	// ---- 世界 ----

	private void build(TestServerContext server) {
		BlockPos base = server.computeOnServer(s -> s.getPlayerList().getPlayers().get(0).blockPosition());
		origin = new BlockPos(base.getX(), base.getY(), base.getZ() + 6);
		int x = origin.getX();
		int y = origin.getY();
		int z = origin.getZ();
		lever = origin.above();
		budPiston = origin.offset(5, 0, 5);
		budSource = budPiston.above().north();
		dropper = origin.offset(8, 0, 5);
		dropperSource = dropper.above().north();
		server.runCommand(String.format("fill %d %d %d %d %d %d light_gray_concrete", x - 6, y - 1, z - 10, x + 12, y - 1, z + 8));
		server.runCommand(String.format("fill %d %d %d %d %d %d air", x - 6, y, z - 10, x + 12, y + 6, z + 8));
		server.runCommand(String.format("setblock %d %d %d stone", x, y, z));
		server.runCommand(String.format("setblock %d %d %d lever[face=floor,facing=east,powered=false]", x, y + 1, z));
		server.runCommand(String.format("setblock %d %d %d repeater[facing=west,delay=1]", x + 1, y, z));
		server.runCommand(String.format("setblock %d %d %d repeater[facing=west,delay=2]", x + 2, y, z));
		server.runCommand(String.format("setblock %d %d %d repeater[facing=west,delay=1]", x + 3, y, z));
		server.runCommand(String.format("setblock %d %d %d redstone_lamp", x + 4, y, z));
		server.runCommand(String.format("setblock %d %d %d repeater[facing=north,delay=1]", x, y, z + 1));
		server.runCommand(String.format("setblock %d %d %d repeater[facing=north,delay=1]", x, y, z + 2));
		server.runCommand(String.format("setblock %d %d %d sticky_piston[facing=up]", x, y, z + 3));
		server.runCommand(String.format("setblock %d %d %d stone", x, y + 1, z + 3));
		server.runCommand(String.format("fill %d %d %d %d %d %d farmland", x + 7, y - 1, z + 2, x + 9, y - 1, z + 4));
		server.runCommand(String.format("fill %d %d %d %d %d %d wheat[age=0]", x + 7, y, z + 2, x + 9, y, z + 4));
		server.runCommand(String.format("setblock %d %d %d water", x + 8, y - 1, z + 3));
		server.runCommand(String.format("setblock %d %d %d air", x + 8, y, z + 3));
		server.runCommand(String.format("setblock %d %d %d sticky_piston[facing=east]", budPiston.getX(), budPiston.getY(), budPiston.getZ()));
		server.runCommand(String.format("setblock %d %d %d dropper[facing=up]", dropper.getX(), dropper.getY(), dropper.getZ()));
		// 通電・方向・更新の表示用（回路の手前の列。入れたレバー → ワイヤー 5 本 → リピーター → ランプ。離れてトーチ・その上の石・横の石）
		server.runCommand(String.format("setblock %d %d %d lever[face=floor,facing=east,powered=true]", x, y, z - 6));
		server.runCommand(String.format("fill %d %d %d %d %d %d redstone_wire", x + 1, y, z - 6, x + 5, y, z - 6));
		server.runCommand(String.format("setblock %d %d %d repeater[facing=west,delay=1]", x + 6, y, z - 6));
		server.runCommand(String.format("setblock %d %d %d redstone_lamp", x + 7, y, z - 6));
		server.runCommand(String.format("setblock %d %d %d stone", x + 10, y + 1, z - 6));
		server.runCommand(String.format("setblock %d %d %d stone", x + 11, y, z - 6));
		server.runCommand(String.format("setblock %d %d %d redstone_torch", x + 10, y, z - 6));
		// 見る位置: 回路の手前（北）の高い足場から南向きに見下ろす。回路全体が画面の上の帯（バーとログの上）に収まるよう、
		// 少し遠く・高くして浅めに見る（近すぎると、回路がバーとログの下に隠れる）
		server.runCommand(String.format("fill %d %d %d %d %d %d light_gray_concrete", x + 2, y + 7, z - 11, x + 7, y + 7, z - 8));
		// 通電・方向・更新を見下ろす位置の足場（見えない）。powerStage で立つ
		server.runCommand(String.format("fill %d %d %d %d %d %d barrier", x + 3, y + 5, z - 3, x + 5, y + 5, z - 1));
		// 段 7 の近接撮影用の足場（見えない）。回路の少し手前・低い位置から見る（x-1..x+6, y+3, z-2..z-1）
		server.runCommand(String.format("fill %d %d %d %d %d %d barrier", x - 1, y + 3, z - 2, x + 6, y + 3, z - 1));
		// 3 種類の矢印を 12 ブロックほど離れて撮る足場（見えない）。powerStage の最後に立つ
		server.runCommand(String.format("setblock %d %d %d barrier", x + 3, y + 11, z));
		server.runCommand(String.format(Locale.ROOT, "tp @a %.1f %d %.1f -22 62", x + 4.5, y + 8, z - 8.5));
		T.log("built the circuit at " + origin);
	}

	private static void cmd(TestServerContext server, String format, BlockPos pos) {
		server.runCommand(String.format(format, pos.getX() + " " + pos.getY() + " " + pos.getZ()));
	}

	private static TickEventsPayload events(ClientGameTestContext context) {
		return context.computeOnClient(mc -> StepClientState.events());
	}

	private static List<String> logRows(ClientGameTestContext context) {
		return context.computeOnClient(OverlayProbe::logRows);
	}

	private static int drawn(ClientGameTestContext context, String mode) {
		return context.computeOnClient(mc -> OverlayProbe.drawn(mode));
	}

	/** トラックの点（{変化, RT, BUD}）の index の色が 1 つ以上打たれるまで最大 40 tick 待つ。 */
	private static int[] awaitDots(ClientGameTestContext context, int index) {
		int[] dots = context.computeOnClient(OverlayProbe::trackDots);
		for (int i = 0; i < 40 && dots[index] < 1; i++) {
			context.waitTick();
			dots = context.computeOnClient(OverlayProbe::trackDots);
		}
		return dots;
	}

	private static int indexOfContaining(List<String> rows, String text) {
		for (int i = 0; i < rows.size(); i++) {
			if (rows.get(i).contains(text)) {
				return i;
			}
		}
		return -1;
	}

	// ---- ログと変化順 ----

	private void logAndOrder(ClientGameTestContext context, TestServerContext server) {
		// プレイヤーがレバーを使う（停止中の編集）。積んだ編集がログに出る
		server.computeOnServer(s -> {
			ServerPlayer player = s.getPlayerList().getPlayers().get(0);
			ServerLevel level = s.overworld();
			BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(lever), Direction.UP, lever, false);
			player.gameMode.useItemOn(player, level, ItemStack.EMPTY, InteractionHand.MAIN_HAND, hit);
			return null;
		});
		context.waitTicks(5);
		List<String> pending = logRows(context);
		T.log("pending rows: " + pending);
		T.check("the log is shown while frozen", context.computeOnClient(OverlayProbe::logShown));
		T.check("the log shows the pending edit with the player's action",
				indexOfContaining(pending, "未反映の編集") >= 0 && indexOfContaining(pending, "操作") >= 0);
		shot(context, "40_log_pending");

		for (int i = 1; i <= 4; i++) {
			GameTestSupport.stepOne(context, server);
			context.waitTicks(2);
			if (i == 1) {
				shot(context, "41_tick1_player_and_lever");
			}
		}
		context.waitTicks(3);
		circuitTick = tick(server);
		List<String> rows = logRows(context);
		T.log("tick " + tick(server) + " rows: " + rows);
		int sched = indexOfContaining(rows, "予約 tick の実行");
		int blockEvent = indexOfContaining(rows, "ブロックイベント");
		T.check("tick 4: the scheduled tick phase comes before the block event phase", sched >= 0 && blockEvent > sched);
		T.check("tick 4: the block changes are numbered with circled digits", indexOfContaining(rows, "\u2460") > sched
				&& indexOfContaining(rows, "\u2461") > 0);
		T.check("the block changes are nested under their cause (indented)", rows.stream().anyMatch(r -> r.startsWith("  ")));
		int blocksDrawn = drawn(context, "ORDER");
		T.check("the world shows a numbered box for every changed block (" + blocksDrawn + ")", blocksDrawn >= 3);
		shot(context, "42_tick4_order");
		// 表示の元になった payload とログの番号が同じ数
		TickEventsPayload p = events(context);
		long blockEvents = p.events().stream().filter(e -> e.kind() == TickEvent.Kind.BLOCK).count();
		long logged = rows.stream().filter(r -> r.matches("^\\s*[\u2460-\u2473(].*")).count();
		T.log("block events in payload " + blockEvents + ", numbered log rows " + logged);
		T.check("every block change has a numbered row in the log", logged == blockEvents);
		T.check("the track has change dots", awaitDots(context, 0)[0] > 0);
	}

	// ---- 予約 ----

	private void schedule(ClientGameTestContext context, TestServerContext server) {
		// tick 2 へ戻す: リピーターの予約 tick が残っている
		server.runCommand("treel seek " + (tick(server) - 2));
		context.waitTicks(6);
		int scheduled = drawn(context, "SCHEDULE");
		T.log("scheduled countdowns drawn: " + scheduled);
		T.check("a countdown is drawn above blocks with a scheduled tick", scheduled >= 1);
		T.check("the log lists the scheduled ticks with the remaining time", indexOfContaining(logRows(context), "予約中") >= 0);
		shot(context, "43_schedule_countdown");
		server.runCommand("treel seek " + GameTestSupport.tip(server));
		context.waitTicks(6);
	}

	// ---- BUD ----

	private void budStage(ClientGameTestContext context, TestServerContext server) {
		cmd(server, "setblock %s redstone_block", budSource);
		cmd(server, "setblock %s redstone_block", dropperSource);
		GameTestSupport.stepOne(context, server);
		context.waitTicks(4);
		int bud = drawn(context, "BUD");
		T.log("BUD marks drawn: " + bud);
		T.check("two BUD devices (piston and dropper) are marked", bud == 2);
		T.check("the log has the BUD warning rows", logRows(context).stream().filter(r -> r.contains("動力ありで未動作")).count() == 2);
		// トラックの点は間引いて届く（10 サーバー tick に 1 回まで）ので、少し待つ
		int[] dots = awaitDots(context, 2);
		T.check("the track has an orange dot at the BUD start", dots[2] >= 1);
		shot(context, "44_bud");
	}

	// ---- RT ----

	private void randomStage(ClientGameTestContext context, TestServerContext server) {
		server.runCommand("gamerule random_tick_speed 3000");
		context.waitTicks(2);
		boolean found = false;
		for (int i = 0; i < 20 && !found; i++) {
			GameTestSupport.stepOne(context, server);
			context.waitTicks(3);
			found = drawn(context, "RANDOM") > 0;
		}
		server.runCommand("gamerule random_tick_speed 0");
		T.check("a random-tick change is outlined in green", found);
		T.check("the log has the random tick phase", indexOfContaining(logRows(context), "ランダムティック") >= 0);
		int[] dots = awaitDots(context, 1);
		T.check("the track has green dots for random ticks", dots[1] >= 1);
		shot(context, "45_random_tick");
	}

	/** 世界の枠の位置が、見ている tick の出来事（payload）と一致し、tick を動かすと変わる。 */
	private void worldFollowsTick(ClientGameTestContext context, TestServerContext server) {
		long tip = GameTestSupport.tip(server);
		T.log("world follows the tick: now at tick " + tick(server) + ", circuit tick " + circuitTick);
		Set<Long> rtOrder = expectedPositions(context, TickEvent.Kind.BLOCK);
		Set<Long> rtDrawn = context.computeOnClient(mc -> OverlayProbe.drawnPositions("ORDER"));
		T.check("the boxes are on the blocks that changed in this tick (" + rtDrawn.size() + ")", !rtOrder.isEmpty() && rtDrawn.equals(rtOrder));
		Set<Long> rtMarks = context.computeOnClient(mc -> OverlayProbe.drawnPositions("RANDOM"));
		T.check("the green boxes are on the random-tick changes", !rtMarks.isEmpty()
				&& rtMarks.equals(expectedPositions(context, TickEvent.Kind.RANDOM_TICK)));

		server.runCommand("treel seek " + circuitTick);
		context.waitTicks(6);
		Set<Long> circuitOrder = expectedPositions(context, TickEvent.Kind.BLOCK);
		Set<Long> circuitDrawn = context.computeOnClient(mc -> OverlayProbe.drawnPositions("ORDER"));
		T.check("after seeking, the boxes follow the new tick (" + circuitDrawn.size() + ")", !circuitOrder.isEmpty()
				&& circuitDrawn.equals(circuitOrder));
		T.check("the boxes differ between the two ticks", !circuitDrawn.equals(rtDrawn));
		T.check("the random-tick boxes are gone at the circuit tick", drawn(context, "RANDOM") == 0);

		server.runCommand("treel seek " + tip);
		context.waitTicks(6);
		T.check("back at the tip, the boxes are the first tick's again",
				context.computeOnClient(mc -> OverlayProbe.drawnPositions("ORDER")).equals(rtOrder));
	}

	// ---- 通電・方向・更新（段 7） ----

	private void powerStage(ClientGameTestContext context, TestServerContext server) {
		StepConfig config = StepConfig.get();
		T.check("power and direction are on by default, updates are off", config.modeOn(DisplayMode.POWER)
				&& config.modeOn(DisplayMode.DIRECTION) && !config.modeOn(DisplayMode.FLOW));
		// 回路が動いている tick（予約 tick・ブロックイベント・近隣更新がある）を見る
		server.runCommand("treel seek " + circuitTick);
		context.waitTicks(6);
		// 撮影は 1280x720（GUI 倍率 2）で、回路の手前の列（レバー → ワイヤー → リピーター → ランプ、トーチ）が画面の上半分に来るように見る。
		// 854x480 では、バーとログが画面の下半分以上を覆って、世界の印がほとんど見えない
		context.getInput().resizeWindow(1280, 720);
		setGuiScale(context, 2);
		// 立つ場所は build() の見えない足場（x+3..5, y+5, z-3..-1）。北向き（x が右へ増える）で、ほぼ真下を見る
		server.runCommand(String.format(Locale.ROOT, "tp @a %.1f %d %.1f 180 74", origin.getX() + 3.4, origin.getY() + 6, origin.getZ() - 0.6));
		context.waitTicks(6);
		PowerPayload power = context.computeOnClient(mc -> StepClientState.power());
		T.check("the power data is for the tick being shown", power != null && power.tick() == tick(server));
		T.log("power entries: " + power.entries().size() + " (total " + power.total() + ")");
		int[] kinds = new int[5];
		for (PowerEntry e : power.entries()) {
			kinds[e.kind()]++;
		}
		T.log("power kinds: wire " + kinds[PowerMath.WIRE] + ", source " + kinds[PowerMath.SOURCE] + ", strong " + kinds[PowerMath.STRONG]
				+ ", weak " + kinds[PowerMath.WEAK] + ", receiver " + kinds[PowerMath.RECEIVER]);
		T.check("the scene has wires, sources, strongly and weakly powered blocks and a receiver", kinds[PowerMath.WIRE] >= 5
				&& kinds[PowerMath.SOURCE] >= 3 && kinds[PowerMath.STRONG] >= 1 && kinds[PowerMath.WEAK] >= 1
				&& kinds[PowerMath.RECEIVER] >= 1);

		// 通電: 切れているレバー・リピーター（強さ 0 の信号源）以外の全エントリに印が付く
		Set<Long> expectedPower = new HashSet<>();
		for (PowerEntry e : PowerLines.markable(power.entries())) {
			expectedPower.add(e.pos());
		}
		Set<Long> drawnPower = context.computeOnClient(mc -> OverlayProbe.drawnPositions("POWER"));
		T.check("a power mark is drawn on every wire, active source and powered block (" + drawnPower.size() + ")",
				!expectedPower.isEmpty() && drawnPower.equals(expectedPower));

		// 方向: 矢印と輪が、データから作った矢印の出所と一致する
		PowerLines.Result lines = PowerLines.build(power.entries());
		Set<Long> expectedDirection = new HashSet<>(lines.radiating());
		lines.outputs().forEach(a -> expectedDirection.add(a.from()));
		lines.wireFlows().forEach(a -> expectedDirection.add(a.from()));
		Set<Long> drawnDirection = context.computeOnClient(mc -> OverlayProbe.drawnPositions("DIRECTION"));
		int directionCount = drawn(context, "DIRECTION");
		T.log("direction: " + lines.wireFlows().size() + " wire arrows, " + lines.outputs().size() + " output arrows, "
				+ lines.radiating().size() + " rings; drawn " + directionCount);
		T.check("wire flow arrows exist (strong to weak)", lines.wireFlows().size() >= 4);
		T.check("output arrows exist (repeaters)", lines.outputs().size() >= 1);
		T.check("rings exist for sources that radiate (lever, torch)", lines.radiating().size() >= 1);
		T.check("every arrow and ring is drawn", directionCount == lines.wireFlows().size() + lines.outputs().size() + lines.radiating().size()
				&& drawnDirection.equals(expectedDirection));
		shot(context, "70_power_direction");

		// 通電だけ / 方向だけ
		config.setMode(DisplayMode.DIRECTION, false);
		context.waitTicks(3);
		T.check("with direction off no arrows are drawn", drawn(context, "DIRECTION") == 0 && drawn(context, "POWER") > 0);
		shot(context, "71_power_only");
		config.setMode(DisplayMode.DIRECTION, true);
		config.setMode(DisplayMode.POWER, false);
		context.waitTicks(3);
		T.check("with power off no power marks are drawn", drawn(context, "POWER") == 0 && drawn(context, "DIRECTION") > 0);
		shot(context, "72_direction_only");
		config.setMode(DisplayMode.POWER, true);

		// 更新: NC・PP の矢印とブロックイベントの輪。既定は off。メインの回路（リピーター・ピストン）を見る位置へ
		T.check("updates are not drawn while the mode is off", drawn(context, "FLOW") == 0);
		// GUI 倍率 1（バーとログが小さくなり、世界が見える）
		setGuiScale(context, 1);
		server.runCommand(String.format(Locale.ROOT, "tp @a %.1f %d %.1f 0 52", origin.getX() + 2.5, origin.getY() + 4, origin.getZ() - 1.5));
		context.waitTicks(6);
		config.setMode(DisplayMode.FLOW, true);
		context.waitTicks(3);
		TickEventsPayload events = events(context);
		UpdateMarks.Result updates = UpdateMarks.build(events.events());
		Set<Long> expectedFlow = new HashSet<>();
		updates.flows().forEach(f -> expectedFlow.add(f.to()));
		updates.rings().forEach(r -> expectedFlow.add(r.pos()));
		Set<Long> drawnFlow = context.computeOnClient(mc -> OverlayProbe.drawnPositions("FLOW"));
		T.log("flow: " + updates.flows().size() + " arrows (" + updates.flows().stream().filter(UpdateMarks.Flow::pp).count() + " PP, "
				+ updates.flows().stream().filter(UpdateMarks.Flow::changed).count() + " changed), " + updates.rings().size() + " rings");
		T.check("update arrows exist at this tick", updates.flows().size() >= 1);
		T.check("every update arrow and block event ring is drawn", drawn(context, "FLOW") == updates.flows().size() + updates.rings().size()
				&& drawnFlow.equals(expectedFlow));
		List<String> rows = logRows(context);
		T.log("rows with updates: " + rows);
		int section = indexOfContaining(rows, "近隣更新・形の更新");
		T.check("the log has a section for neighbor / shape updates", section >= 0);
		T.check("the section lists NC rows with where they came from", rows.stream().anyMatch(r -> r.startsWith("NC ") && r.contains("から")));
		T.check("the section comes after the block event phase", section > indexOfContaining(rows, "ブロックイベント"));
		shot(context, "76_flow_circuit_block_events");

		// 手前の列のレバーを切って 1 tick 進める: レバー → ワイヤー → … の近隣更新の連鎖（何かが変わった = 太い矢印）が出る
		config.setMode(DisplayMode.FLOW, false);
		server.runCommand("treel seek " + GameTestSupport.tip(server));
		context.waitTicks(6);
		BlockPos rowLever = origin.north(6);
		cmd(server, "setblock %s lever[face=floor,facing=east,powered=false]", rowLever);
		GameTestSupport.stepOne(context, server);
		context.waitTicks(4);
		setGuiScale(context, 2);
		server.runCommand(String.format(Locale.ROOT, "tp @a %.1f %d %.1f 180 74", origin.getX() + 3.4, origin.getY() + 6, origin.getZ() - 0.6));
		context.waitTicks(6);
		T.check("updates stay hidden while the mode is off", drawn(context, "FLOW") == 0);
		config.setMode(DisplayMode.FLOW, true);
		context.waitTicks(3);
		UpdateMarks.Result chain = UpdateMarks.build(events(context).events());
		long changedArrows = chain.flows().stream().filter(UpdateMarks.Flow::changed).count();
		T.log("lever chain: " + chain.flows().size() + " arrows, " + changedArrows + " changed, " + chain.rings().size() + " rings");
		T.check("the lever's update chain along the wires is drawn as strong arrows (" + changedArrows + ")", changedArrows >= 5);
		T.check("every arrow of the chain is drawn", drawn(context, "FLOW") == chain.flows().size() + chain.rings().size());
		shot(context, "73_flow_all");
		// 変化順の枠・文字と一緒でも読めるか（段 6 の表示との同時表示）
		config.setMode(DisplayMode.POWER, false);
		config.setMode(DisplayMode.DIRECTION, false);
		context.waitTicks(3);
		shot(context, "75_flow_with_order");
		config.setMode(DisplayMode.ORDER, false);
		config.setMode(DisplayMode.SCHEDULE, false);
		config.setMode(DisplayMode.RANDOM, false);
		config.setMode(DisplayMode.BUD, false);
		context.waitTicks(3);
		shot(context, "74_flow_only");
		// 方向・更新・向きの矢印を同時に出して、形で見分けられるかを近くと 12 ブロックほど離れた所で撮る
		config.setMode(DisplayMode.DIRECTION, true);
		config.setMode(DisplayMode.FACING, true);
		setGuiScale(context, 1);
		context.waitTicks(3);
		T.check("direction, updates and facing arrows are drawn together",
				drawn(context, "DIRECTION") > 0 && drawn(context, "FLOW") > 0 && drawn(context, "FACING") > 0);
		shot(context, "77_three_arrows_near");
		// 足場は build() で置いてある（ここで置くと、記録に無い編集が増えて後ろの段の 1 tick 送りに影響する）
		server.runCommand(String.format(Locale.ROOT, "tp @a %.1f %d %.1f 180 62", origin.getX() + 3.5, origin.getY() + 12, origin.getZ() + 0.5));
		context.waitTicks(20);
		shot(context, "78_three_arrows_far");
		config.setMode(DisplayMode.FACING, false);
		for(DisplayMode mode : DisplayMode.values()) {
			config.setMode(mode, mode.defaultOn());
		}
		setGuiScale(context, 0);
		context.getInput().resizeWindow(854, 480);
		context.waitTicks(5);
		server.runCommand(String.format(Locale.ROOT, "tp @a %.1f %d %.1f -22 62", origin.getX() + 4.5, origin.getY() + 8, origin.getZ() - 8.5));
		server.runCommand("treel seek " + GameTestSupport.tip(server));
		context.waitTicks(6);
	}

	/** いまの payload のうち、その種類（変わった RT だけ）の出来事の位置の集合。 */
	private static Set<Long> expectedPositions(ClientGameTestContext context, TickEvent.Kind kind) {
		Set<Long> out = new HashSet<>();
		for (TickEvent e : events(context).events()) {
			if (e.kind() == kind && (kind != TickEvent.Kind.RANDOM_TICK || e.changed())) {
				out.add(e.pos());
			}
		}
		return out;
	}

	/** 変化順の番号・予約の残り・BUD が、同じ tick にそろって出ること。 */
	private void combinedScene(ClientGameTestContext context, TestServerContext server) {
		// 回路が動く tick のうち、そろうものを探す（BUD は budStage から続いている）
		boolean found = false;
		for (long t = circuitTick; t >= circuitTick - 4 && !found; t--) {
			server.runCommand("treel seek " + t);
			context.waitTicks(6);
			int order = drawn(context, "ORDER");
			int sched = drawn(context, "SCHEDULE");
			int bud = drawn(context, "BUD");
			T.log("combined candidate tick " + t + ": order " + order + ", schedule " + sched + ", bud " + bud);
			found = order >= 1 && sched >= 1 && bud == 2;
		}
		T.check("one tick shows numbered changes, countdowns and BUD together", found);
		server.runCommand("treel seek " + GameTestSupport.tip(server));
		context.waitTicks(6);
	}

	// ---- 表示モードのボタン・Alt+数字 ----

	private void modes(ClientGameTestContext context, TestServerContext server) {
		server.runCommand("treel seek " + GameTestSupport.tip(server));
		context.waitTicks(6);
		StepConfig config = StepConfig.get();
		for (DisplayMode mode : DisplayMode.values()) {
			T.check(mode + " is " + (mode.defaultOn() ? "on" : "off") + " by default", config.modeOn(mode) == mode.defaultOn());
		}
		int orderBefore = drawn(context, "ORDER");

		context.getInput().holdAlt();
		context.waitTicks(4);
		T.check("Alt opened the cursor screen", context.computeOnClient(PlaybackBarProbe::cursorScreenOpen));
		shot(context, "50_modes_alt_held");

		// Alt+1: 通電 off → on、Alt+2: 方向 off → on、Alt+4: 更新 on → off
		int powerBefore = drawn(context, "POWER");
		int directionBefore = drawn(context, "DIRECTION");
		T.check("power and direction marks are drawn at the tip (" + powerBefore + ", " + directionBefore + ")",
				powerBefore > 0 && directionBefore > 0);
		context.getInput().pressKey(InputConstants.KEY_1);
		context.waitTicks(3);
		T.check("Alt+1 turns power off and nothing is drawn for it", !config.modeOn(DisplayMode.POWER) && drawn(context, "POWER") == 0);
		T.check("... direction stays on", drawn(context, "DIRECTION") == directionBefore);
		context.getInput().pressKey(InputConstants.KEY_1);
		context.waitTicks(3);
		T.check("Alt+1 turns it back on", config.modeOn(DisplayMode.POWER) && drawn(context, "POWER") == powerBefore);
		context.getInput().pressKey(InputConstants.KEY_2);
		context.waitTicks(3);
		T.check("Alt+2 turns direction off and nothing is drawn for it", !config.modeOn(DisplayMode.DIRECTION) && drawn(context, "DIRECTION") == 0);
		context.getInput().pressKey(InputConstants.KEY_2);
		context.waitTicks(3);
		T.check("Alt+2 turns it back on", config.modeOn(DisplayMode.DIRECTION) && drawn(context, "DIRECTION") == directionBefore);
		context.getInput().pressKey(InputConstants.KEY_4);
		context.waitTicks(3);
		T.check("Alt+4 turns updates on", config.modeOn(DisplayMode.FLOW));
		context.getInput().pressKey(InputConstants.KEY_4);
		context.waitTicks(3);
		T.check("Alt+4 turns it off again", !config.modeOn(DisplayMode.FLOW) && drawn(context, "FLOW") == 0);

		// Alt+3: 変化順 off
		context.getInput().pressKey(InputConstants.KEY_3);
		context.waitTicks(3);
		T.check("Alt+3 turns the order mode off", !config.modeOn(DisplayMode.ORDER));
		T.check("no numbered boxes are drawn while it is off (was " + orderBefore + ")", drawn(context, "ORDER") == 0);
		T.check("the other modes stay on", drawn(context, "BUD") == 2);
		shot(context, "51_order_off");
		context.getInput().pressKey(InputConstants.KEY_3);
		context.waitTicks(3);
		T.check("Alt+3 turns it back on", config.modeOn(DisplayMode.ORDER) && drawn(context, "ORDER") == orderBefore);

		// Alt+7: BUD off、Alt+6: RT off、Alt+5: 予約 off
		context.getInput().pressKey(InputConstants.KEY_7);
		context.waitTicks(3);
		T.check("Alt+7 turns BUD off and nothing is drawn for it", !config.modeOn(DisplayMode.BUD) && drawn(context, "BUD") == 0);
		context.getInput().pressKey(InputConstants.KEY_6);
		context.waitTicks(3);
		T.check("Alt+6 turns RT off", !config.modeOn(DisplayMode.RANDOM) && drawn(context, "RANDOM") == 0);
		context.getInput().pressKey(InputConstants.KEY_5);
		context.waitTicks(3);
		T.check("Alt+5 turns scheduled ticks off", !config.modeOn(DisplayMode.SCHEDULE) && drawn(context, "SCHEDULE") == 0);
		shot(context, "52_only_order");
		for (int key : new int[] {InputConstants.KEY_5, InputConstants.KEY_6, InputConstants.KEY_7}) {
			context.getInput().pressKey(key);
		}
		context.waitTicks(3);
		T.check("Alt+5/6/7 turn them back on", config.modeOn(DisplayMode.SCHEDULE) && config.modeOn(DisplayMode.RANDOM)
				&& config.modeOn(DisplayMode.BUD));

		// ボタンのクリックでも切り替わる
		int[] chip = context.computeOnClient(mc -> OverlayProbe.chip(mc, "BUD"));
		moveCursor(context, chip[0] + chip[2] / 2.0, chip[1] + chip[3] / 2.0);
		context.getInput().pressMouse(LEFT);
		context.waitTicks(3);
		T.check("clicking the BUD button turns it off", !config.modeOn(DisplayMode.BUD));
		shot(context, "53_chip_hover");
		context.getInput().pressMouse(LEFT);
		context.waitTicks(3);
		T.check("clicking it again turns it on", config.modeOn(DisplayMode.BUD));
		int[] power = context.computeOnClient(mc -> OverlayProbe.chip(mc, "POWER"));
		moveCursor(context, power[0] + power[2] / 2.0, power[1] + power[3] / 2.0);
		context.getInput().pressMouse(LEFT);
		context.waitTicks(3);
		T.check("clicking the power button turns it off", !config.modeOn(DisplayMode.POWER) && drawn(context, "POWER") == 0);
		context.getInput().pressMouse(LEFT);
		context.waitTicks(3);
		T.check("clicking it again turns it on", config.modeOn(DisplayMode.POWER) && drawn(context, "POWER") == powerBefore);
		shot(context, "54_chip_power_tooltip");
		int[] flow = context.computeOnClient(mc -> OverlayProbe.chip(mc, "FLOW"));
		moveCursor(context, flow[0] + flow[2] / 2.0, flow[1] + flow[3] / 2.0);
		shot(context, "55_chip_flow_tooltip");

		context.getInput().releaseAlt();
		context.waitTicks(4);
		// 設定に残る: ファイルから読み直しても同じ
		config.setMode(DisplayMode.RANDOM, false);
		StepConfig.load();
		T.check("the on/off state is read back from the config file", !StepConfig.get().modeOn(DisplayMode.RANDOM)
				&& StepConfig.get().modeOn(DisplayMode.ORDER));
		StepConfig.get().setMode(DisplayMode.RANDOM, true);
		T.check("the bar is not compact so the buttons are shown", context.computeOnClient(mc -> OverlayProbe.chip(mc, "ORDER")) != null);
	}

	// ---- ログをたたむ ----

	private void logFold(ClientGameTestContext context, TestServerContext server) {
		StepConfig config = StepConfig.get();
		int[] header = context.computeOnClient(OverlayProbe::logHeader);
		context.getInput().holdAlt();
		context.waitTicks(4);
		moveCursor(context, header[0] + header[2] / 2.0, header[1] + header[3] / 2.0);
		context.getInput().pressMouse(LEFT);
		context.waitTicks(3);
		T.check("clicking the log header folds it", config.logFolded());
		int[] folded = context.computeOnClient(OverlayProbe::logPanel);
		T.check("a folded log is only the header", folded[3] <= 16);
		shot(context, "55_log_folded");
		context.getInput().releaseAlt();
		context.waitTicks(4);
		StepConfig.load();
		T.check("the folded state is read back from the config file", StepConfig.get().logFolded());
		GameTestSupport.stepOne(context, server);
		context.waitTicks(4);
		T.check("it stays folded after another tick", context.computeOnClient(OverlayProbe::logPanel)[3] <= 16);

		int[] h2 = context.computeOnClient(OverlayProbe::logHeader);
		context.getInput().holdAlt();
		context.waitTicks(4);
		moveCursor(context, h2[0] + h2[2] / 2.0, h2[1] + h2[3] / 2.0);
		context.getInput().pressMouse(LEFT);
		context.waitTicks(3);
		T.check("clicking again expands it", !StepConfig.get().logFolded());
		context.getInput().releaseAlt();
		context.waitTicks(4);
	}

	// ---- 長いログ ----

	private void logOverflow(ClientGameTestContext context, TestServerContext server) {
		// 1 tick に大量のブロックの変化を起こして、行数で切れる長さにする
		int x = origin.getX();
		int y = origin.getY();
		int z = origin.getZ();
		server.runCommand(String.format("fill %d %d %d %d %d %d redstone_lamp", x - 4, y, z - 3, x - 1, y, z - 3));
		server.runCommand(String.format("fill %d %d %d %d %d %d redstone_lamp", x - 4, y, z - 4, x - 1, y, z - 4));
		GameTestSupport.stepOne(context, server);
		context.waitTicks(4);
		List<String> rows = logRows(context);
		T.log("overflow rows: " + rows.size());
		T.check("the log is longer than the panel can show", context.computeOnClient(OverlayProbe::logOverflows));
		shot(context, "56_log_overflow");
		int[] panel = context.computeOnClient(OverlayProbe::logPanel);
		context.getInput().holdAlt();
		context.waitTicks(4);
		moveCursor(context, panel[0] + panel[2] / 2.0, panel[1] + panel[3] / 2.0);
		T.check("the log starts at the top", context.computeOnClient(mc -> OverlayProbe.logScroll()) == 0);
		context.getInput().scroll(-1);
		context.waitTicks(3);
		int scrolled = context.computeOnClient(mc -> OverlayProbe.logScroll());
		T.log("scrolled by " + scrolled);
		T.check("the wheel scrolls the log while Alt is held", scrolled > 0);
		shot(context, "57_log_scrolled");
		context.getInput().scroll(1);
		context.waitTicks(3);
		T.check("scrolling back returns to the top", context.computeOnClient(mc -> OverlayProbe.logScroll()) == 0);
		context.getInput().scroll(-1);
		context.waitTicks(2);
		GameTestSupport.stepOne(context, server);
		context.waitTicks(4);
		T.check("a new tick starts at the top again", context.computeOnClient(mc -> OverlayProbe.logScroll()) == 0);
		context.getInput().releaseAlt();
		context.waitTicks(4);
	}

	// ---- 四隅 ----

	private void corners(ClientGameTestContext context, TestServerContext server) {
		for (BarCorner corner : BarCorner.values()) {
			StepConfig.get().setBarCorner(corner);
			context.waitTicks(4);
			int[] bar = context.computeOnClient(PlaybackBarProbe::bar);
			int[] log = context.computeOnClient(OverlayProbe::logPanel);
			int guiW = context.computeOnClient(mc -> mc.getWindow().getGuiScaledWidth());
			boolean barRight = corner.isRight();
			boolean logRight = log[0] + log[2] / 2 > guiW / 2;
			T.check(corner.id() + ": the log is on the opposite side from the bar", logRight != barRight);
			boolean disjoint = log[0] + log[2] <= bar[0] || bar[0] + bar[2] <= log[0];
			T.check(corner.id() + ": the log does not overlap the bar", disjoint);
			boolean sameEdge = corner.isBottom() ? log[1] + log[3] == bar[1] + bar[3] || log[1] + log[3] >= bar[1] + bar[3] - 14
					: log[1] == bar[1];
			T.check(corner.id() + ": the log sits on the same top/bottom edge as the bar", sameEdge);
			int guiH = context.computeOnClient(mc -> mc.getWindow().getGuiScaledHeight());
			T.check(corner.id() + ": the log stays on screen", log[0] >= 0 && log[1] >= 0 && log[0] + log[2] <= guiW && log[1] + log[3] <= guiH);
			shot(context, "60_corner_" + corner.id());
		}
		StepConfig.get().setBarCorner(BarCorner.BOTTOM_RIGHT);
		context.waitTicks(3);
	}

	// ---- 狭い画面でバーと重ならない ----

	private void narrow(ClientGameTestContext context) {
		String language = context.computeOnClient(mc -> mc.options.languageCode);
		int guiScale = context.computeOnClient(mc -> mc.options.guiScale().get());
		int width = context.computeOnClient(mc -> mc.getWindow().getScreenWidth());
		int height = context.computeOnClient(mc -> mc.getWindow().getScreenHeight());
		for (String lang : new String[] {"en_us", "ja_jp"}) {
			GameTestSupport.setLanguage(context, lang);
			// GUI 427x240（標準のウィンドウ）と 320x240
			for (int windowW : new int[] {854, 640}) {
				context.getInput().resizeWindow(windowW, 480);
				setGuiScale(context, 2);
				for (BarCorner corner : BarCorner.values()) {
					StepConfig.get().setBarCorner(corner);
					context.waitTicks(4);
					int[] bar = context.computeOnClient(PlaybackBarProbe::bar);
					int[] log = context.computeOnClient(OverlayProbe::logPanel);
					int guiW = context.computeOnClient(mc -> mc.getWindow().getGuiScaledWidth());
					int guiH = context.computeOnClient(mc -> mc.getWindow().getGuiScaledHeight());
					String label = lang + " " + guiW + "x" + guiH + " " + corner.id();
					T.log(label + ": bar " + java.util.Arrays.toString(bar) + " log " + java.util.Arrays.toString(log));
					T.check(label + ": the log does not overlap the bar", log[0] + log[2] <= bar[0] || bar[0] + bar[2] <= log[0]
							|| log[1] + log[3] <= bar[1] || bar[1] + bar[3] <= log[1]);
					for (int[] r : new int[][] {bar, log}) {
						T.check(label + ": on screen", r[0] >= 0 && r[1] >= 0 && r[0] + r[2] <= guiW && r[1] + r[3] <= guiH);
					}
					shot(context, "61_narrow_" + lang + "_" + guiW + "_" + corner.id());
				}
			}
		}
		StepConfig.get().setBarCorner(BarCorner.BOTTOM_RIGHT);
		context.getInput().resizeWindow(width, height);
		setGuiScale(context, guiScale);
		GameTestSupport.setLanguage(context, language);
	}

	// ---- 古い payload・進行中 ----

	private void stale(ClientGameTestContext context, TestServerContext server) {
		TickEventsPayload real = events(context);
		T.check("a real payload is shown", context.computeOnClient(OverlayProbe::logShown) && drawn(context, "ORDER") + drawn(context, "BUD") > 0);
		// いまの tick と合わない payload は描かない
		TickEventsPayload old = new TickEventsPayload(real.tick() - 1, real.live(), real.randomUnchanged(),
				real.neighborQuiet(), real.shapeQuiet(), real.dropped(), real.schedulesTotal(), real.events(), real.pending(), real.schedules(), real.buds());
		context.runOnClient(mc -> StepClientState.setEventsForTest(old));
		context.waitTicks(3);
		T.check("a payload for another tick is not shown (log)", !context.computeOnClient(OverlayProbe::logShown));
		T.check("a payload for another tick is not drawn in the world", drawn(context, "ORDER") == 0 && drawn(context, "BUD") == 0
				&& drawn(context, "SCHEDULE") == 0);
		context.runOnClient(mc -> StepClientState.setEventsForTest(real));
		context.waitTicks(3);
		T.check("the matching payload is shown again", context.computeOnClient(OverlayProbe::logShown));

		// 進行中は、古い値が残っていても描かない
		server.runCommand("treel freeze");
		context.waitTicks(6);
		T.check("not frozen: the old payload is still held on the client", events(context) != null);
		T.check("not frozen: no log", !context.computeOnClient(OverlayProbe::logShown));
		T.check("not frozen: nothing drawn in the world", drawn(context, "ORDER") == 0 && drawn(context, "BUD") == 0);
		shot(context, "61_running_nothing");
		server.runCommand("treel freeze");
		context.waitTicks(6);
	}

	// ---- 向き（Alt+8） ----

	private static Map<Long, Integer> facings(ClientGameTestContext context) {
		return context.computeOnClient(mc -> OverlayProbe.drawnFacings());
	}

	private static Map<Long, String> delays(ClientGameTestContext context) {
		return context.computeOnClient(mc -> OverlayProbe.drawnDelays());
	}

	/** 区画の位置の遅延の数字（出ていなければ null）。 */
	private String delayAt(ClientGameTestContext context, int x, int z) {
		return delays(context).get(origin.offset(x, 0, z).asLong());
	}

	/** x・z は向きの確認の区画の原点からの位置。ブロックを置いて、矢印が出る向きを expected に足す（null なら装置ではない）。 */
	private void device(TestServerContext server, Map<Long, Integer> expected, int x, int z, String block, Direction arrow) {
		BlockPos pos = origin.offset(x, 0, z);
		cmd(server, "setblock %s " + block, pos);
		if (arrow != null) {
			expected.put(pos.asLong(), arrow.ordinal());
		}
	}

	/** 区画（origin より z が 12 以上）の分だけ。回路の装置も範囲内にあるので、比べるときは分ける。 */
	private Map<Long, Integer> inFacingArea(Map<Long, Integer> drawn) {
		Map<Long, Integer> out = new HashMap<>();
		drawn.forEach((pos, arrow) -> {
			if (BlockPos.of(pos).getZ() >= origin.getZ() + 12) {
				out.put(pos, arrow);
			}
		});
		return out;
	}

	private void view(ClientGameTestContext context, TestServerContext server, double x, int y, double z, int yaw, int pitch) {
		// 見えない足場に立つ（落ちないように）。y はプレイヤーの足の高さ（origin から）
		if (y > 0) {
			cmd(server, "setblock %s barrier", origin.offset((int) Math.floor(x), y - 1, (int) Math.floor(z)));
		}
		server.runCommand(String.format(Locale.ROOT, "tp @a %.1f %d %.1f %d %d", origin.getX() + x, origin.getY() + y, origin.getZ() + z,
				yaw, pitch));
		context.waitTicks(20);
	}

	private void facingStage(ClientGameTestContext context, TestServerContext server) {
		StepConfig config = StepConfig.get();
		for (DisplayMode mode : DisplayMode.values()) {
			config.setMode(mode, mode.defaultOn());
		}
		int x = origin.getX();
		int y = origin.getY();
		int z = origin.getZ();
		server.runCommand(String.format("fill %d %d %d %d %d %d light_gray_concrete", x - 4, y - 1, z + 11, x + 13, y - 1, z + 25));
		server.runCommand(String.format("fill %d %d %d %d %d %d air", x - 4, y, z + 11, x + 13, y + 6, z + 25));

		Map<Long, Integer> expected = new HashMap<>();
		// 水平（リピーター・コンパレーター・オブザーバーの facing は入力側。矢印は反対の出力側）
		device(server, expected, 0, 15, "repeater[facing=west]", Direction.EAST);
		device(server, expected, 2, 15, "repeater[facing=north,delay=2]", Direction.SOUTH);
		device(server, expected, 4, 15, "comparator[facing=west]", Direction.EAST);
		device(server, expected, 6, 15, "observer[facing=west]", Direction.EAST);
		device(server, expected, 8, 15, "observer[facing=south]", Direction.NORTH);
		device(server, expected, 10, 15, "hopper[facing=east]", Direction.EAST);
		// 上下
		device(server, expected, 0, 18, "observer[facing=down]", Direction.UP);
		device(server, expected, 2, 18, "observer[facing=up]", Direction.DOWN);
		device(server, expected, 4, 18, "piston[facing=up]", Direction.UP);
		device(server, expected, 6, 18, "dispenser[facing=up]", Direction.UP);
		device(server, expected, 8, 18, "dropper[facing=down]", Direction.DOWN);
		device(server, expected, 10, 18, "crafter[orientation=up_north]", Direction.UP);
		device(server, expected, 0, 21, "repeater[facing=west,delay=4]", Direction.EAST);
		device(server, expected, 2, 21, "crafter[orientation=west_up]", Direction.WEST);
		device(server, expected, 4, 21, "hopper[facing=down]", Direction.DOWN);
		device(server, expected, 6, 21, "sticky_piston[facing=north]", Direction.NORTH);
		device(server, expected, 8, 21, "stone", null);
		device(server, expected, 10, 21, "redstone_lamp", null);
		device(server, expected, 10, 24, "repeater[facing=west,delay=3]", Direction.EAST);
		// 動かす用: 粘着ピストンがオブザーバー（観測面は北）を東へ 1 ブロック押す
		BlockPos pusher = origin.offset(3, 0, 24);
		BlockPos from = pusher.east();
		BlockPos to = from.east();
		BlockPos power = pusher.west();
		device(server, expected, 3, 24, "sticky_piston[facing=east]", Direction.EAST);
		device(server, expected, 4, 24, "observer[facing=north]", Direction.SOUTH);
		context.waitTicks(5);
		GameTestSupport.stepOne(context, server);
		context.waitTicks(5);
		view(context, server, 5.0, 7, 10.5, 0, 45);

		T.check("facing is off by default and draws nothing", !config.modeOn(DisplayMode.FACING) && drawn(context, "FACING") == 0
				&& facings(context).isEmpty());

		context.getInput().holdAlt();
		context.waitTicks(4);
		context.getInput().pressKey(InputConstants.KEY_8);
		context.waitTicks(3);
		T.check("Alt+8 turns facing on", config.modeOn(DisplayMode.FACING));
		Map<Long, Integer> drawnNow = inFacingArea(facings(context));
		T.log("facing drawn: " + facings(context).size() + " in total, " + drawnNow.size() + " in the area");
		T.check("every device in the area has an arrow of the right direction, powered or not", drawnNow.equals(expected));
		T.check("the unpowered repeaters and pistons of the circuit have arrows too",
				facings(context).containsKey(lever.below().east().asLong()) && facings(context).containsKey(budPiston.asLong()));
		// 遅延の数字: リピーターは 1 段 2t、コンパレーター・オブザーバーは 2t。ほかの装置には出さない
		T.check("the repeaters show 2t/4t/6t/8t", "2t".equals(delayAt(context, 0, 15)) && "4t".equals(delayAt(context, 2, 15))
				&& "6t".equals(delayAt(context, 10, 24)) && "8t".equals(delayAt(context, 0, 21)));
		T.check("comparators and observers show 2t, upward ones too", "2t".equals(delayAt(context, 4, 15))
				&& "2t".equals(delayAt(context, 6, 15)) && "2t".equals(delayAt(context, 0, 18)));
		T.check("hoppers and pistons have no delay", delayAt(context, 10, 15) == null && delayAt(context, 4, 18) == null);
		int[] chip = context.computeOnClient(mc -> OverlayProbe.chip(mc, "FACING"));
		moveCursor(context, chip[0] + chip[2] / 2.0, chip[1] + chip[3] / 2.0);
		shot(context, "90_facing_chip_tooltip");
		GameTestSupport.setLanguage(context, "en_us");
		shot(context, "90b_facing_chip_tooltip_en");
		GameTestSupport.setLanguage(context, "ja_jp");
		context.getInput().pressMouse(LEFT);
		context.waitTicks(3);
		T.check("clicking the facing button turns it off and the arrows are gone", !config.modeOn(DisplayMode.FACING)
				&& drawn(context, "FACING") == 0 && delays(context).isEmpty());
		context.getInput().pressMouse(LEFT);
		context.waitTicks(3);
		T.check("clicking it again turns it on", config.modeOn(DisplayMode.FACING) && !facings(context).isEmpty());
		context.getInput().releaseAlt();
		context.waitTicks(4);

		// ブロックの状態が変わったら、tick を動かさなくても調べ直す。tick を戻すと、前の向きに戻る
		long before = tick(server);
		BlockPos turned = origin.offset(0, 0, 15);
		cmd(server, "setblock %s repeater[facing=north]", turned);
		context.waitTicks(4);
		T.check("turning a repeater while frozen updates its arrow", Integer.valueOf(Direction.SOUTH.ordinal())
				.equals(facings(context).get(turned.asLong())));
		GameTestSupport.stepOne(context, server);
		context.waitTicks(4);

		cmd(server, "setblock %s redstone_block", power);
		boolean moving = false;
		for (int i = 0; i < 6; i++) {
			GameTestSupport.stepOne(context, server);
			context.waitTicks(3);
			if (server.computeOnServer(s -> s.overworld().getBlockState(to).is(net.minecraft.world.level.block.Blocks.MOVING_PISTON))) {
				moving = true;
				T.check("a moving observer keeps its arrow at the destination",
						Integer.valueOf(Direction.SOUTH.ordinal()).equals(facings(context).get(to.asLong())));
			}
		}
		T.check("the piston was seen mid-move", moving);
		long after = tick(server);
		T.check("after the push, the arrow moved with the observer and the extended piston keeps its own",
				facings(context).containsKey(to.asLong()) && !facings(context).containsKey(from.asLong())
						&& Integer.valueOf(Direction.EAST.ordinal()).equals(facings(context).get(pusher.asLong())));
		server.runCommand("treel seek " + before);
		context.waitTicks(8);
		T.check("rewinding brings back the old directions and positions", inFacingArea(facings(context)).equals(expected));
		server.runCommand("treel seek " + after);
		context.waitTicks(8);
		T.check("... and going forward again follows", facings(context).containsKey(to.asLong()) && !facings(context).containsKey(from.asLong()));

		delayClick(context, server);
		facingShots(context, server);
		delayShots(context, server);
		for (DisplayMode mode : DisplayMode.values()) {
			config.setMode(mode, mode.defaultOn());
		}
	}

	/** 停止中にリピーターを右クリックして遅延を変える。数字はすぐ変わり、tick を戻すとその tick の設定に戻る。 */
	private void delayClick(ClientGameTestContext context, TestServerContext server) {
		server.runCommand("treel seek " + GameTestSupport.tip(server));
		context.waitTicks(6);
		long before = tick(server);
		GameTestSupport.stepOne(context, server);
		context.waitTicks(3);
		// (10, 24) のリピーターを、手前（北）から見下ろして狙う
		view(context, server, 10.5, 0, 22.5, 0, 38);
		T.check("the repeater to click starts at 6t", "6t".equals(delayAt(context, 10, 24)));
		context.getInput().pressMouse(RIGHT);
		context.waitTicks(4);
		T.check("right-clicking a repeater while frozen changes the number at once", "8t".equals(delayAt(context, 10, 24)));
		GameTestSupport.stepOne(context, server);
		context.waitTicks(3);
		long after = tick(server);
		server.runCommand("treel seek " + before);
		context.waitTicks(8);
		T.check("rewinding brings back the old delay", "6t".equals(delayAt(context, 10, 24)));
		server.runCommand("treel seek " + after);
		context.waitTicks(8);
		T.check("... and going forward again follows", "8t".equals(delayAt(context, 10, 24)));
	}

	/** 遅延 1〜4 段のリピーターを、南向きと東向きに並べた画像（向きだけ・ほかの既定の表示も全部）。コンパレーターとオブザーバーも添える。 */
	private void delayShots(ClientGameTestContext context, TestServerContext server) {
		StepConfig config = StepConfig.get();
		int x = origin.getX();
		int y = origin.getY();
		int z = origin.getZ();
		server.runCommand("treel seek " + GameTestSupport.tip(server));
		context.waitTicks(6);
		server.runCommand(String.format("fill %d %d %d %d %d %d light_gray_concrete", x - 3, y - 1, z + 26, x + 12, y - 1, z + 33));
		server.runCommand(String.format("fill %d %d %d %d %d %d air", x - 3, y, z + 26, x + 12, y + 6, z + 33));
		for (int i = 0; i < 4; i++) {
			cmd(server, "setblock %s repeater[facing=north,delay=" + (i + 1) + "]", origin.offset(i * 2, 0, 28));
			cmd(server, "setblock %s repeater[facing=west,delay=" + (i + 1) + "]", origin.offset(i * 2, 0, 31));
		}
		cmd(server, "setblock %s comparator[facing=north]", origin.offset(8, 0, 28));
		cmd(server, "setblock %s comparator[facing=west]", origin.offset(8, 0, 31));
		cmd(server, "setblock %s observer[facing=north]", origin.offset(10, 0, 28));
		cmd(server, "setblock %s observer[facing=west]", origin.offset(10, 0, 31));
		GameTestSupport.stepOne(context, server);
		context.waitTicks(3);
		// 入力を入れて進める（変化順・予約・通電・方向が同じ所に出る状態）
		for (int i = 0; i < 4; i++) {
			cmd(server, "setblock %s redstone_block", origin.offset(i * 2, 0, 27));
			cmd(server, "setblock %s redstone_block", origin.offset(i * 2 - 1, 0, 31));
		}
		for (int i = 0; i < 2; i++) {
			GameTestSupport.stepOne(context, server);
			context.waitTicks(3);
		}
		config.setLogFolded(true);
		config.setCompactBar(true);
		context.getInput().resizeWindow(1280, 720);
		setGuiScale(context, 2);
		for (boolean all : new boolean[] {false, true}) {
			for (DisplayMode mode : DisplayMode.values()) {
				config.setMode(mode, mode == DisplayMode.FACING || all && mode.defaultOn());
			}
			String name = all ? "all" : "only";
			view(context, server, 4.5, 6, 29.5, 0, 90);
			shot(context, "99a_delay_" + name + "_above");
			view(context, server, 4.5, 3, 24.5, 0, 38);
			shot(context, "99b_delay_" + name + "_diagonal");
		}
		config.setLogFolded(false);
		config.setCompactBar(false);
		setGuiScale(context, 0);
		context.getInput().resizeWindow(854, 480);
		context.waitTicks(4);
	}

	private void facingShots(ClientGameTestContext context, TestServerContext server) {
		StepConfig config = StepConfig.get();
		context.getInput().resizeWindow(1280, 720);
		setGuiScale(context, 2);
		config.setLogFolded(true);
		config.setCompactBar(true);
		for (DisplayMode mode : DisplayMode.values()) {
			config.setMode(mode, mode == DisplayMode.FACING);
		}
		// 上下向きの確認用に、信号を出しているオブザーバー（方向の黄色い矢印が出る）と、リピーター
		cmd(server, "setblock %s observer[facing=down,powered=true]", origin.offset(0, 0, 18));
		cmd(server, "setblock %s observer[facing=west,powered=true]", origin.offset(6, 0, 15));
		cmd(server, "setblock %s redstone_block", origin.offset(-1, 0, 21));
		GameTestSupport.stepOne(context, server);
		context.waitTicks(3);
		cmd(server, "setblock %s observer[facing=down,powered=true]", origin.offset(0, 0, 18));
		cmd(server, "setblock %s observer[facing=west,powered=true]", origin.offset(6, 0, 15));
		cmd(server, "setblock %s repeater[facing=west,powered=true]", origin.offset(0, 0, 21));
		view(context, server, 5.0, 6, 11.5, 0, 45);
		shot(context, "91_facing_only");
		config.setMode(DisplayMode.DIRECTION, true);
		context.waitTicks(4);
		shot(context, "92_facing_and_direction");
		view(context, server, 4.0, 0, 11.5, 0, 12);
		shot(context, "93_facing_from_side");
		view(context, server, 5.0, 8, 18.5, 0, 90);
		shot(context, "94_facing_from_above");
		view(context, server, 1.5, 2, 15.5, 0, 45);
		shot(context, "95_facing_vertical_close");
		view(context, server, 7.0, 2, 12.5, 0, 35);
		shot(context, "96_facing_observer_mark");
		// バー（日英）。ボタンが 8 つ並んだ幅
		config.setCompactBar(false);
		view(context, server, 5.0, 6, 11.5, 0, 45);
		shot(context, "97_facing_bar_ja");
		GameTestSupport.setLanguage(context, "en_us");
		shot(context, "98_facing_bar_en");
		view(context, server, 1.5, 2, 15.5, 0, 45);
		shot(context, "99_facing_vertical_en");
		GameTestSupport.setLanguage(context, "ja_jp");
		config.setLogFolded(false);
		setGuiScale(context, 0);
		context.getInput().resizeWindow(854, 480);
		context.waitTicks(4);
	}

	// ---- 設定画面（段 8） ----

	private static boolean settingsOpen(ClientGameTestContext context) {
		return context.computeOnClient(SettingsProbe::isOpen);
	}

	/** 開いているタブの部品（または タブ・RESET・DONE）を、見えるところまでスクロールしてから真ん中を押す。 */
	private static void clickSettings(ClientGameTestContext context, String name) {
		context.runOnClient(mc -> SettingsProbe.reveal(mc, name));
		context.waitTick();
		int[] r = context.computeOnClient(mc -> SettingsProbe.button(mc, name));
		moveCursor(context, r[0] + r[2] / 2.0, r[1] + r[3] / 2.0);
		context.getInput().pressMouse(LEFT);
		context.waitTicks(3);
	}

	/** 入力欄（RADIUS・HISTORY・MEMORY）をクリックして、中身を消して text を打つ。 */
	private static void typeSettings(ClientGameTestContext context, String field, String text) {
		context.runOnClient(mc -> SettingsProbe.reveal(mc, field));
		context.waitTick();
		int[] r = context.computeOnClient(mc -> SettingsProbe.button(mc, field));
		moveCursor(context, r[0] + r[2] / 2.0, r[1] + r[3] / 2.0);
		context.getInput().pressMouse(LEFT);
		context.waitTick();
		context.getInput().pressKey(InputConstants.KEY_END);
		for (int i = 0; i < 6; i++) {
			context.getInput().pressKey(InputConstants.KEY_BACKSPACE);
		}
		context.getInput().typeChars(text);
		context.waitTicks(2);
	}

	private static String settingsText(ClientGameTestContext context, String field) {
		return context.computeOnClient(mc -> SettingsProbe.fieldText(mc, field));
	}

	private void settingsScreen(ClientGameTestContext context, TestServerContext server) {
		StepConfig config = StepConfig.get();
		server.runCommand("treel seek " + GameTestSupport.tip(server));
		context.waitTicks(6);

		// ⚙ ボタンはバーにあり、小さくしても残る
		T.check("the bar has the gear button", context.computeOnClient(mc -> PlaybackBarProbe.button(mc, "SETTINGS")) != null);
		config.setCompactBar(true);
		context.waitTicks(3);
		T.check("the gear button stays when the bar is compact", context.computeOnClient(mc -> PlaybackBarProbe.button(mc, "SETTINGS")) != null);
		config.setCompactBar(false);
		context.waitTicks(3);

		// Alt を押している間に ⚙ を押すと設定画面が開く（Alt のカーソル画面は設定画面に差し替わる）
		context.getInput().holdAlt();
		context.waitTicks(4);
		int[] gear = context.computeOnClient(mc -> PlaybackBarProbe.button(mc, "SETTINGS"));
		moveCursor(context, gear[0] + gear[2] / 2.0, gear[1] + gear[3] / 2.0);
		shot(context, "80_settings_gear_tooltip");
		context.getInput().pressMouse(LEFT);
		context.waitTicks(4);
		T.check("clicking the gear opens the settings screen", settingsOpen(context));
		T.check("the Alt cursor screen is replaced", !context.computeOnClient(PlaybackBarProbe::cursorScreenOpen));
		context.getInput().releaseAlt();
		context.waitTicks(4);
		T.check("the settings screen stays open after Alt is released", settingsOpen(context));

		// いまの設定が入っている。表示モードは全部並ぶ
		clickSettings(context, "TAB_RECORD");
		T.check("the fields show the current values", Integer.toString(config.radius()).equals(settingsText(context, "RADIUS"))
				&& Integer.toString(config.history()).equals(settingsText(context, "HISTORY"))
				&& Integer.toString(config.memoryMb()).equals(settingsText(context, "MEMORY")));
		shot(context, "81_settings");
		clickSettings(context, "TAB_VIEW");
		for (DisplayMode mode : DisplayMode.values()) {
			T.verify(mode + " has a toggle", context.computeOnClient(mc -> SettingsProbe.button(mc, mode.name())) != null);
		}
		shot(context, "81_settings_view");

		// クライアント側: 押した時点で設定に書かれる
		clickSettings(context, "CORNER_TOP_LEFT");
		T.check("the top left choice moves the bar there", config.barCorner() == BarCorner.TOP_LEFT);
		int[] bar = context.computeOnClient(PlaybackBarProbe::bar);
		T.check("the bar moved to the left right away", bar[0] < 100);
		clickSettings(context, "CORNER_TOP_RIGHT");
		T.check("... top right", config.barCorner() == BarCorner.TOP_RIGHT);
		clickSettings(context, "CORNER_BOTTOM_LEFT");
		T.check("... bottom left", config.barCorner() == BarCorner.BOTTOM_LEFT);
		clickSettings(context, "CORNER_BOTTOM_RIGHT");
		T.check("... and back to bottom right", config.barCorner() == BarCorner.BOTTOM_RIGHT);
		clickSettings(context, "COMPACT");
		T.check("the compact switch turns the compact bar on", config.compactBar());
		clickSettings(context, "COMPACT");
		T.check("... and off", !config.compactBar());
		clickSettings(context, "LOG");
		T.check("the log switch turns the log off (folded)", config.logFolded());
		clickSettings(context, "LOG");
		T.check("... and on", !config.logFolded());
		T.check("cursor control is hold by default", config.cursorMode() == CursorMode.HOLD);
		clickSettings(context, "CURSOR_TOGGLE");
		T.check("the toggle choice switches cursor control to toggle", config.cursorMode() == CursorMode.TOGGLE);
		shot(context, "81b_settings_cursor_toggle");
		clickSettings(context, "CURSOR_HOLD");
		T.check("... and back to hold", config.cursorMode() == CursorMode.HOLD);
		clickSettings(context, "POWER");
		T.check("a mode toggle turns the mode off", !config.modeOn(DisplayMode.POWER));
		clickSettings(context, "POWER");
		T.check("... and on", config.modeOn(DisplayMode.POWER));
		clickSettings(context, "FLOW");
		T.check("the toggle of a mode that is off turns it on", config.modeOn(DisplayMode.FLOW));
		clickSettings(context, "FLOW");
		T.check("... and off", !config.modeOn(DisplayMode.FLOW));
		clickSettings(context, "FACING");
		T.check("the eighth toggle (facing) turns the mode on", config.modeOn(DisplayMode.FACING));
		clickSettings(context, "FACING");
		T.check("... and off", !config.modeOn(DisplayMode.FACING));
		// 「初期値に戻す」は開いているタブの分だけ
		config.setBarCorner(BarCorner.TOP_LEFT);
		config.setCompactBar(true);
		config.setMode(DisplayMode.FLOW, true);
		int radiusBefore = config.radius();
		clickSettings(context, "RESET");
		T.check("reset on the display tab restores the display settings", config.barCorner() == BarCorner.DEFAULT
				&& !config.compactBar() && !config.modeOn(DisplayMode.FLOW) && config.radius() == radiusBefore);

		// 入力欄: 数字だけ。Esc で取り消し（設定は変わらない）
		int radius0 = config.radius();
		int history0 = config.history();
		int memory0 = config.memoryMb();
		clickSettings(context, "TAB_RECORD");
		typeSettings(context, "RADIUS", "7x");
		T.check("only digits go in", "7".equals(settingsText(context, "RADIUS")));
		typeSettings(context, "HISTORY", "1200");
		clickSettings(context, "TAB_VIEW");
		clickSettings(context, "TAB_RECORD");
		T.check("typed values stay across tabs", "7".equals(settingsText(context, "RADIUS"))
				&& "1200".equals(settingsText(context, "HISTORY")));
		clickSettings(context, "RESET");
		T.check("reset on the recording tab only fills in the defaults",
				Integer.toString(StepMath.DEFAULT_RADIUS).equals(settingsText(context, "RADIUS"))
						&& Integer.toString(StepMath.DEFAULT_HISTORY).equals(settingsText(context, "HISTORY"))
						&& config.radius() == radius0 && config.history() == history0);
		typeSettings(context, "RADIUS", "7");
		typeSettings(context, "HISTORY", "1200");
		context.getInput().pressKey(InputConstants.KEY_ESCAPE);
		context.waitTicks(10);
		T.check("Esc closes the settings screen", !settingsOpen(context));
		T.check("Esc discards the edited values", config.radius() == radius0 && config.history() == history0 && config.memoryMb() == memory0);

		// 「完了」で確定: ワールドの中なのでコマンドとして送られる（同じ処理・同じ範囲の丸め）
		context.runOnClient(SettingsProbe::open);
		context.waitTicks(3);
		T.check("the screen opens again", settingsOpen(context));
		typeSettings(context, "RADIUS", "5");
		typeSettings(context, "HISTORY", "99999");
		typeSettings(context, "MEMORY", "99999");
		shot(context, "82_settings_out_of_range");
		clickSettings(context, "DONE");
		context.waitTicks(10);
		T.check("Done closes the screen", !settingsOpen(context));
		T.check("radius was set to 5 through /treel config", config.radius() == 5);
		T.check("history above the range was clamped to the maximum (72000)", config.history() == 72000);
		T.check("memory above the range was clamped to the maximum (16384)", config.memoryMb() == 16384);
		T.check("the server recorder is still working after the change", GameTestSupport.tip(server) >= 0);

		// 空の欄は現在の値のまま（コマンドを送らない）
		context.runOnClient(SettingsProbe::open);
		context.waitTicks(3);
		typeSettings(context, "HISTORY", "");
		typeSettings(context, "MEMORY", "256");
		clickSettings(context, "DONE");
		context.waitTicks(10);
		T.check("an empty field keeps the current value", config.history() == 72000);
		T.check("memory was set back to 256", config.memoryMb() == 256);
		server.runCommand("treel config radius " + radius0);
		server.runCommand("treel config history " + history0);
		context.waitTicks(10);
		T.check("the settings are back to what they were", config.radius() == radius0 && config.history() == history0
				&& config.memoryMb() == memory0);
		context.waitTicks(3);
	}

	/**
	 * ワールドの外（タイトル画面。Mod Menu から開いたときと同じ）で設定画面を開き、「完了」で設定ファイルへ直接書かれることを確かめる。
	 * 世界を閉じたあとに呼ぶ。
	 */
	private void settingsOutsideWorld(ClientGameTestContext context) {
		StepConfig config = StepConfig.get();
		int radius0 = config.radius();
		int history0 = config.history();
		int memory0 = config.memoryMb();
		context.runOnClient(SettingsProbe::open);
		context.waitTicks(5);
		T.check("outside a world: the screen opens", settingsOpen(context));
		shot(context, "83_settings_title");
		typeSettings(context, "RADIUS", "6");
		typeSettings(context, "HISTORY", "300");
		typeSettings(context, "MEMORY", "128");
		clickSettings(context, "DONE");
		context.waitTicks(5);
		T.check("outside a world: Done writes the values to the config directly",
				config.radius() == 6 && config.history() == 300 && config.memoryMb() == 128);
		StepConfig.load();
		T.check("outside a world: the values are in the config file",
				StepConfig.get().radius() == 6 && StepConfig.get().history() == 300 && StepConfig.get().memoryMb() == 128);
		StepConfig.get().setRadius(radius0);
		StepConfig.get().setHistory(history0);
		StepConfig.get().setMemoryMb(memory0);
	}

	/** カーソルを GUI 座標へ動かして 1 tick 待つ。 */
	private static void moveCursor(ClientGameTestContext context, double guiX, double guiY) {
		double scale = context.computeOnClient(mc -> (double) mc.getWindow().getGuiScale());
		context.getInput().setCursorPos(guiX * scale, guiY * scale);
		context.waitTick();
	}
}
