package io.github.tep3idev.tickreel.gametest;

import static io.github.tep3idev.tickreel.gametest.GameTestSupport.gameTime;
import static io.github.tep3idev.tickreel.gametest.GameTestSupport.onRecorder;
import static io.github.tep3idev.tickreel.gametest.GameTestSupport.recorder;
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
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RedstoneWireBlock;

import io.github.tep3idev.tickreel.EventText;
import io.github.tep3idev.tickreel.PowerPayload;
import io.github.tep3idev.tickreel.TickEventsPayload;
import io.github.tep3idev.tickreel.client.StepClientState;
import io.github.tep3idev.tickreel.history.PowerEntry;
import io.github.tep3idev.tickreel.history.PowerMath;
import io.github.tep3idev.tickreel.history.PowerView;
import io.github.tep3idev.tickreel.history.StepRecorder;
import io.github.tep3idev.tickreel.history.TickEvent;
import io.github.tep3idev.tickreel.history.TickView;

/**
 * 段 7 コミット 1: 近隣更新（NC）・形の更新（PP）の記録と、通電・方向のデータ（./gradlew runClientGameTest）。
 * 停止して 1 tick ずつ実際に計算し、毎 tick の出来事（{@link TickView}）と通電のデータ（{@link PowerView}）を取る。次を確かめる。
 * <ul>
 * <li>通電: ワイヤーの強さ（15・14・13・12）、リピーターの出力の向き、リピーターに強く動力を受けるブロック、トーチの上のブロック（強い）と横のブロック（弱い）</li>
 * <li>NC: 出所・届いた先・順番（vanilla の更新の順 西・東・下・上・北・南）。出所の変化の子になる。届いた先の変化はその NC の子</li>
 * <li>PP: 出所・届いた先。NC より後（Level#setBlock の順）。何も起きなかった NC・PP は数だけ（注目するブロックに届いたものは位置つき）。空気への更新は数えない</li>
 * <li>戻す・なぞる・シーク: 出来事も通電も最初に計算したときと同じ。復元の間は NC・PP を記録しない</li>
 * <li>クライアントへ届く。/treel events・/treel events updates が動く。バイト数の帳簿が数え直しと一致する。重さ</li>
 * </ul>
 * 結果は "[tickreel-updates]" で始まる行。失敗したら例外で止める。
 */
public class TickReelUpdatesTest implements FabricClientGameTest {
	private static final GameTestSupport T = new GameTestSupport("[tickreel-updates] ");

	private BlockPos origin;
	private BlockPos lever;
	private BlockPos[] wires = new BlockPos[4];
	private BlockPos repeater;
	private BlockPos repeaterOut;
	private BlockPos torch;
	private BlockPos torchAbove;
	private BlockPos torchSide;
	private BlockPos center;
	private BlockPos west;
	private BlockPos east;
	private BlockPos north;
	private BlockPos south;
	private BlockPos lonely;
	// 動力を受ける側のブロック（RECEIVER）
	private BlockPos torchLamp;
	private BlockPos torchTrapdoor;
	private BlockPos torchNote;
	private BlockPos battery;
	private BlockPos gate;
	private BlockPos doorLower;
	private BlockPos doorUpper;
	private BlockPos batteryLamp;
	private BlockPos batteryNote;
	private BlockPos idleLamp;

	private final Map<Long, TickView> viewByTick = new HashMap<>();
	private final Map<Long, PowerView> powerByTick = new HashMap<>();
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
			remember(server);

			powerBeforeAndAfter(context, server);
			neighborAndShapeUpdates(context, server);
			airIsNotCounted(context, server);
			receiversAreWatched(context, server);
			replayStage(context, server);
			clientAndCommands(context, server);
			weight(context, server);

			server.runCommand("gamerule random_tick_speed 3");
			T.log("ALL CHECKS PASSED");
		}
	}

	// ---- 通電・方向 ----

	private void powerBeforeAndAfter(ClientGameTestContext context, TestServerContext server) {
		PowerView off = powerNow(server);
		print("power, lever off", off);
		for (BlockPos wire : wires) {
			PowerEntry e = entry(off, wire, PowerMath.WIRE);
			T.check("wire " + wire.toShortString() + " is reported with strength 0 while the lever is off", e != null && e.level() == 0);
		}
		T.check("the lever is a source that is off", entry(off, lever, PowerMath.SOURCE) != null
				&& entry(off, lever, PowerMath.SOURCE).level() == 0);
		T.check("the repeater is a source that is off", entry(off, repeater, PowerMath.SOURCE) != null
				&& entry(off, repeater, PowerMath.SOURCE).level() == 0 && entry(off, repeater, PowerMath.SOURCE).dirs() == 0);
		T.check("nothing next to the quiet line is powered", entry(off, repeaterOut, PowerMath.STRONG) == null
				&& entry(off, repeaterOut, PowerMath.WEAK) == null);

		// 常時点いているトーチ: 真上のブロックは強く、横のブロックは弱く動力を受ける（付いている下のブロックは受けない）
		PowerEntry torchEntry = entry(off, torch, PowerMath.SOURCE);
		T.check("the torch is a source with strength 15", torchEntry != null && torchEntry.level() == 15);
		T.check("the torch does not output into the block it stands on",
				!PowerMath.hasDir(torchEntry.dirs(), 0) && PowerMath.hasDir(torchEntry.dirs(), 1)
						&& PowerMath.hasDir(torchEntry.dirs(), 5));
		PowerEntry above = entry(off, torchAbove, PowerMath.STRONG);
		T.check("the block above the torch is strongly powered (15)", above != null && above.level() == 15);
		PowerEntry side = entry(off, torchSide, PowerMath.WEAK);
		T.check("the block beside the torch is weakly powered (15)", side != null && side.level() == 15);
		T.check("the block beside the torch is not reported as strong", entry(off, torchSide, PowerMath.STRONG) == null);
		T.check("the floor under the torch is not reported", entry(off, torch.below(), PowerMath.STRONG) == null
				&& entry(off, torch.below(), PowerMath.WEAK) == null);
		T.check("entries are in position order", sortedByPosition(off));

		// 動力を受ける側のブロック（ランプ・トラップドア・音符ブロック・フェンスゲート・ドア）は RECEIVER。導体の強い / 弱いとは別の種類
		for (BlockPos receiver : new BlockPos[] {torchLamp, torchTrapdoor, torchNote, gate, doorLower, batteryLamp, batteryNote}) {
			PowerEntry r = entry(off, receiver, PowerMath.RECEIVER);
			T.check("receiver " + receiver.toShortString() + " is powered (15) as a receiver", r != null && r.level() == 15 && r.dirs() == 0);
			T.check("... and is not also reported as a strong / weak conductor", entry(off, receiver, PowerMath.STRONG) == null
					&& entry(off, receiver, PowerMath.WEAK) == null);
		}
		T.check("the receiver's block id is the registry id", entry(off, torchLamp, PowerMath.RECEIVER).block()
				== BuiltInRegistries.BLOCK.getId(Blocks.REDSTONE_LAMP)
				&& entry(off, doorLower, PowerMath.RECEIVER).block() == BuiltInRegistries.BLOCK.getId(Blocks.OAK_DOOR));
		T.check("the door's upper half has no signal next to it, so it is not reported", entry(off, doorUpper, PowerMath.RECEIVER) == null);
		T.check("a lamp that nothing powers is not reported", entry(off, idleLamp, PowerMath.RECEIVER) == null);
		T.check("a block that powers receivers (the redstone block) is not a receiver itself", entry(off, battery, PowerMath.RECEIVER) == null);
		// 動力を受けるブロックでも、受電を出す前の導体の判定（石）は今までどおり
		T.check("conductors beside the torch are unchanged (above strong, side weak)", entry(off, torchAbove, PowerMath.STRONG) != null
				&& entry(off, torchSide, PowerMath.WEAK) != null);

		// レバーを入れて、1 tick ずつ計算する
		cmd(server, "setblock %s lever[face=floor,facing=east,powered=true]", lever);
		TickView pending = viewNow(server);
		T.check("a pending edit is seen (live)", pending.live());
		PowerView live = powerNow(server);
		T.check("the power data follows the edit right away (wire 1 = 15)",
				entry(live, wires[0], PowerMath.WIRE) != null && entry(live, wires[0], PowerMath.WIRE).level() == 15);
		for (int i = 0; i < 6; i++) {
			GameTestSupport.stepOne(context, server);
			remember(server);
		}
		PowerView on = powerNow(server);
		print("power, lever on (6 ticks later)", on);
		int[] expected = {15, 14, 13, 12};
		for (int i = 0; i < wires.length; i++) {
			PowerEntry e = entry(on, wires[i], PowerMath.WIRE);
			BlockPos wire = wires[i];
			int fromWorld = server.computeOnServer(s -> s.overworld().getBlockState(wire).getValue(RedstoneWireBlock.POWER));
			T.check("wire " + (i + 1) + " has strength " + expected[i] + " (and the block state says so)",
					e != null && e.level() == expected[i] && fromWorld == expected[i]);
		}
		PowerEntry lev = entry(on, lever, PowerMath.SOURCE);
		T.check("the lever is a source with strength 15", lev != null && lev.level() == 15);
		PowerEntry rep = entry(on, repeater, PowerMath.SOURCE);
		T.check("the repeater is on with strength 15", rep != null && rep.level() == 15);
		T.check("the repeater outputs only toward the east (the side away from its input)",
				rep.dirs() == PowerMath.dirBit(5));
		PowerEntry out = entry(on, repeaterOut, PowerMath.STRONG);
		T.check("the block in front of the repeater is strongly powered (15)", out != null && out.level() == 15);
		T.check("... and not weakly", entry(on, repeaterOut, PowerMath.WEAK) == null);
		T.check("the block ids are registry ids", entry(on, wires[0], PowerMath.WIRE).block() == BuiltInRegistries.BLOCK.getId(Blocks.REDSTONE_WIRE)
				&& rep.block() == BuiltInRegistries.BLOCK.getId(Blocks.REPEATER));
		T.check("the tick of the power data is the cursor's tick", on.tick() == tick(server));
		T.check("total counts every entry (nothing was cut)", on.total() == on.entries().size());
	}

	// ---- 近隣更新・形の更新 ----

	private void neighborAndShapeUpdates(ClientGameTestContext context, TestServerContext server) {
		int air = BuiltInRegistries.BLOCK.getId(Blocks.AIR);
		int stone = BuiltInRegistries.BLOCK.getId(Blocks.STONE);
		// 4 方向に注目するブロック（ピストン・ドロッパー）がある場所へ、石を置く
		// Level#setBlock（フラグ 3）で置く。/setblock は更新の順（形の更新 → 近隣更新）と出所のブロック（置いた新しい石）が違う
		setBlock(server, center);
		TickView pending = viewNow(server);
		T.check("the pending edit has the block change and its neighbour updates", pending.pending().stream()
				.anyMatch(e -> e.kind() == TickEvent.Kind.NEIGHBOR_UPDATE));
		GameTestSupport.stepOne(context, server);
		TickView view = remember(server);
		print("tick " + view.tick() + " (stone placed between four watched blocks)", view);

		TickEvent change = find(view.events(), TickEvent.Kind.BLOCK, center);
		T.check("the stone placement is recorded as a block change", change != null);
		// 届いた先・出所・順番（vanilla の近隣更新の順: 西・東・下・上・北・南。空気の上は数えない）
		List<TickEvent> ncs = new ArrayList<>();
		for (TickEvent e : view.events()) {
			if (e.kind() == TickEvent.Kind.NEIGHBOR_UPDATE && EventText.originPos(e) == center.asLong()) {
				ncs.add(e);
			}
		}
		T.check("four neighbour updates from the stone reached the watched blocks (west, east, north, south)", ncs.size() == 4);
		T.check("order is west, east, north, south (UPDATE_ORDER)", ncs.get(0).pos() == west.asLong()
				&& ncs.get(1).pos() == east.asLong() && ncs.get(2).pos() == north.asLong() && ncs.get(3).pos() == south.asLong());
		T.check("seq increases in that order", ncs.get(0).seq() < ncs.get(1).seq() && ncs.get(1).seq() < ncs.get(2).seq()
				&& ncs.get(2).seq() < ncs.get(3).seq());
		boolean tied = true;
		boolean sourceIsOldBlock = true;
		for (TickEvent nc : ncs) {
			tied &= nc.parent() == change.seq() && nc.seq() > change.seq();
			// vanilla が渡す changedBlock は、置き換わる前のブロック（空気）
			sourceIsOldBlock &= nc.a() == air;
		}
		T.check("each is caused by the block change at its origin (and comes after it)", tied);
		T.check("the source block is the one vanilla passes (the old block: air)", sourceIsOldBlock);
		T.check("nothing happened at the watched blocks (recorded, not changed)", ncs.stream().noneMatch(TickEvent::changed));
		T.check("the floor stone under it also got an update, but nothing happened: counted only",
				find(view.events(), TickEvent.Kind.NEIGHBOR_UPDATE, center.below()) == null && view.neighborQuiet() >= 1);

		// 形の更新: 注目するブロックには届いたものが位置つきで残り、NC より後に出る
		List<TickEvent> pps = new ArrayList<>();
		for (TickEvent e : view.events()) {
			if (e.kind() == TickEvent.Kind.SHAPE_UPDATE && EventText.originPos(e) == center.asLong()) {
				pps.add(e);
			}
		}
		T.check("four shape updates from the stone reached the watched blocks", pps.size() == 4);
		T.check("shape update order is west, east, north, south", pps.get(0).pos() == west.asLong()
				&& pps.get(1).pos() == east.asLong() && pps.get(2).pos() == north.asLong() && pps.get(3).pos() == south.asLong());
		T.check("shape updates come after the neighbour updates (Level#setBlock's order)", pps.get(0).seq() > ncs.get(3).seq());
		T.check("the shape update's source block is the changed neighbour (stone)", pps.get(0).a() == stone);
		T.check("the quiet shape updates were counted", view.shapeQuiet() >= 1);
		T.check("origin offset points back at the stone", TickEvent.originDx(ncs.get(0).b()) == 1
				&& TickEvent.originDy(ncs.get(0).b()) == 0 && TickEvent.originDz(ncs.get(0).b()) == 0);

		// 連鎖: レバーの変化 → ワイヤー 1 への NC → ワイヤー 1 の変化 → ワイヤー 2 への NC …
		TickView leverTick = viewByTick.get(baseTick + 1);
		print("tick " + (baseTick + 1) + " (lever switched on)", leverTick);
		TickEvent leverChange = find(leverTick.events(), TickEvent.Kind.BLOCK, lever);
		T.check("the lever change is recorded in the first tick", leverChange != null);
		TickEvent toWire1 = null;
		for (TickEvent e : leverTick.events()) {
			if (e.kind() == TickEvent.Kind.NEIGHBOR_UPDATE && e.pos() == wires[0].asLong() && EventText.originPos(e) == lever.asLong()) {
				toWire1 = e;
				break;
			}
		}
		T.check("the lever's neighbour update reached wire 1 (origin = the lever)", toWire1 != null);
		T.check("... and is tied to the lever change", toWire1.parent() == leverChange.seq());
		T.check("... and it changed something (the wire's power)", toWire1.changed());
		TickEvent wire1Change = null;
		for (TickEvent e : leverTick.events()) {
			if (e.kind() == TickEvent.Kind.BLOCK && e.pos() == wires[0].asLong() && e.parent() == toWire1.seq()) {
				wire1Change = e;
				break;
			}
		}
		T.check("wire 1's own change is a child of the update that reached it", wire1Change != null);
		TickEvent toWire2 = null;
		for (TickEvent e : leverTick.events()) {
			if (e.kind() == TickEvent.Kind.NEIGHBOR_UPDATE && e.pos() == wires[1].asLong() && EventText.originPos(e) == wires[0].asLong()
					&& e.parent() == wire1Change.seq()) {
				toWire2 = e;
				break;
			}
		}
		T.check("wire 1's change sent an update to wire 2 (a chain of causes)", toWire2 != null && toWire2.seq() > wire1Change.seq());
		T.check("a lever change reached the next wire in the same tick", find(leverTick.events(), TickEvent.Kind.BLOCK, wires[1]) != null);

		// どの出来事でも、通し番号は並びの位置と等しく、原因は前にある
		int checked = 0;
		for (TickView v : viewByTick.values()) {
			for (int i = 0; i < v.events().size(); i++) {
				TickEvent e = v.events().get(i);
				T.verify("seq == index (tick " + v.tick() + ")", e.seq() == i);
				T.verify("parent comes before (tick " + v.tick() + ")", e.parent() < e.seq());
				checked++;
			}
		}
		T.log("seq/parent order checked on " + checked + " events in " + viewByTick.size() + " ticks");

		// 更新だけで frame ができた場合も、帳簿は数え直しと一致する
		long[] both = server.computeOnServer(s -> new long[] {recorder().usedBytes(), recorder().estimateMemory().approxBytes()});
		T.check("incremental byte total equals the recount (with updates)", both[0] == both[1]);
		T.log("updates recorded in the circuit ticks: NC " + count(viewByTick, TickEvent.Kind.NEIGHBOR_UPDATE) + ", PP "
				+ count(viewByTick, TickEvent.Kind.SHAPE_UPDATE) + "; counted-only NC " + quiet(viewByTick, true) + ", PP "
				+ quiet(viewByTick, false));
	}

	private void airIsNotCounted(ClientGameTestContext context, TestServerContext server) {
		setBlock(server, lonely);
		GameTestSupport.stepOne(context, server);
		TickView view = remember(server);
		T.check("a block placed in empty air: its updates go only to air, so nothing is counted or recorded",
				view.neighborQuiet() == 0 && view.shapeQuiet() == 0
						&& view.events().stream().noneMatch(e -> e.kind().isUpdate()));
		T.check("... but the change itself is recorded", find(view.events(), TickEvent.Kind.BLOCK, lonely) != null);
	}

	/** 注目するブロック（UpdateTargets）にランプ・ドア・トラップドア・フェンスゲート・音符ブロックが入っている: 届いたのに何も起きなくても位置つきで残る。 */
	private void receiversAreWatched(ClientGameTestContext context, TestServerContext server) {
		BlockPos[] targets = {idleLamp, gate, doorLower, torchTrapdoor, torchNote};
		BlockPos[] stones = {idleLamp.west(), gate.west(), doorLower.east(), torchTrapdoor.north(), torchNote.south()};
		for (BlockPos stone : stones) {
			setBlock(server, stone);
		}
		GameTestSupport.stepOne(context, server);
		TickView view = remember(server);
		print("tick " + view.tick() + " (stones placed beside a lamp, a gate, a door, a trapdoor and a note block)", view);
		for (int i = 0; i < targets.length; i++) {
			TickEvent reached = null;
			for (TickEvent e : view.events()) {
				if (e.kind() == TickEvent.Kind.NEIGHBOR_UPDATE && e.pos() == targets[i].asLong() && EventText.originPos(e) == stones[i].asLong()) {
					reached = e;
					break;
				}
			}
			T.check("the update from the stone reached " + targets[i].toShortString() + " and is recorded with its position", reached != null);
			T.check("... although nothing happened there (recorded, not changed)", !reached.changed());
		}
	}

	// ---- 戻す・なぞる・シーク ----

	private void replayStage(ClientGameTestContext context, TestServerContext server) {
		long top = tick(server);
		int frames = server.computeOnServer(s -> recorder().recordedTicks());
		for (long t = top - 1; t >= baseTick; t--) {
			server.runCommand("treel back");
			context.waitTicks(3);
			T.verify("back -> tick " + t, tick(server) == t);
			T.assertSameQuiet("back: events of tick " + t, List.of(viewByTick.get(t)), List.of(viewNow(server)));
			T.assertSameQuiet("back: power of tick " + t, List.of(powerByTick.get(t)), List.of(powerNow(server)));
		}
		T.log("went back tick by tick from " + top + " to " + baseTick + ": events and power of every tick equal the first computation");
		long gt = gameTime(server);
		for (long t = baseTick + 1; t <= top; t++) {
			GameTestSupport.traceOne(context, server);
			T.verify("trace -> tick " + t, tick(server) == t);
			T.assertSameQuiet("trace: events of tick " + t, List.of(viewByTick.get(t)), List.of(viewNow(server)));
			T.assertSameQuiet("trace: power of tick " + t, List.of(powerByTick.get(t)), List.of(powerNow(server)));
		}
		T.check("gameTime did not move while tracing", gameTime(server) == gt);
		T.check("restoring recorded nothing new (same number of frames, nothing pending)",
				server.computeOnServer(s -> recorder().recordedTicks()) == frames && viewNow(server).pending().isEmpty());
		for (long t : new long[] {baseTick + 1, baseTick + 3, top}) {
			server.runCommand("treel seek " + t);
			context.waitTicks(3);
			T.assertSame("seek: events of tick " + t, List.of(viewByTick.get(t)), List.of(viewNow(server)));
			T.assertSame("seek: power of tick " + t, List.of(powerByTick.get(t)), List.of(powerNow(server)));
		}
		server.runCommand("treel seek " + tip(server));
		context.waitTicks(5);
		T.check("back at the tip", tick(server) == top);
	}

	// ---- クライアント・コマンド ----

	private void clientAndCommands(ClientGameTestContext context, TestServerContext server) {
		context.waitTicks(10);
		PowerPayload expected = PowerPayload.of(powerNow(server));
		PowerPayload got = context.computeOnClient(mc -> StepClientState.power());
		T.check("the client has the power data of the current tick", got != null && got.equals(expected));
		TickEventsPayload events = context.computeOnClient(mc -> StepClientState.events());
		T.check("the client's events carry the counted-only updates", events != null && events.equals(TickEventsPayload.of(viewNow(server))));

		long second = baseTick + 1;
		server.runCommand("treel seek " + second);
		context.waitTicks(5);
		PowerPayload atSecond = context.computeOnClient(mc -> StepClientState.power());
		T.check("after a seek the client has the power data of that tick",
				atSecond != null && atSecond.equals(PowerPayload.of(powerByTick.get(second))));
		TickEventsPayload eventsAtSecond = context.computeOnClient(mc -> StepClientState.events());
		T.check("... and its events (with NC / PP)", eventsAtSecond != null && eventsAtSecond.equals(TickEventsPayload.of(viewByTick.get(second)))
				&& eventsAtSecond.events().stream().anyMatch(e -> e.kind() == TickEvent.Kind.NEIGHBOR_UPDATE));

		// /treel events・/treel events updates
		int updatesBefore = (int) viewByTick.get(second).events().stream().filter(e -> e.kind().isUpdate()).count();
		int[] results = server.computeOnServer(s -> {
			try {
				com.mojang.brigadier.CommandDispatcher<net.minecraft.commands.CommandSourceStack> dispatcher =
						new com.mojang.brigadier.CommandDispatcher<>();
				io.github.tep3idev.tickreel.StepCommand.register(dispatcher);
				return new int[] {dispatcher.execute("treel events", s.createCommandSourceStack()),
						dispatcher.execute("treel events updates", s.createCommandSourceStack())};
			} catch (com.mojang.brigadier.exceptions.CommandSyntaxException e) {
				throw new AssertionError("/treel events failed: " + e.getMessage());
			}
		});
		T.check("/treel events returned the number of events of the tick", results[0] == viewByTick.get(second).events().size());
		T.check("/treel events updates returned the number of recorded updates", results[1] == updatesBefore && updatesBefore > 0);
		// 並べる行: 何か起きた更新は並び、注目するだけで何も起きなかった更新は /treel events updates でだけ並ぶ
		List<net.minecraft.network.chat.Component> lines = EventText.lines(viewByTick.get(second));
		List<net.minecraft.network.chat.Component> all = EventText.updateLines(viewByTick.get(second));
		T.check("the updates list has a header, the recorded updates and a summary", all.size() == updatesBefore + 2);
		T.log("/treel events lines of one tick: " + lines.size() + "; /treel events updates: " + all.size());
		server.runCommand("treel seek " + tip(server));
		context.waitTicks(5);
	}

	// ---- 重さ ----

	private void weight(ClientGameTestContext context, TestServerContext server) {
		// 計算 1 回の時間（小さい世界）。停止中は、カーソルか編集が変わるたびに 1 回ずつ
		long micros = server.computeOnServer(s -> {
			recorder().powerView(s.overworld());
			long t0 = System.nanoTime();
			for (int i = 0; i < 200; i++) {
				recorder().powerView(s.overworld());
			}
			return (System.nanoTime() - t0) / 200 / 1000;
		});
		T.log("a power view (scan of signal sources, radius 4) takes about " + micros + " us in this small world");

		// 近隣更新 1 件ぶんの記録の呼び出し（enter + exit）の時間。vanilla が更新 1 件ごとに足す分
		long[] perCall = server.computeOnServer(s -> {
			net.minecraft.server.level.ServerLevel level = s.overworld();
			BlockPos solid = center.below();
			BlockPos airPos = center.above(5);
			long[] out = new long[3];
			int n = 200_000;
			for (int round = 0; round < 2; round++) {
				long t0 = System.nanoTime();
				for (int i = 0; i < n; i++) {
					StepRecorder.exitEvent(StepRecorder.enterNeighborUpdate(level, solid, Blocks.STONE, center));
				}
				out[0] = (System.nanoTime() - t0) / n;
				t0 = System.nanoTime();
				for (int i = 0; i < n; i++) {
					StepRecorder.exitEvent(StepRecorder.enterNeighborUpdate(level, airPos, Blocks.STONE, center));
				}
				out[1] = (System.nanoTime() - t0) / n;
				t0 = System.nanoTime();
				long sink = 0;
				for (int i = 0; i < n; i++) {
					sink += level.getBlockState(solid).hashCode();
				}
				out[2] = (System.nanoTime() - t0) / n + (sink == 42 ? 1 : 0);
			}
			return out;
		});
		T.log("one neighbour update hook (enter + exit): about " + perCall[0] + " ns when counted only, " + perCall[1]
				+ " ns when it goes to air (a getBlockState alone is about " + perCall[2] + " ns)");

		// 重い場面: 回路の多い区画。ワイヤーの格子（15 x 15 のうち半分がワイヤー）を 2 段、レバーとトーチをまぶす
		int x = origin.getX() - 3;
		int y = origin.getY() + 8;
		int z = origin.getZ() + 10;
		server.runCommand(String.format("fill %d %d %d %d %d %d stone", x, y - 1, z, x + 14, y - 1, z + 14));
		server.runCommand(String.format("fill %d %d %d %d %d %d stone", x, y + 2, z, x + 14, y + 2, z + 14));
		for (int dz = 0; dz < 15; dz += 2) {
			server.runCommand(String.format("fill %d %d %d %d %d %d redstone_wire", x, y, z + dz, x + 14, y, z + dz));
			server.runCommand(String.format("fill %d %d %d %d %d %d redstone_wire", x, y + 3, z + dz, x + 14, y + 3, z + dz));
		}
		server.runCommand(String.format("setblock %d %d %d redstone_torch", x, y, z + 1));
		server.runCommand(String.format("setblock %d %d %d redstone_block", x + 7, y, z + 1));
		context.waitTicks(3);
		PowerView heavy = powerNow(server);
		int wireCount = 0;
		for (PowerEntry e : heavy.entries()) {
			if (e.kind() == PowerMath.WIRE) {
				wireCount++;
			}
		}
		long heavyMicros = server.computeOnServer(s -> {
			recorder().powerView(s.overworld());
			long t0 = System.nanoTime();
			for (int i = 0; i < 100; i++) {
				recorder().powerView(s.overworld());
			}
			return (System.nanoTime() - t0) / 100 / 1000;
		});
		T.log("heavy scene: " + wireCount + " wires, " + heavy.total() + " entries; one power view takes about " + heavyMicros + " us");
		T.check("the heavy scene is cut at the limit and the total is kept", heavy.entries().size() <= PowerMath.MAX_ENTRIES
				&& heavy.total() >= heavy.entries().size());
	}

	// ---- helpers ----

	/** いまの出来事・通電を、その tick のものとして覚える。 */
	private TickView remember(TestServerContext server) {
		TickView view = viewNow(server);
		PowerView power = powerNow(server);
		viewByTick.put(view.tick(), view);
		powerByTick.put(power.tick(), power);
		return view;
	}

	private TickView viewNow(TestServerContext server) {
		return server.computeOnServer(s -> recorder().view(s.overworld()));
	}

	private PowerView powerNow(TestServerContext server) {
		return server.computeOnServer(s -> recorder().powerView(s.overworld()));
	}

	private static PowerEntry entry(PowerView view, BlockPos pos, int kind) {
		for (PowerEntry e : view.entries()) {
			if (e.pos() == pos.asLong() && e.kind() == kind) {
				return e;
			}
		}
		return null;
	}

	private static boolean sortedByPosition(PowerView view) {
		for (int i = 1; i < view.entries().size(); i++) {
			if (PowerMath.ORDER.compare(view.entries().get(i - 1), view.entries().get(i)) > 0) {
				return false;
			}
		}
		return true;
	}

	private static TickEvent find(List<TickEvent> events, TickEvent.Kind kind, BlockPos pos) {
		for (TickEvent e : events) {
			if (e.kind() == kind && e.pos() == pos.asLong()) {
				return e;
			}
		}
		return null;
	}

	private static int count(Map<Long, TickView> views, TickEvent.Kind kind) {
		int n = 0;
		for (TickView v : views.values()) {
			n += (int) v.events().stream().filter(e -> e.kind() == kind).count();
		}
		return n;
	}

	private static int quiet(Map<Long, TickView> views, boolean neighbor) {
		int n = 0;
		for (TickView v : views.values()) {
			n += neighbor ? v.neighborQuiet() : v.shapeQuiet();
		}
		return n;
	}

	private static void setBlock(TestServerContext server, BlockPos pos) {
		server.runOnServer(s -> s.overworld().setBlock(pos, Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL));
	}

	private static void cmd(TestServerContext server, String format, BlockPos pos) {
		server.runCommand(String.format(format, pos.getX() + " " + pos.getY() + " " + pos.getZ()));
	}

	private void print(String title, TickView view) {
		StringBuilder sb = new StringBuilder(title).append(": live=").append(view.live());
		for (TickEvent e : view.events()) {
			sb.append("\n    ").append(describe(e));
		}
		if (view.neighborQuiet() > 0 || view.shapeQuiet() > 0) {
			sb.append("\n    counted only: NC ").append(view.neighborQuiet()).append(", PP ").append(view.shapeQuiet());
		}
		T.log(sb.toString());
	}

	private void print(String title, PowerView view) {
		StringBuilder sb = new StringBuilder(title).append(": ").append(view.entries().size()).append(" entries (total ").append(view.total()).append(")");
		for (PowerEntry e : view.entries()) {
			sb.append("\n    ").append(BlockPos.of(e.pos()).toShortString()).append(" kind=").append(e.kind()).append(" level=")
					.append(e.level()).append(" dirs=").append(Integer.toBinaryString(e.dirs()))
					.append(" ").append(BuiltInRegistries.BLOCK.byId(e.block()).getName().getString());
		}
		T.log(sb.toString());
	}

	private static String describe(TickEvent e) {
		String origin = e.kind().isUpdate() ? (e.hasOrigin() ? " from " + BlockPos.of(EventText.originPos(e)).toShortString() : " from ?") : "";
		return "#" + e.seq() + " " + e.kind() + " " + BlockPos.of(e.pos()).toShortString() + origin + " a=" + e.a() + " b=" + e.b()
				+ (e.changed() ? " changed" : "") + (e.parent() >= 0 ? " <-#" + e.parent() : "");
	}

	/**
	 * 回路: レバー → ワイヤー 4 つ → リピーター → 石。常時点いているトーチ（真上と横に石）。ピストン・ドロッパーに囲まれた空き地（石を置く場所）。
	 * 何もない空中の 1 マス。
	 */
	private void build(TestServerContext server) {
		BlockPos base = server.computeOnServer(s -> s.getPlayerList().getPlayers().get(0).blockPosition());
		origin = new BlockPos(base.getX() + 4, base.getY(), base.getZ() + 4);
		int x = origin.getX();
		int y = origin.getY();
		int z = origin.getZ();
		lever = origin;
		for (int i = 0; i < wires.length; i++) {
			wires[i] = origin.offset(1 + i, 0, 0);
		}
		repeater = origin.offset(5, 0, 0);
		repeaterOut = origin.offset(6, 0, 0);
		torch = origin.offset(9, 0, 3);
		torchAbove = torch.above();
		torchSide = torch.east();
		center = origin.offset(3, 0, 5);
		west = center.west();
		east = center.east();
		north = center.north();
		south = center.south();
		lonely = origin.offset(12, 3, 6);
		server.runCommand(String.format("fill %d %d %d %d %d %d stone", x - 3, y - 1, z - 3, x + 14, y - 1, z + 8));
		server.runCommand(String.format("fill %d %d %d %d %d %d air", x - 3, y, z - 3, x + 14, y + 6, z + 8));
		server.runCommand(String.format("setblock %d %d %d lever[face=floor,facing=east,powered=false]", x, y, z));
		for (BlockPos wire : wires) {
			server.runCommand(String.format("setblock %d %d %d redstone_wire", wire.getX(), wire.getY(), wire.getZ()));
		}
		server.runCommand(String.format("setblock %d %d %d repeater[facing=west,delay=1]", repeater.getX(), repeater.getY(), repeater.getZ()));
		server.runCommand(String.format("setblock %d %d %d stone", repeaterOut.getX(), repeaterOut.getY(), repeaterOut.getZ()));
		server.runCommand(String.format("setblock %d %d %d stone", torchAbove.getX(), torchAbove.getY(), torchAbove.getZ()));
		server.runCommand(String.format("setblock %d %d %d stone", torchSide.getX(), torchSide.getY(), torchSide.getZ()));
		// 動力を受ける側のブロック: トーチの横（西・北・南）にランプ・トラップドア・音符ブロック、赤石ブロックの周りにフェンスゲート・ドア・ランプ・音符ブロック、
		// どこからも動力を受けないランプ
		torchLamp = torch.west();
		torchTrapdoor = torch.north();
		torchNote = torch.south();
		battery = origin.offset(11, 0, 7);
		gate = battery.west();
		doorLower = battery.east();
		doorUpper = doorLower.above();
		batteryLamp = battery.north();
		batteryNote = battery.south();
		idleLamp = origin.offset(14, 0, 6);
		server.runCommand(String.format("setblock %d %d %d redstone_lamp", torchLamp.getX(), torchLamp.getY(), torchLamp.getZ()));
		server.runCommand(String.format("setblock %d %d %d oak_trapdoor", torchTrapdoor.getX(), torchTrapdoor.getY(), torchTrapdoor.getZ()));
		server.runCommand(String.format("setblock %d %d %d note_block", torchNote.getX(), torchNote.getY(), torchNote.getZ()));
		server.runCommand(String.format("setblock %d %d %d oak_fence_gate", gate.getX(), gate.getY(), gate.getZ()));
		server.runCommand(String.format("setblock %d %d %d oak_door[half=lower,facing=north]", doorLower.getX(), doorLower.getY(), doorLower.getZ()));
		server.runCommand(String.format("setblock %d %d %d oak_door[half=upper,facing=north]", doorUpper.getX(), doorUpper.getY(), doorUpper.getZ()));
		server.runCommand(String.format("setblock %d %d %d redstone_lamp", batteryLamp.getX(), batteryLamp.getY(), batteryLamp.getZ()));
		server.runCommand(String.format("setblock %d %d %d note_block", batteryNote.getX(), batteryNote.getY(), batteryNote.getZ()));
		server.runCommand(String.format("setblock %d %d %d redstone_lamp", idleLamp.getX(), idleLamp.getY(), idleLamp.getZ()));
		// 動力を出すブロックは、受ける側を置いた後に置く（受ける側が近隣更新を受けて、ランプが点き・ドアが開くなど、状態がそろう）
		server.runCommand(String.format("setblock %d %d %d redstone_torch", torch.getX(), torch.getY(), torch.getZ()));
		server.runCommand(String.format("setblock %d %d %d redstone_block", battery.getX(), battery.getY(), battery.getZ()));
		server.runCommand(String.format("setblock %d %d %d piston[facing=up]", west.getX(), west.getY(), west.getZ()));
		server.runCommand(String.format("setblock %d %d %d dropper[facing=up]", east.getX(), east.getY(), east.getZ()));
		server.runCommand(String.format("setblock %d %d %d sticky_piston[facing=up]", north.getX(), north.getY(), north.getZ()));
		server.runCommand(String.format("setblock %d %d %d dropper[facing=up]", south.getX(), south.getY(), south.getZ()));
		T.log("built the circuit at " + origin + " (block " + Block.getId(Blocks.REDSTONE_WIRE.defaultBlockState()) + ")");
	}
}
