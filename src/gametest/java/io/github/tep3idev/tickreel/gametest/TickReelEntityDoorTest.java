package io.github.tep3idev.tickreel.gametest;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeverBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;

/**
 * エンティティとブロックが影響し合う回路を、TickReel で止める・進める・戻す・再開したときの事実を確かめる
 * （エンティティを使う 55 ブロックの 3x3 ピストンドアの代わり。ドア本体は再現できていないので、部品にあたる小さな回路で代用する）。
 *
 * <ul>
 * <li>火の玉: ピストンが静止したドラゴンの火の玉を木の感圧板へ押し、感圧板が別のピストンを動かす（ブロック→エンティティ→ブロック）
 * <li>トロッコ: 走るトロッコがディテクターレールを踏み、ピストンを動かす（エンティティ→ブロック）
 * </ul>
 *
 * 記録の対象はブロックと BE だけなので、戻してもエンティティは戻らず、過去の位置から再開すると元の歩みからずれる。
 * エンティティを記録するようになったら、この確認の「ずれる」側は書き直す。
 */
public class TickReelEntityDoorTest implements FabricClientGameTest {
	private static final String TAG = "[entity door] ";
	private static final int TICKS = 24;
	/** 開始の tick へ戻って同じ入力を入れ直したとき、トロッコの回路のブロックが元の歩みと最初にずれる tick。 */
	private static final int MINECART_DIVERGE = 1;

	private final GameTestSupport T = new GameTestSupport(TAG);
	private BlockPos origin;

	/** ある tick の、回路のブロックとエンティティ。 */
	private record Snap(List<String> blocks, List<String> entities) {
	}

	@Override
	public void runTest(ClientGameTestContext context) {
		try (TestSingleplayerContext world = context.worldBuilder().create()) {
			TestServerContext server = world.getServer();
			server.runCommand("difficulty peaceful");
			server.runCommand("gamerule advance_time false");
			server.runCommand("gamerule advance_weather false");
			server.runCommand("gamerule random_tick_speed 0");
			context.waitTicks(20);
			server.runOnServer(s -> s.getPlayerList()
					.op(new net.minecraft.server.players.NameAndId(s.getPlayerList().getPlayers().get(0).getGameProfile())));
			BlockPos player = server.computeOnServer(s -> s.getPlayerList().getPlayers().get(0).blockPosition());
			origin = player.offset(0, 3, 8);
			server.runCommand("gamemode spectator @p");
			cmd(server, "tp @p %d.5 %d %d.5 0 60", origin.getX() + 4, origin.getY() + 8, origin.getZ() - 4);
			context.waitTicks(10);

			for (String circuit : List.of("fireball", "minecart")) {
				run(context, server, circuit);
			}
			T.log("ALL CHECKS PASSED");
		}
	}

	private void run(ClientGameTestContext context, TestServerContext server, String circuit) {
		// 通常の速度
		build(context, server, circuit);
		List<Snap> normal = new ArrayList<>();
		normal.add(snap(server));
		start(server, circuit);
		for (int i = 0; i < TICKS; i++) {
			context.waitTick();
			normal.add(snap(server));
		}

		// 停止して 1 tick ずつ
		build(context, server, circuit);
		server.runCommand("treel freeze");
		context.waitTicks(10);
		long base = GameTestSupport.tick(server);
		List<Snap> stepped = new ArrayList<>();
		stepped.add(snap(server));
		start(server, circuit);
		Snap started = snap(server);
		context.waitTicks(30);
		T.check(circuit + ": entities stay while frozen", started.equals(snap(server)));
		for (int i = 0; i < TICKS; i++) {
			GameTestSupport.stepOne(context, server);
			stepped.add(snap(server));
		}
		for (int i = 0; i <= TICKS; i++) {
			T.log(circuit + " t+" + i + " " + stepped.get(i).entities() + " " + changed(stepped, i));
		}
		for (int i = 0; i <= TICKS; i++) {
			T.assertSameQuiet(circuit + " stepped vs normal blocks t+" + i, normal.get(i).blocks(), stepped.get(i).blocks());
			T.assertSameQuiet(circuit + " stepped vs normal entities t+" + i, normal.get(i).entities(), stepped.get(i).entities());
		}
		T.log("OK   " + circuit + ": stepping equals normal speed");
		T.check(circuit + ": the entity moved", !stepped.get(circuit.equals("minecart") ? 1 : 0).entities()
				.equals(stepped.get(TICKS).entities()));
		T.check(circuit + ": the circuit reacted to the entity", stepped.stream().anyMatch(snap -> snap.blocks().stream()
				.anyMatch(b -> b.contains("powered=true") && (b.contains("pressure_plate") || b.contains("detector_rail")))));

		// 戻す・なぞる: ブロックは控えのとおり、エンティティは最後の位置のまま
		List<String> latest = stepped.get(TICKS).entities();
		for (int i = TICKS - 1; i >= 0; i--) {
			server.runCommand("treel back 1");
			context.waitTicks(3);
			T.verify(circuit + " back reaches t+" + i, GameTestSupport.tick(server) == base + i);
			Snap now = snap(server);
			T.assertSameQuiet(circuit + " back blocks t+" + i, stepped.get(i).blocks(), now.blocks());
			T.assertSameQuiet(circuit + " back entities t+" + i, latest, now.entities());
		}
		T.log("OK   " + circuit + ": back restores blocks, entities stay at the latest position");
		for (int i = 1; i <= TICKS; i++) {
			GameTestSupport.traceOne(context, server);
			Snap now = snap(server);
			T.assertSameQuiet(circuit + " trace blocks t+" + i, stepped.get(i).blocks(), now.blocks());
			T.assertSameQuiet(circuit + " trace entities t+" + i, latest, now.entities());
		}
		T.log("OK   " + circuit + ": trace restores blocks only");

		// 開始の tick へ戻って分岐する。入力を入れずに進めても、残ったエンティティだけでセンサーが反応する
		// （火の玉は感圧板に居るまま。トロッコは速さも残っていて、先の 2 つ目のディテクターレールへ走り込む）
		branchFromStart(context, server, base);
		GameTestSupport.stepOne(context, server);
		GameTestSupport.stepOne(context, server);
		List<String> ghost = minus(snap(server).blocks(), stepped.get(0).blocks());
		T.log(circuit + ": without input, changed " + ghost);
		T.check(circuit + ": blocks move without input", !ghost.isEmpty());

		// もう一度開始の tick から、同じ入力を入れ直す
		branchFromStart(context, server, base);
		pullLever(server);
		context.waitTicks(3);
		int diverged = 0;
		for (int i = 1; i <= TICKS && diverged == 0; i++) {
			GameTestSupport.stepOne(context, server);
			Snap now = snap(server);
			if (!now.blocks().equals(stepped.get(i).blocks())) {
				diverged = i;
				T.log(circuit + " resumed t+" + i + " now only " + minus(now.blocks(), stepped.get(i).blocks()) + " original only "
						+ minus(stepped.get(i).blocks(), now.blocks()));
			}
		}
		T.log(circuit + ": resumed from t+0 with the same input, blocks diverge at t+" + diverged + " (0 = never)");
		// 火の玉は、行き先に先に居ても感圧板が同じ tick に入るので、ブロックだけはたまたま一致する。
		// トロッコは走り去った先に居るので、元の歩みには無いディテクターレールが最初の tick から反応する
		T.check(circuit + ": first divergence with the same input", diverged == (circuit.equals("fireball") ? 0 : MINECART_DIVERGE));
		server.runCommand("treel freeze");
		context.waitTicks(10);
	}

	private void branchFromStart(ClientGameTestContext context, TestServerContext server, long base) {
		server.runCommand("treel seek " + base);
		context.waitTicks(3);
		server.runCommand("treel branch");
		context.waitTicks(3);
	}

	private void build(ClientGameTestContext context, TestServerContext server, String circuit) {
		int x = origin.getX();
		int y = origin.getY();
		int z = origin.getZ();
		server.runCommand("kill @e[type=!player]");
		cmd(server, "fill %d %d %d %d %d %d air strict", x - 3, y - 1, z - 3, x + 14, y + 2, z + 3);
		cmd(server, "fill %d %d %d %d %d %d light_gray_concrete", x - 3, y - 2, z - 3, x + 14, y - 2, z + 3);
		// レバーはどちらの回路も origin（火の玉の回路ではピストンの入力。トロッコの回路では離れた所の見た目だけ）
		cmd(server, "setblock %d %d %d light_gray_concrete", x, y - 1, z);
		cmd(server, "setblock %d %d %d lever[face=floor,facing=east,powered=false]", x, y, z);
		if (circuit.equals("fireball")) {
			// 西から: レバー・ピストン→東・（火の玉）・ランプの上の木の感圧板。感圧板の南のピストンが金を押す
			cmd(server, "setblock %d %d %d piston[facing=east]", x + 1, y, z);
			cmd(server, "setblock %d %d %d redstone_lamp", x + 3, y - 1, z);
			cmd(server, "setblock %d %d %d oak_pressure_plate", x + 3, y, z);
			cmd(server, "setblock %d %d %d piston[facing=south]", x + 3, y, z + 1);
			cmd(server, "setblock %d %d %d gold_block", x + 3, y, z + 2);
			cmd(server, "summon dragon_fireball %d.5 %d %d.5", x + 2, y, z);
		} else {
			// レールの西端は壁。4 マス目と 8 マス目のディテクターレールの南のピストンが金を押す
			cmd(server, "fill %d %d %d %d %d %d light_gray_concrete", x, y - 1, z - 2, x + 12, y - 1, z - 2);
			cmd(server, "fill %d %d %d %d %d %d rail", x, y, z - 2, x + 11, y, z - 2);
			cmd(server, "setblock %d %d %d light_gray_concrete", x + 12, y, z - 2);
			for (int dx : new int[] {3, 7}) {
				cmd(server, "setblock %d %d %d detector_rail[shape=east_west]", x + dx, y, z - 2);
				cmd(server, "setblock %d %d %d piston[facing=north]", x + dx, y, z - 3);
				cmd(server, "setblock %d %d %d air", x + dx, y, z - 4);
			}
		}
		context.waitTicks(20);
	}

	/** 入力を入れる。トロッコは東向きの速さを持たせてここで生成する（停止中は生成しただけでは動かない）。 */
	private void start(TestServerContext server, String circuit) {
		pullLever(server);
		if (circuit.equals("minecart")) {
			cmd(server, "summon minecart %d.5 %d %d.5 {Motion:[0.4d,0d,0d]}", origin.getX(), origin.getY(), origin.getZ() - 2);
		}
	}

	private void pullLever(TestServerContext server) {
		server.runOnServer(s -> {
			ServerLevel level = s.overworld();
			((LeverBlock) Blocks.LEVER).pull(level.getBlockState(origin), level, origin, null);
		});
	}

	private Snap snap(TestServerContext server) {
		return server.computeOnServer(this::read);
	}

	private Snap read(MinecraftServer server) {
		ServerLevel level = server.overworld();
		List<String> blocks = new ArrayList<>();
		for (BlockPos pos : BlockPos.betweenClosed(origin.offset(-3, -1, -4), origin.offset(14, 2, 3))) {
			BlockState state = level.getBlockState(pos);
			if (!state.isAir()) {
				blocks.add(pos.subtract(origin).toShortString() + " " + state);
			}
		}
		List<String> entities = new ArrayList<>();
		AABB area = new AABB(origin).inflate(20);
		for (Entity entity : level.getEntities((Entity) null, area, e -> !(e instanceof net.minecraft.world.entity.player.Player))) {
			entities.add(String.format(Locale.ROOT, "%s %.3f %.3f %.3f", entity.typeHolder().getRegisteredName(),
					entity.getX() - origin.getX(), entity.getY() - origin.getY(), entity.getZ() - origin.getZ()));
		}
		entities.sort(null);
		return new Snap(blocks, entities);
	}

	private static List<String> changed(List<Snap> snaps, int i) {
		return i == 0 ? List.of() : minus(snaps.get(i).blocks(), snaps.get(i - 1).blocks());
	}

	private static List<String> minus(List<String> a, List<String> b) {
		List<String> list = new ArrayList<>(a);
		list.removeAll(b);
		return list;
	}

	private static void cmd(TestServerContext server, String format, Object... args) {
		server.runCommand(String.format(format, args));
	}
}
