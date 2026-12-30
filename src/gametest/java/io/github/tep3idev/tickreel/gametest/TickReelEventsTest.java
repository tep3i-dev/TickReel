package io.github.tep3idev.tickreel.gametest;

import static io.github.tep3idev.tickreel.gametest.GameTestSupport.gameTime;
import static io.github.tep3idev.tickreel.gametest.GameTestSupport.onRecorder;
import static io.github.tep3idev.tickreel.gametest.GameTestSupport.recorder;
import static io.github.tep3idev.tickreel.gametest.GameTestSupport.rewound;
import static io.github.tep3idev.tickreel.gametest.GameTestSupport.tick;
import static io.github.tep3idev.tickreel.gametest.GameTestSupport.tip;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeverBlock;
import net.minecraft.world.level.block.piston.PistonBaseBlock;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import io.github.tep3idev.tickreel.TickEventsPayload;
import io.github.tep3idev.tickreel.TrackPayload;
import io.github.tep3idev.tickreel.client.StepClientState;
import io.github.tep3idev.tickreel.history.BudEntry;
import io.github.tep3idev.tickreel.history.BudMath;
import io.github.tep3idev.tickreel.history.ScheduledEntry;
import io.github.tep3idev.tickreel.history.StepRecorder;
import io.github.tep3idev.tickreel.history.TickEvent;
import io.github.tep3idev.tickreel.history.TickView;
import io.github.tep3idev.tickreel.history.TrackMarks;

/**
 * 段 6 コミット 1: 1 tick の中の出来事の記録（./gradlew runClientGameTest）。
 * 停止して 1 tick ずつ実際に計算し、毎 tick の出来事（{@link TickView}）を取る。次を確かめる。
 * <ul>
 * <li>リピーターの予約 tick → ピストンのブロックイベントの予約 → 実行 → ブロックの変化、の順と、原因（parent）の結びつき</li>
 * <li>vanilla の順（予約 tick → ランダム tick → ブロックイベント）が記録の通し番号にそのまま出る</li>
 * <li>プレイヤー操作（レバーを使う・壊す）が出来事になり、その結果のブロックの変化が結びつく。積んである編集は pending で見える</li>
 * <li>予約の残り（あと何 tick）、ランダムティックで変わった小麦が位置つきで記録され、変わらなかった分は数だけ</li>
 * <li>準接続（QC）で BUD になったピストン・ドロッパーが出て、近隣更新で動いたら消える。始まりの tick のトラックの点（BUD）</li>
 * <li>戻す・なぞる・シークで見る出来事が、最初に計算したときの記録と同じ。分岐で未来の出来事も捨てる（バイト数の帳簿が数え直しと一致）</li>
 * <li>クライアントへ出来事・トラックの点が届く。/treel events が動く</li>
 * </ul>
 * 結果は "[tickreel-events]" で始まる行。失敗したら例外で止める。
 */
public class TickReelEventsTest implements FabricClientGameTest {
	private static final GameTestSupport T = new GameTestSupport("[tickreel-events] ");

	private BlockPos origin;
	private BlockPos lever;
	private BlockPos rep1;
	private BlockPos rep2;
	private BlockPos piston;
	private BlockPos lamp;
	private BlockPos budPiston;
	private BlockPos budSource;
	private BlockPos budFix;
	private BlockPos dropper;
	private BlockPos dropperSource;
	private BlockPos blockedPiston;

	/** 論理 tick → そのとき（計算した直後）の出来事 */
	private final Map<Long, TickView> byTick = new HashMap<>();
	private long baseTick;

	@Override
	public void runTest(ClientGameTestContext context) {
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
			baseTick = tick(server);
			byTick.put(baseTick, viewNow(server));

			circuitAndPlayer(context, server);
			budStage(context, server);
			randomTickStage(context, server);
			vanillaOrderEverywhere();
			replayStage(context, server);
			clientStage(context, server);
			branchAndMemory(context, server);

			server.runCommand("gamerule random_tick_speed 3");
			T.log("ALL CHECKS PASSED");
		}
	}

	// ---- 回路・プレイヤー操作・予約の残り ----

	private void circuitAndPlayer(ClientGameTestContext context, TestServerContext server) {
		// プレイヤーがレバーを使う（停止中の編集）。まだ frame に取り込まれていない出来事は pending で見える
		boolean toggled = server.computeOnServer(s -> {
			ServerPlayer player = s.getPlayerList().getPlayers().get(0);
			ServerLevel level = s.overworld();
			boolean before = level.getBlockState(lever).getValue(LeverBlock.POWERED);
			BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(lever), Direction.UP, lever, false);
			player.gameMode.useItemOn(player, level, ItemStack.EMPTY, InteractionHand.MAIN_HAND, hit);
			return level.getBlockState(lever).getValue(LeverBlock.POWERED) != before;
		});
		T.check("the player's use toggled the lever", toggled);
		TickView pending = viewNow(server);
		print("pending after the player used the lever", pending);
		TickEvent playerEvent = find(pending.pending(), TickEvent.Kind.PLAYER, lever);
		T.check("pending has the player's lever use", playerEvent != null && playerEvent.a() == TickEvent.PLAYER_USE_BLOCK);
		TickEvent leverChange = find(pending.pending(), TickEvent.Kind.BLOCK, lever);
		T.check("the lever change is the result of the player's use",
				leverChange != null && leverChange.parent() == playerEvent.seq() && playerEvent.changed());
		T.check("the lever now reads as powered", Block.stateById(leverChange.b()).getValue(LeverBlock.POWERED));
		T.check("a view with pending edits is read live", pending.live());
		context.waitTicks(3);
		TickEventsPayload sent = clientEvents(context);
		T.check("the client received the pending edit", sent != null && sent.pending().equals(pending.pending()) && sent.live());

		// 1 tick ずつ実際に計算する。毎 tick の出来事を取る
		List<TickView> frames = new ArrayList<>();
		for (int i = 1; i <= 12; i++) {
			GameTestSupport.stepOne(context, server);
			TickView view = viewNow(server);
			byTick.put(view.tick(), view);
			frames.add(view);
			print("tick " + view.tick(), view);
		}

		// 停止中の編集は、次の tick の出来事に合流する: 先頭がプレイヤー操作、その結果のレバー
		TickView first = frames.get(0);
		T.check("the edit joined the first computed tick (player use first)",
				first.events().size() >= 2 && first.events().get(0).kind() == TickEvent.Kind.PLAYER
						&& first.events().get(1).kind() == TickEvent.Kind.BLOCK && first.events().get(1).parent() == 0);
		T.check("nothing is pending after the tick", first.pending().isEmpty() && !first.live());

		// 予約の残り: リピーター 1 は次の tick（残り 1）、リピーター 2 は 2 tick 後に動く
		int repeaterId = BuiltInRegistries.BLOCK.getId(Blocks.REPEATER);
		ScheduledEntry s1 = schedule(frames.get(0), rep1);
		T.check("repeater 1 is scheduled, 1 tick left after the lever tick",
				s1 != null && s1.remaining() == 1 && s1.target() == repeaterId && !s1.fluid());
		ScheduledEntry s2 = schedule(frames.get(1), rep2);
		T.check("repeater 2 is scheduled, 2 ticks left", s2 != null && s2.remaining() == 2 && schedule(frames.get(1), rep1) == null);
		ScheduledEntry s3 = schedule(frames.get(2), rep2);
		T.check("repeater 2 counts down to 1", s3 != null && s3.remaining() == 1);
		T.check("repeater 2 is gone once it ran", schedule(frames.get(3), rep2) == null);

		// リピーターの予約 tick → ピストンのブロックイベントの予約 → 実行 → ブロックの変化
		TickView r1 = frames.get(1);
		TickEvent stx1 = find(r1.events(), TickEvent.Kind.SCHEDULED_BLOCK, rep1);
		T.check("repeater 1 ran as a scheduled tick in tick 2", stx1 != null && stx1.changed() && stx1.b() == 1);
		T.check("its block change is tied to it", hasChild(r1.events(), stx1, TickEvent.Kind.BLOCK, rep1));

		TickView r2 = frames.get(3);
		TickEvent stx2 = find(r2.events(), TickEvent.Kind.SCHEDULED_BLOCK, rep2);
		TickEvent queued = find(r2.events(), TickEvent.Kind.BLOCK_EVENT_QUEUED, piston);
		TickEvent ran = find(r2.events(), TickEvent.Kind.BLOCK_EVENT_RUN, piston);
		T.check("tick 4 has the scheduled tick, the queued block event and the run", stx2 != null && queued != null && ran != null);
		T.check("order: scheduled tick -> block event queued -> block event run",
				stx2.seq() < queued.seq() && queued.seq() < ran.seq());
		// 段 7: 近隣更新が間に入るので、予約は「予約 tick の実行 → 近隣更新 → ブロックイベントの予約」とつながる（直接の子ではない）
		T.check("the queued block event was caused by the repeater's scheduled tick (through a neighbour update)",
				descendsFrom(r2.events(), queued, stx2)
						&& r2.events().get(queued.parent()).kind() == TickEvent.Kind.NEIGHBOR_UPDATE);
		T.check("the piston event is an extension", TickEvent.blockEventType(queued.b()) == 0
				&& TickEvent.blockEventType(ran.b()) == 0);
		T.check("the scheduled tick changed the repeater", stx2.changed() && hasChild(r2.events(), stx2, TickEvent.Kind.BLOCK, rep2));
		TickEvent extend = null;
		for (TickEvent e : r2.events()) {
			if (e.kind() == TickEvent.Kind.BLOCK && e.parent() == ran.seq() && e.pos() == piston.asLong()
					&& Block.stateById(e.b()).getBlock() instanceof PistonBaseBlock
					&& Block.stateById(e.b()).getValue(PistonBaseBlock.EXTENDED)) {
				extend = e;
			}
		}
		T.check("the piston's state change is the result of the block event", extend != null && ran.changed());
		T.check("the block event ran in the same tick, after the scheduled tick (vanilla order)", ran.seq() > stx2.seq());

		// プレイヤーが壊す: 壊した結果のブロックの変化が結びつく
		boolean destroyed = server.computeOnServer(s -> {
			ServerPlayer player = s.getPlayerList().getPlayers().get(0);
			return player.gameMode.destroyBlock(lamp);
		});
		T.check("the player destroyed the lamp", destroyed);
		TickView destroyView = viewNow(server);
		TickEvent destroy = find(destroyView.pending(), TickEvent.Kind.PLAYER, lamp);
		T.check("destroying is a player action with its block change tied to it", destroy != null
				&& destroy.a() == TickEvent.PLAYER_DESTROY && hasChild(destroyView.pending(), destroy, TickEvent.Kind.BLOCK, lamp));
		GameTestSupport.stepOne(context, server);
		byTick.put(tick(server), viewNow(server));
	}

	// ---- BUD ----

	private void budStage(ClientGameTestContext context, TestServerContext server) {
		int pistonId = BuiltInRegistries.BLOCK.getId(Blocks.STICKY_PISTON);
		int dropperId = BuiltInRegistries.BLOCK.getId(Blocks.DROPPER);
		cmd(server, "setblock %s sticky_piston[facing=east]", budPiston);
		cmd(server, "setblock %s dropper[facing=up]", dropper);
		GameTestSupport.stepOne(context, server);
		TickView quiet = viewNow(server);
		byTick.put(quiet.tick(), quiet);
		T.check("no BUD before the quasi-connectivity", quiet.buds().isEmpty());

		// 誤判定しやすい場面: 動力を受けているが、押す先が黒曜石で詰まっていて動けないピストン（正常な待ち。BUD ではない）
		cmd(server, "setblock %s obsidian", blockedPiston.east());
		cmd(server, "setblock %s sticky_piston[facing=east]", blockedPiston);
		cmd(server, "setblock %s redstone_block", blockedPiston.west());
		GameTestSupport.stepOne(context, server);
		boolean blockedPowered = server.computeOnServer(s -> ((io.github.tep3idev.tickreel.mixin.PistonBaseBlockInvoker)
				Blocks.STICKY_PISTON).tickreel$getNeighborSignal(s.overworld(), blockedPiston, Direction.EAST));
		T.check("the blocked piston is powered and not extended (a normal wait, not BUD)", blockedPowered
				&& !server.computeOnServer(s -> s.overworld().getBlockState(blockedPiston).getValue(PistonBaseBlock.EXTENDED))
				&& bud(viewNow(server), blockedPiston) == null);
		byTick.put(tick(server), viewNow(server));

		// 真上のマスの隣に動力（QC）。ピストン・ドロッパーには近隣更新が来ない
		cmd(server, "setblock %s redstone_block", budSource);
		cmd(server, "setblock %s redstone_block", dropperSource);
		TickView live = viewNow(server);
		print("live right after placing the QC sources", live);
		T.check("a pending view reads BUD live", live.live() && live.buds().size() == 2);
		BudEntry livePiston = bud(live, budPiston);
		BudEntry liveDropper = bud(live, dropper);
		T.check("the piston is BUD: powered (only through QC) but not extended",
				livePiston != null && livePiston.kind() == BudMath.POWERED_IDLE && livePiston.viaQc()
						&& livePiston.block() == pistonId);
		T.check("the dropper is BUD: powered (only through QC) but not triggered",
				liveDropper != null && liveDropper.kind() == BudMath.POWERED_IDLE && liveDropper.viaQc()
						&& liveDropper.block() == dropperId);

		GameTestSupport.stepOne(context, server);
		TickView started = viewNow(server);
		byTick.put(started.tick(), started);
		budStartTick = started.tick();
		print("BUD tick", started);
		T.check("after the tick the recorded view has both BUD devices", !started.live() && started.buds().equals(live.buds()));
		T.check("their state really did not change", server.computeOnServer(s ->
				!s.overworld().getBlockState(budPiston).getValue(PistonBaseBlock.EXTENDED)));

		GameTestSupport.stepOne(context, server);
		TickView still = viewNow(server);
		byTick.put(still.tick(), still);
		T.check("the BUD stays while nothing updates them", still.buds().equals(started.buds()));

		// 近隣更新（隣に石を置く）でピストンが動いて、BUD から外れる。ドロッパーはそのまま
		cmd(server, "setblock %s stone", budFix);
		GameTestSupport.stepOne(context, server);
		TickView fixed = viewNow(server);
		byTick.put(fixed.tick(), fixed);
		print("BUD resolved tick", fixed);
		T.check("the piston is no longer BUD after a neighbour update", bud(fixed, budPiston) == null);
		T.check("the dropper (never updated) is still BUD", bud(fixed, dropper) != null);
		T.check("the piston extended (block event queued by the edit, run in the tick)",
				server.computeOnServer(s -> s.overworld().getBlockState(budPiston).getValue(PistonBaseBlock.EXTENDED))
						&& find(fixed.events(), TickEvent.Kind.BLOCK_EVENT_RUN, budPiston) != null);
		T.check("the edit that updated it is in the same tick (stone placed)", find(fixed.events(), TickEvent.Kind.BLOCK, budFix) != null);
		T.check("the queue and the run keep their order", indexOf(fixed.events(), TickEvent.Kind.BLOCK_EVENT_QUEUED, budPiston)
				< indexOf(fixed.events(), TickEvent.Kind.BLOCK_EVENT_RUN, budPiston));

		budEndTick = fixed.tick();
	}

	private long budStartTick;
	private long budEndTick;

	// ---- ランダムティック ----

	private void randomTickStage(ClientGameTestContext context, TestServerContext server) {
		server.runCommand("gamerule random_tick_speed 3000");
		context.waitTicks(2);
		long wheat = BuiltInRegistries.BLOCK.getId(Blocks.WHEAT);
		long farmland = BuiltInRegistries.BLOCK.getId(Blocks.FARMLAND);
		boolean changedRt = false;
		boolean unchangedCounted = false;
		boolean tiedChild = false;
		long rtTick = -1;
		for (int i = 0; i < 12; i++) {
			GameTestSupport.stepOne(context, server);
			TickView view = viewNow(server);
			byTick.put(view.tick(), view);
			unchangedCounted |= view.randomUnchanged() > 0;
			for (TickEvent e : view.events()) {
				if (e.kind() == TickEvent.Kind.RANDOM_TICK && e.changed() && (e.a() == wheat || e.a() == farmland)) {
					changedRt = true;
					rtTick = view.tick();
					tiedChild |= hasChild(view.events(), e, TickEvent.Kind.BLOCK, BlockPos.of(e.pos()));
				}
			}
		}
		server.runCommand("gamerule random_tick_speed 0");
		context.waitTicks(2);
		randomTick = rtTick;
		T.check("a random tick that changed wheat/farmland is recorded with its position", changedRt);
		T.check("the block change is tied to the random tick that caused it", tiedChild);
		T.check("random ticks that changed nothing are only counted", unchangedCounted);
		T.log("random tick changed something at tick " + rtTick);
	}

	private long randomTick;

	// ---- vanilla の順 ----

	/** 記録したすべての tick で、予約 tick → ランダム tick → ブロックイベントの実行 の順に通し番号が増えている。 */
	private void vanillaOrderEverywhere() {
		int checked = 0;
		for (TickView view : byTick.values()) {
			List<TickEvent> events = view.events();
			int rank = -1;
			for (int i = 0; i < events.size(); i++) {
				TickEvent e = events.get(i);
				if (e.seq() != i) {
					throw new AssertionError("seq != index in tick " + view.tick() + " at " + i);
				}
				if (e.parent() >= 0 && e.parent() >= e.seq()) {
					throw new AssertionError("parent comes after the event in tick " + view.tick());
				}
				int r = switch (e.kind()) {
					case SCHEDULED_BLOCK, SCHEDULED_FLUID -> 0;
					case RANDOM_TICK -> 1;
					case BLOCK_EVENT_RUN -> 2;
					default -> -1;
				};
				if (r >= 0) {
					if (r < rank) {
						throw new AssertionError("phase order broken in tick " + view.tick() + " at #" + e.seq());
					}
					rank = r;
				}
				checked++;
			}
		}
		T.log("order checked on " + checked + " events in " + byTick.size() + " ticks");
	}

	// ---- 戻す・なぞる・シーク ----

	private void replayStage(ClientGameTestContext context, TestServerContext server) {
		long top = tick(server);
		T.check("at the tip", rewound(server) == 0 && top == tip(server));
		// 1 tick ずつ戻す: 各 tick で、最初に計算したときと同じ出来事が見える
		for (long t = top - 1; t >= baseTick; t--) {
			server.runCommand("treel back");
			context.waitTicks(3);
			T.verify("back -> tick " + t, tick(server) == t);
			T.assertSameQuiet("back: events of tick " + t, List.of(byTick.get(t)), List.of(viewNow(server)));
		}
		T.log("went back tick by tick from " + top + " to " + baseTick + ": the events of every tick equal the first computation");
		// 1 tick ずつなぞって進む（gameTime は動かない）
		long gt = gameTime(server);
		for (long t = baseTick + 1; t <= top; t++) {
			GameTestSupport.traceOne(context, server);
			T.verify("trace -> tick " + t, tick(server) == t);
			T.assertSameQuiet("trace: events of tick " + t, List.of(byTick.get(t)), List.of(viewNow(server)));
		}
		T.log("traced forward tick by tick from " + baseTick + " to " + top + ": the events of every tick equal the first computation");
		T.check("gameTime did not move while tracing", gameTime(server) == gt);
		// シーク
		for (long t : new long[] {budStartTick, randomTick, baseTick + 4, top}) {
			server.runCommand("treel seek " + t);
			context.waitTicks(3);
			T.assertSame("seek: events of tick " + t, List.of(byTick.get(t)), List.of(viewNow(server)));
		}
		// 一番古い記録の位置（記録が無いので今の世界から読む）でも予約・BUD が出る
		server.runCommand("treel seek " + (baseTick - 1000));
		context.waitTicks(3);
		TickView oldest = viewNow(server);
		T.check("at the oldest position the view is read live and has no events", oldest.live() && oldest.events().isEmpty());
		server.runCommand("treel seek " + top);
		context.waitTicks(3);
		T.check("back at the tip", tick(server) == top && rewound(server) == 0);
	}

	// ---- クライアントへ ----

	private void clientStage(ClientGameTestContext context, TestServerContext server) {
		// 計算した tick の終わりに、出来事が届いている
		context.waitTicks(15);
		TickView now = viewNow(server);
		TickEventsPayload expected = TickEventsPayload.of(now);
		TickEventsPayload got = clientEvents(context);
		T.check("the client has the events of the current tick", got != null && got.equals(expected));

		// カーソルを動かすと、動いた先の出来事が届く
		server.runCommand("treel seek " + budStartTick);
		context.waitTicks(5);
		TickEventsPayload atBud = clientEvents(context);
		T.check("after a seek the client has the events of that tick",
				atBud != null && atBud.equals(TickEventsPayload.of(byTick.get(budStartTick))));
		T.check("... including the BUD devices", atBud.buds().size() == 2);
		server.runCommand("treel seek " + tip(server));
		context.waitTicks(5);

		// トラックの点
		TrackPayload serverTrack = onRecorder(server, StepRecorder::trackMarks);
		TrackPayload clientTrack = context.computeOnClient(mc -> StepClientState.track());
		T.check("the client has the track marks", clientTrack != null && clientTrack.equals(serverTrack));
		T.log("track marks: " + serverTrack);
		T.check("the BUD start has the orange mark", (marks(serverTrack, budStartTick) & TrackMarks.BUD) != 0);
		T.check("the next tick of the same BUD is not a start", (marks(serverTrack, budStartTick + 1) & TrackMarks.BUD) == 0);
		T.check("a random tick change has the green mark", (marks(serverTrack, randomTick) & TrackMarks.RANDOM) != 0);
		T.check("a tick with block changes has the white mark", (marks(serverTrack, budEndTick) & TrackMarks.CHANGE) != 0);
		T.check("a quiet tick has no mark", marks(serverTrack, budStartTick + 1) == 0);
	}

	// ---- 分岐・メモリ・コマンド ----

	private void branchAndMemory(ClientGameTestContext context, TestServerContext server) {
		long top = tip(server);
		long[] both = server.computeOnServer(s -> new long[] {recorder().usedBytes(), recorder().estimateMemory().approxBytes()});
		T.log("used (incremental) = " + both[0] + ", estimate (recount) = " + both[1]);
		T.check("incremental byte total equals the recount (with events and BUD)", both[0] == both[1]);
		StepRecorder.MemoryReport report = server.computeOnServer(s -> recorder().estimateMemory());
		T.log("memory: frames=" + report.frames() + " events=" + report.eventEntries() + " bud=" + report.budEntries()
				+ " (events " + report.eventEntries() * 64 + " B, bud " + report.budEntries() * 48 + " B of " + report.approxBytes() + " B)");
		T.check("events are counted in the ledger", report.eventEntries() > 20);

		// /treel events（確認用）
		server.runCommand("treel seek " + (baseTick + 4));
		context.waitTicks(3);
		int lines = server.computeOnServer(s -> {
			try {
				// 実際に登録されている dispatcher は取れないので、同じ登録関数で作った dispatcher で実行する
				com.mojang.brigadier.CommandDispatcher<net.minecraft.commands.CommandSourceStack> dispatcher =
						new com.mojang.brigadier.CommandDispatcher<>();
				io.github.tep3idev.tickreel.StepCommand.register(dispatcher);
				return dispatcher.execute("treel events", s.createCommandSourceStack());
			} catch (com.mojang.brigadier.exceptions.CommandSyntaxException e) {
				throw new AssertionError("/treel events failed: " + e.getMessage());
			}
		});
		T.check("/treel events returned the number of events of the tick", lines == byTick.get(baseTick + 4).events().size());
		T.log("/treel events at tick " + (baseTick + 4) + " -> " + lines + " events");

		// 分岐: 未来の出来事も一緒に捨てる（帳簿が数え直しと一致し、バイト数が減る）
		server.runCommand("treel seek " + (top - 8));
		context.waitTicks(3);
		long beforeBranch = server.computeOnServer(s -> recorder().usedBytes());
		int framesBefore = server.computeOnServer(s -> recorder().recordedTicks());
		server.runCommand("treel branch");
		context.waitTicks(3);
		long[] after = server.computeOnServer(s -> new long[] {recorder().usedBytes(), recorder().estimateMemory().approxBytes()});
		int framesAfter = server.computeOnServer(s -> recorder().recordedTicks());
		T.log("branch: frames " + framesBefore + " -> " + framesAfter + ", bytes " + beforeBranch + " -> " + after[0]);
		T.check("branch dropped the future frames", framesAfter == framesBefore - 8);
		T.check("the byte ledger released the dropped events", after[0] < beforeBranch && after[0] == after[1]);
		T.check("the tip is the branch point and its events are the recorded ones",
				tip(server) == top - 8 && viewNow(server).equals(byTick.get(top - 8)));

		// 参考: 「いまの世界から予約・BUD を読む」（view の live）1 回の時間。frame を閉じるたびに BUD の走査が走るので、その目安
		// （停止中の編集を 1 つ積んで live にする。最後なので、積んだままでよい）
		server.runCommand("setblock " + origin.getX() + " " + (origin.getY() + 3) + " " + origin.getZ() + " stone");
		long micros = server.computeOnServer(s -> {
			ServerLevel level = s.overworld();
			recorder().view(level);
			long t0 = System.nanoTime();
			for (int i = 0; i < 200; i++) {
				recorder().view(level);
			}
			return (System.nanoTime() - t0) / 200 / 1000;
		});
		T.log("a live view (BUD scan + schedule snapshot of radius 4) takes about " + micros + " us in this small world");
	}

	// ---- helpers ----

	private TickView viewNow(TestServerContext server) {
		return server.computeOnServer(s -> recorder().view(s.overworld()));
	}

	private TickEventsPayload clientEvents(ClientGameTestContext context) {
		return context.computeOnClient(mc -> StepClientState.events());
	}

	private static TickEvent find(List<TickEvent> events, TickEvent.Kind kind, BlockPos pos) {
		for (TickEvent e : events) {
			if (e.kind() == kind && e.pos() == pos.asLong()) {
				return e;
			}
		}
		return null;
	}

	private static int indexOf(List<TickEvent> events, TickEvent.Kind kind, BlockPos pos) {
		for (int i = 0; i < events.size(); i++) {
			if (events.get(i).kind() == kind && events.get(i).pos() == pos.asLong()) {
				return i;
			}
		}
		return -1;
	}

	private static boolean hasChild(List<TickEvent> events, TickEvent parent, TickEvent.Kind kind, BlockPos pos) {
		for (TickEvent e : events) {
			if (e.kind() == kind && e.parent() == parent.seq() && e.pos() == pos.asLong()) {
				return true;
			}
		}
		return false;
	}

	/** e の原因をたどって ancestor に着くか（parent の連なり。通し番号は並びの位置と等しい）。 */
	private static boolean descendsFrom(List<TickEvent> events, TickEvent e, TickEvent ancestor) {
		int parent = e.parent();
		while (parent >= 0) {
			if (parent == ancestor.seq()) {
				return true;
			}
			parent = events.get(parent).parent();
		}
		return false;
	}

	private static ScheduledEntry schedule(TickView view, BlockPos pos) {
		for (ScheduledEntry e : view.schedules()) {
			if (e.pos() == pos.asLong()) {
				return e;
			}
		}
		return null;
	}

	private static BudEntry bud(TickView view, BlockPos pos) {
		for (BudEntry e : view.buds()) {
			if (e.pos() == pos.asLong()) {
				return e;
			}
		}
		return null;
	}

	private static int marks(TrackPayload track, long tick) {
		for (int i = 0; i < track.ticks().length; i++) {
			if (track.ticks()[i] == tick) {
				return track.marks()[i];
			}
		}
		return 0;
	}

	private static void cmd(TestServerContext server, String format, BlockPos pos) {
		server.runCommand(String.format(format, pos.getX() + " " + pos.getY() + " " + pos.getZ()));
	}

	private void print(String title, TickView view) {
		StringBuilder sb = new StringBuilder(title).append(": live=").append(view.live());
		for (TickEvent e : view.events()) {
			sb.append("\n    ").append(describe(e));
		}
		for (TickEvent e : view.pending()) {
			sb.append("\n    (pending) ").append(describe(e));
		}
		if (view.randomUnchanged() > 0) {
			sb.append("\n    random ticks without change: ").append(view.randomUnchanged());
		}
		for (ScheduledEntry e : view.schedules()) {
			sb.append("\n    scheduled in ").append(e.remaining()).append(" ").append(BlockPos.of(e.pos()).toShortString());
		}
		for (BudEntry e : view.buds()) {
			sb.append("\n    BUD kind ").append(e.kind()).append(e.viaQc() ? " (QC) " : " ").append(BlockPos.of(e.pos()).toShortString());
		}
		T.log(sb.toString());
	}

	private static String describe(TickEvent e) {
		return "#" + e.seq() + " " + e.kind() + " " + BlockPos.of(e.pos()).toShortString() + " a=" + e.a() + " b=" + e.b()
				+ (e.changed() ? " changed" : "") + (e.parent() >= 0 ? " <-#" + e.parent() : "");
	}

	/** 回路: レバー → 石 → リピーター 2 つ（南へ）→ 粘着ピストン（上向き）が石を押す。耕地 + 小麦。BUD の検証用の装置。 */
	private void build(TestServerContext server) {
		BlockPos base = server.computeOnServer(s -> s.getPlayerList().getPlayers().get(0).blockPosition());
		origin = new BlockPos(base.getX() + 4, base.getY(), base.getZ() + 4);
		int x = origin.getX();
		int y = origin.getY();
		int z = origin.getZ();
		lever = origin.above();
		rep1 = origin.offset(0, 0, 1);
		rep2 = origin.offset(0, 0, 2);
		piston = origin.offset(0, 0, 3);
		lamp = origin.offset(4, 0, 0);
		budPiston = origin.offset(5, 0, -2);
		budSource = budPiston.above().north();
		budFix = budPiston.west();
		dropper = origin.offset(8, 0, -2);
		dropperSource = dropper.above().north();
		blockedPiston = origin.offset(1, 0, -2);
		server.runCommand(String.format("fill %d %d %d %d %d %d stone", x - 3, y - 1, z - 3, x + 11, y - 1, z + 7));
		server.runCommand(String.format("fill %d %d %d %d %d %d air", x - 3, y, z - 3, x + 11, y + 6, z + 7));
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
		server.runCommand(String.format("fill %d %d %d %d %d %d farmland", x + 8, y - 1, z + 3, x + 10, y - 1, z + 6));
		server.runCommand(String.format("fill %d %d %d %d %d %d wheat[age=0]", x + 8, y, z + 3, x + 10, y, z + 6));
		server.runCommand(String.format("setblock %d %d %d water", x + 9, y - 1, z + 5));
		server.runCommand(String.format("setblock %d %d %d air", x + 9, y, z + 5));
		T.log("built the circuit at " + origin);
	}
}
