package io.github.tep3idev.tickreel.gametest;

import java.util.ArrayList;
import java.util.List;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeverBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.piston.PistonMovingBlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * 戻す・なぞる・シーク・逆再生で動作中の tick に移ったとき、クライアントにも動いているピストン
 * （moving_piston の BE）があることの確認。回路はレバー → リピーターで少しずらした 2 台の粘着ピストン
 * （片方は石 1 個、片方はスライムで 3 個）。1 tick ずつ進めながらサーバー側の一覧を控え、各操作で移った先の
 * クライアント側の一覧と比べる。結果は "[tickreel-moving]" で始まる行。
 */
public class TickReelMovingPistonTest implements FabricClientGameTest {
	private static final String TAG = "[tickreel-moving] ";
	/** レバーを入れてから・切ってから進める tick 数 */
	private static final int HALF = 14;

	private final GameTestSupport T = new GameTestSupport(TAG);
	private BlockPos origin;
	/** expected[i] = 開始の tick + i のサーバー側の動作中ピストンの一覧 */
	private final List<List<String>> expected = new ArrayList<>();
	private long base;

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
			context.waitTicks(5);
			build(server);
			context.waitTicks(30);

			server.runCommand("treel freeze");
			context.waitTicks(10);
			base = GameTestSupport.tick(server);
			expected.add(serverPistons(server));

			record(context, server);
			int moving = (int) expected.stream().filter(list -> !list.isEmpty()).count();
			T.log("moving ticks: " + moving + " / " + expected.size() + ", max pistons "
					+ expected.stream().mapToInt(List::size).max().orElse(0));
			T.check("circuit has moving ticks", moving >= 6);
			T.check("circuit moves several blocks at once", expected.stream().anyMatch(list -> list.size() >= 4));

			back(context, server);
			trace(context, server);
			seek(context, server);
			reverse(context, server);
			screenshots(context, server);
			resume(context, server);
			branch(context, server);
			T.log("ALL CHECKS PASSED");
		}
	}

	private void build(TestServerContext server) {
		BlockPos player = server.computeOnServer(s -> s.getPlayerList().getPlayers().get(0).blockPosition());
		origin = player.offset(0, 0, 8);
		int x = origin.getX();
		int y = origin.getY();
		int z = origin.getZ();
		cmd(server, "fill %d %d %d %d %d %d light_gray_concrete", x - 4, y - 1, z - 6, x + 8, y - 1, z + 8);
		cmd(server, "fill %d %d %d %d %d %d air", x - 4, y, z - 6, x + 8, y + 5, z + 8);
		cmd(server, "setblock %d %d %d lever[face=floor,facing=east,powered=false]", x, y, z);
		// 東: 1 段のリピーター → 北向きの粘着ピストンが石を押し引きする
		cmd(server, "setblock %d %d %d repeater[facing=west,delay=1]", x + 1, y, z);
		cmd(server, "setblock %d %d %d sticky_piston[facing=north]", x + 2, y, z);
		cmd(server, "setblock %d %d %d stone", x + 2, y, z - 1);
		// 南: 2 段 + 1 段のリピーター → 東向きの粘着ピストンがスライムと付いたブロックを押し引きする。
		// 床はスライムに引きずられないように黒曜石にする
		cmd(server, "setblock %d %d %d repeater[facing=north,delay=2]", x, y, z + 1);
		cmd(server, "setblock %d %d %d repeater[facing=north,delay=1]", x, y, z + 2);
		cmd(server, "fill %d %d %d %d %d %d obsidian", x + 1, y - 1, z + 3, x + 2, y - 1, z + 4);
		cmd(server, "setblock %d %d %d sticky_piston[facing=east]", x, y, z + 3);
		cmd(server, "setblock %d %d %d slime_block", x + 1, y, z + 3);
		cmd(server, "setblock %d %d %d gold_block", x + 1, y + 1, z + 3);
		cmd(server, "setblock %d %d %d diamond_block", x + 1, y, z + 4);
		server.runCommand("gamemode spectator @p");
		cmd(server, "tp @p %d.5 %d %d.5 90 40", x + 6, y + 4, z + 1);
	}

	private static void cmd(TestServerContext server, String format, Object... args) {
		server.runCommand(String.format(format, args));
	}

	/** 停止したままレバーを入れて HALF tick、切って HALF tick 進め、各 tick の一覧を控える。 */
	private void record(ClientGameTestContext context, TestServerContext server) {
		for (int half = 0; half < 2; half++) {
			pullLever(server);
			context.waitTicks(3);
			for (int i = 0; i < HALF; i++) {
				GameTestSupport.stepOne(context, server);
				List<String> list = serverPistons(server);
				expected.add(list);
				// 比べる対象ではない。実際に進めた直後のクライアントの見え方を知るための記録
				List<String> client = clientPistons(context);
				if (!list.isEmpty() || !client.isEmpty()) {
					T.log("real step t+" + (expected.size() - 1) + " server=" + list + " client=" + client);
				}
			}
		}
	}

	private void pullLever(TestServerContext server) {
		server.runOnServer(s -> {
			ServerLevel level = s.overworld();
			((LeverBlock) Blocks.LEVER).pull(level.getBlockState(origin), level, origin, null);
		});
	}

	/** いまの tick のクライアントの一覧とブロックが、控え・サーバーと一致する。 */
	private void compare(ClientGameTestContext context, TestServerContext server, String label) {
		int index = (int) (GameTestSupport.tick(server) - base);
		T.assertSameQuiet(label + " t+" + index + " server pistons", expected.get(index), serverPistons(server));
		T.assertSameQuiet(label + " t+" + index + " client pistons", expected.get(index), clientPistons(context));
		T.assertSameQuiet(label + " t+" + index + " client blocks", serverBlocks(server), clientBlocks(context));
	}

	private void back(ClientGameTestContext context, TestServerContext server) {
		for (int i = expected.size() - 2; i >= 0; i--) {
			server.runCommand("treel back 1");
			context.waitTicks(3);
			T.verify("back reaches t+" + i, GameTestSupport.tick(server) == base + i);
			compare(context, server, "back");
		}
		T.log("OK   back one by one");
	}

	private void trace(ClientGameTestContext context, TestServerContext server) {
		for (int i = 1; i < expected.size(); i++) {
			GameTestSupport.traceOne(context, server);
			compare(context, server, "trace");
		}
		T.log("OK   trace one by one");
	}

	private void seek(ClientGameTestContext context, TestServerContext server) {
		List<Integer> order = new ArrayList<>();
		for (int i = 0; i < expected.size(); i++) {
			if (!expected.get(i).isEmpty()) {
				// 動作中の tick と、離れた位置の tick を交互にする（間を何 tick も飛ばす）
				order.add(i);
				order.add((i + HALF) % expected.size());
			}
		}
		order.add(0);
		for (int index : order) {
			server.runCommand("treel seek " + (base + index));
			context.waitTicks(3);
			compare(context, server, "seek");
		}
		server.runCommand("treel seek " + (base + expected.size() - 1));
		context.waitTicks(3);
		T.log("OK   seek " + order.size() + " jumps");
	}

	private void reverse(ClientGameTestContext context, TestServerContext server) {
		server.runCommand("treel speed 2");
		server.runCommand("treel reverse");
		long last = GameTestSupport.tick(server);
		int seen = 0;
		for (int i = 0; i < 1000 && last > base; i++) {
			context.waitTick();
			if (GameTestSupport.tick(server) != last) {
				context.waitTicks(2);
				last = GameTestSupport.tick(server);
				compare(context, server, "reverse");
				seen++;
			}
		}
		T.check("reverse play visited every tick", seen == expected.size() - 1);
		server.runCommand("treel speed 1");
	}

	/** 最初に 2 台とも動作中になる tick。 */
	private int busiest() {
		int best = 0;
		for (int i = 0; i < expected.size(); i++) {
			if (expected.get(i).size() > expected.get(best).size()) {
				best = i;
			}
		}
		return best;
	}

	/** 同じ tick を「戻って来た」「なぞって来た」「実際に進めた直後」で撮る。 */
	private void screenshots(ClientGameTestContext context, TestServerContext server) {
		int target = busiest();
		// HUD を隠して（F1）回路を大きく写す
		context.getInput().pressKey(InputConstants.KEY_F1);
		cmd(server, "tp @p %d.5 %d %d.5 100 42", origin.getX() + 4, origin.getY() + 2, origin.getZ() + 1);
		context.waitTicks(20);
		server.runCommand("treel seek " + (base + target + 1));
		context.waitTicks(3);
		server.runCommand("treel back 1");
		context.waitTicks(10);
		compare(context, server, "shot back");
		GameTestSupport.shot(context, "90_moving_back");
		server.runCommand("treel back 1");
		context.waitTicks(3);
		GameTestSupport.traceOne(context, server);
		context.waitTicks(7);
		compare(context, server, "shot trace");
		GameTestSupport.shot(context, "91_moving_trace");
		// 実際に進めた直後: 1 つ手前に戻して分岐し、tick を回して同じ位置へ
		server.runCommand("treel back 1");
		context.waitTicks(3);
		server.runCommand("treel branch");
		context.waitTicks(3);
		GameTestSupport.stepOne(context, server);
		context.waitTicks(7);
		T.assertSame("real step from a moving tick: server pistons", expected.get(target), serverPistons(server));
		T.log("real step client=" + clientPistons(context));
		GameTestSupport.shot(context, "92_moving_real");
		context.getInput().pressKey(InputConstants.KEY_F1);
		// 分岐で捨てた先を実際に計算し直す
		for (int i = target + 1; i < expected.size(); i++) {
			if (i == HALF + 1) {
				pullLever(server);
				context.waitTicks(3);
			}
			GameTestSupport.stepOne(context, server);
			T.assertSameQuiet("recomputed t+" + i, expected.get(i), serverPistons(server));
		}
		assertSettled(context, server, "stepped to the end from a moving tick");
	}

	/** 動作中の tick から再開する。 */
	private void resume(ClientGameTestContext context, TestServerContext server) {
		server.runCommand("treel seek " + (base + busiest()));
		context.waitTicks(3);
		compare(context, server, "before resume");
		server.runCommand("treel freeze");
		context.waitTicks(40);
		assertSettled(context, server, "resumed from a moving tick");
		server.runCommand("treel freeze");
		context.waitTicks(10);
	}

	/** 再開後の記録の中の動作中の tick へ戻り、分岐して 1 tick ずつ進める。 */
	private void branch(ClientGameTestContext context, TestServerContext server) {
		// レバーを切り替えて動かし始める
		pullLever(server);
		context.waitTicks(3);
		for (int i = 0; i < 4; i++) {
			GameTestSupport.stepOne(context, server);
		}
		int back = 0;
		while (serverPistons(server).isEmpty() && back < 4) {
			server.runCommand("treel back 1");
			context.waitTicks(3);
			back++;
		}
		T.check("branch starts at a moving tick", !serverPistons(server).isEmpty());
		T.assertSame("branch: client pistons", serverPistons(server), clientPistons(context));
		server.runCommand("treel branch");
		context.waitTicks(3);
		for (int i = 0; i < HALF; i++) {
			GameTestSupport.stepOne(context, server);
		}
		assertSettled(context, server, "branched from a moving tick");
	}

	private void assertSettled(ClientGameTestContext context, TestServerContext server, String label) {
		T.assertSame(label + ": server pistons", List.of(), serverPistons(server));
		T.assertSame(label + ": client pistons", List.of(), clientPistons(context));
		T.assertSame(label + ": blocks", serverBlocks(server), clientBlocks(context));
	}

	private List<String> serverPistons(TestServerContext server) {
		return server.computeOnServer(s -> pistons(s.overworld()));
	}

	private List<String> clientPistons(ClientGameTestContext context) {
		return context.computeOnClient(mc -> pistons(mc.level));
	}

	private List<String> serverBlocks(TestServerContext server) {
		return server.computeOnServer(s -> blocks(s.overworld()));
	}

	private List<String> clientBlocks(ClientGameTestContext context) {
		return context.computeOnClient(mc -> blocks(mc.level));
	}

	private Iterable<BlockPos> box() {
		return BlockPos.betweenClosed(origin.offset(-3, -1, -4), origin.offset(6, 3, 6));
	}

	/** 描画に使う progress（停止中は partialTick = 1 で、この値がそのまま出る）まで含めた一覧。 */
	private List<String> pistons(Level level) {
		List<String> list = new ArrayList<>();
		for (BlockPos pos : box()) {
			BlockEntity be = level.getBlockEntity(pos);
			if (be instanceof PistonMovingBlockEntity piston) {
				list.add(pos.toShortString() + " " + piston.getMovedState() + " " + piston.getDirection()
						+ " extending=" + piston.isExtending() + " source=" + piston.isSourcePiston()
						+ " progress=" + piston.getProgress(1.0F));
			}
		}
		return list;
	}

	private List<String> blocks(Level level) {
		List<String> list = new ArrayList<>();
		for (BlockPos pos : box()) {
			BlockState state = level.getBlockState(pos);
			if (!state.isAir()) {
				list.add(pos.toShortString() + " " + state);
			}
		}
		return list;
	}
}
