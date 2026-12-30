package io.github.tep3idev.tickreel.gametest;

import java.util.LinkedHashMap;
import java.util.Map;

import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeverBlock;

/**
 * デモと検証に使う、知られた装置の回路（ピストンドア）。gametest と README 用の撮影の両方から呼ぶ。
 * どれも「原点を渡して建てる」と、戸が閉じた状態（レバーは入）で返る。レバーを切ると開き、入れると閉じる。
 * 座標の説明はすべて原点からの相対（x = 東、y = 上、z = 南）。正面（見る側）は北（z が小さい側）。
 */
final class DemoCircuits {
	/**
	 * 建てた戸。
	 *
	 * @param doorway    戸の開口の各マスと、閉じたときにそこを埋めるブロック
	 * @param min        回路全体（床を含む）を囲む範囲の下の角。状態の写しに使う
	 * @param max        同じく上の角
	 * @param openTicks  レバーを切ってから開ききるまでの tick の上限
	 * @param closeTicks レバーを入れてから閉じきるまでの tick の上限
	 */
	record Door(BlockPos origin, BlockPos lever, Map<BlockPos, Block> doorway, BlockPos min, BlockPos max,
			int openTicks, int closeTicks) {
		boolean isOpen(ServerLevel level) {
			return doorway.keySet().stream().allMatch(p -> level.getBlockState(p).isAir());
		}

		boolean isClosed(ServerLevel level) {
			return doorway.entrySet().stream().allMatch(e -> level.getBlockState(e.getKey()).is(e.getValue()));
		}
	}

	private static final int DOOR_2X2_OPEN_TICKS = 6;
	private static final int DOOR_2X2_CLOSE_TICKS = 6;
	private static final int DOOR_3X3_OPEN_TICKS = 25;
	private static final int DOOR_3X3_CLOSE_TICKS = 16;

	private DemoCircuits() {
	}

	static void pullLever(TestServerContext server, Door door) {
		server.runOnServer(s -> {
			ServerLevel level = s.overworld();
			((LeverBlock) Blocks.LEVER).pull(level.getBlockState(door.lever()), level, door.lever(), null);
		});
	}

	/**
	 * 2x2 ピストンドア（粘着ピストン 4 個）。原点 = 開口の左下のマス（床の 1 つ上）。開口は x 0..1・y 0..1・z 0。
	 * 左右の外側（x = -2 と 3）の縦 2 個ずつの粘着ピストンが、戸を 1 マスずつ押し引きする。ピストンの後ろの石に載せた
	 * ワイヤーが上の段を直接、下の段を石ごしに通電する。配線は正面の床（z = -2）を通し、レバーはその手前（0, 0, -3）。
	 */
	static Door buildDoor2x2(ClientGameTestContext context, TestServerContext server, BlockPos origin) {
		Builder b = new Builder(server, origin);
		b.clear(-6, -5, 7, 3, 4);
		b.set(-3, 0, 0, "stone");
		b.set(4, 0, 0, "stone");
		for (int x = -4; x <= 5; x++) {
			b.set(x, 0, -2, "redstone_wire");
		}
		for (int x : new int[] {-4, 5}) {
			b.set(x, 0, -1, "redstone_wire");
			b.set(x, 0, 0, "redstone_wire");
		}
		b.set(-3, 1, 0, "redstone_wire");
		b.set(4, 1, 0, "redstone_wire");

		Map<BlockPos, Block> doorway = new LinkedHashMap<>();
		for (int y = 0; y <= 1; y++) {
			b.set(-2, y, 0, "sticky_piston[facing=east]");
			b.set(3, y, 0, "sticky_piston[facing=west]");
			b.set(-1, y, 0, "stone_bricks");
			b.set(2, y, 0, "stone_bricks");
			doorway.put(origin.offset(0, y, 0), Blocks.STONE_BRICKS);
			doorway.put(origin.offset(1, y, 0), Blocks.STONE_BRICKS);
		}
		Door door = new Door(origin, origin.offset(0, 0, -3), doorway, origin.offset(-5, -1, -4), origin.offset(6, 3, 2),
				DOOR_2X2_OPEN_TICKS, DOOR_2X2_CLOSE_TICKS);
		b.set(0, 0, -3, "lever[face=floor,facing=north,powered=false]");
		close(context, server, door);
		return door;
	}

	/**
	 * 3x3 ピストンドア（粘着ピストン 5 個）。原点 = 中央の列を下から押すピストンの位置（床の 1 つ上）。
	 * 開口は x -1..1・y 4..6・z 0。裏側（z = 1 より南）に仕組みがあり、地面には埋めない。
	 * <ul>
	 * <li>左右の列: 開口の 1 マス裏（z = 1）のスライム 3 個の柱を、横の粘着ピストン 1 個（(±3, 5, 1)）が出し入れし、
	 * 柱の手前の戸ブロック 3 個が一緒に動く</li>
	 * <li>上段の中央: 上の粘着ピストン (0, 8, 0)</li>
	 * <li>中央と下段の中央: 下からのダブルピストン（下 P2 = 原点、上 P1）。下段の戸ブロックはスライムで、上の戸ブロックを引ける</li>
	 * </ul>
	 * 順番（レッドストーン tick。レバーを切ってから）: 左右と上 1、P1 を引く 3、P2 を引く 5、P1 をもう一度伸ばして引く 7〜10。
	 * 閉じるときは左右と上 1、P2 を伸ばす 1、P1 を伸ばす 3。信号は裏の床の線（z = 8）から分ける。
	 */
	static Door buildDoor3x3(ClientGameTestContext context, TestServerContext server, BlockPos origin) {
		Builder b = new Builder(server, origin);
		b.clear(-6, -7, 12, 13, 11);
		wire3x3(b);
		context.waitTicks(40); // トーチとリピーターが落ち着いてから、動くものを置く

		Map<BlockPos, Block> doorway = new LinkedHashMap<>();
		for (int y = 4; y <= 6; y++) {
			for (int x = -1; x <= 1; x++) {
				doorway.put(origin.offset(x, y, 0), x == 0 && y == 4 ? Blocks.SLIME_BLOCK : Blocks.STONE_BRICKS);
			}
			// 左右の列（開いた形）
			for (int x : new int[] {-2, 2}) {
				b.set(x, y, 1, "slime_block");
				b.set(x, y, 0, "stone_bricks");
			}
		}
		b.set(-3, 5, 1, "sticky_piston[facing=east]");
		b.set(3, 5, 1, "sticky_piston[facing=west]");
		b.set(0, 8, 0, "sticky_piston[facing=down]");
		b.set(0, 7, 0, "stone_bricks");
		b.set(0, 0, 0, "sticky_piston[facing=up]");
		b.set(0, 1, 0, "sticky_piston[facing=up]");
		b.set(0, 2, 0, "slime_block");
		b.set(0, 3, 0, "stone_bricks");

		Door door = new Door(origin, origin.offset(2, 0, 9), doorway, origin.offset(-5, -1, -2), origin.offset(11, 10, 11),
				DOOR_3X3_OPEN_TICKS, DOOR_3X3_CLOSE_TICKS);
		b.set(2, 0, 9, "lever[face=floor,facing=north,powered=false]");
		close(context, server, door);
		return door;
	}

	/** 3x3 ドアの配線（支えの石・ワイヤー・リピーター・トーチ）。 */
	private static void wire3x3(Builder b) {
		// 床の元の線（レバーの信号）
		b.line(-2, 9, 8, 8);

		// P2（原点）: 南の面から 1 遅れ、西の面から 5 遅れ。2 つの入力の OR なので、伸びは 1、縮みは 5
		b.line(0, 0, 2, 7);
		b.repeater(0, 0, 1, "south", 1);
		b.repeater(-2, 0, 7, "south", 4);
		b.line(-2, -2, 0, 6);
		b.repeater(-1, 0, 0, "west", 1);

		// P1 の入力は (1, 2, 0) のワイヤー。下はガラス: 石だと P2 が QC で通電してしまう
		b.set(1, 1, 0, "glass");
		b.set(1, 2, 0, "redstone_wire");
		b.set(2, 1, 0, "stone");
		b.repeater(2, 2, 0, "east", 1);
		b.set(3, 1, 0, "stone");
		b.set(3, 2, 0, "redstone_wire");
		b.set(4, 0, 0, "stone");
		b.set(4, 1, 0, "redstone_wire");
		b.set(5, 0, 0, "redstone_wire");

		// P1 の本線（2 遅れ + 出力の 1）
		b.line(5, 5, 2, 7);
		b.repeater(5, 0, 1, "south", 2);

		// P1 の引き直しのパルス（立ち下がりの 4〜7 後だけ）: (7, 0, 1) の石を「4 遅れ」と「7 遅れの反転」で通電し、そのトーチを出力にする
		b.set(7, 0, 1, "stone");
		b.repeater(7, 0, 2, "south", 4);
		b.line(7, 7, 3, 7);
		b.set(9, 0, 2, "stone");
		b.repeater(9, 0, 3, "south", 4);
		b.line(9, 9, 4, 7);
		b.set(9, 0, 1, "redstone_wall_torch[facing=north]");
		b.repeater(8, 0, 1, "east", 2);
		b.set(7, 0, 0, "redstone_wall_torch[facing=north]");
		b.repeater(6, 0, 0, "east", 1);

		// 左右の列: 開口の後ろを横切らないように、両脇（x = ±3）の階段で元の線から高さ 5 へ上る
		for (int x : new int[] {-3, 3}) {
			b.set(x, 0, 8, "redstone_wire");
			for (int h = 1; h <= 5; h++) {
				b.set(x, h - 1, 8 - h, "stone");
				b.set(x, h, 8 - h, "redstone_wire");
			}
			b.set(x, 4, 2, "stone");
			b.repeater(x, 5, 2, "south", 1);
		}
		// 上のピストンへ: 東の階段の上から 3 段上り、開口より上（高さ 8）を中央へ渡る
		b.set(4, 5, 3, "stone");
		b.set(4, 6, 3, "redstone_wire");
		b.set(4, 6, 2, "stone");
		b.set(4, 7, 2, "redstone_wire");
		for (int x = 0; x <= 3; x++) {
			b.set(x, 7, 2, "stone");
			b.set(x, 8, 2, "redstone_wire");
		}
		b.set(0, 7, 1, "stone");
		b.repeater(0, 8, 1, "south", 1);
	}

	/** 開いた形で組んだあと、レバーを入れて戸を閉じる。 */
	private static void close(ClientGameTestContext context, TestServerContext server, Door door) {
		context.waitTicks(10);
		pullLever(server, door);
		context.waitTicks(door.closeTicks() + 20);
	}

	/** 原点からの相対で置く。 */
	private record Builder(TestServerContext server, BlockPos origin) {
		/** 床（y = -1）をコンクリートにして、その上を空にする。 */
		void clear(int x0, int z0, int x1, int z1, int height) {
			fill(x0, -1, z0, x1, -1, z1, "light_gray_concrete");
			fill(x0, 0, z0, x1, height, z1, "air");
		}

		void set(int x, int y, int z, String block) {
			BlockPos p = origin.offset(x, y, z);
			server.runCommand("setblock " + p.getX() + " " + p.getY() + " " + p.getZ() + " " + block);
		}

		/** 床のワイヤー。x0..x1・z0..z1 を埋める。 */
		void line(int x0, int x1, int z0, int z1) {
			for (int x = x0; x <= x1; x++) {
				for (int z = z0; z <= z1; z++) {
					set(x, 0, z, "redstone_wire");
				}
			}
		}

		/** リピーター。facing は入力の側、delay はレッドストーン tick。 */
		void repeater(int x, int y, int z, String facing, int delay) {
			set(x, y, z, "repeater[facing=" + facing + ",delay=" + delay + "]");
		}

		void fill(int x0, int y0, int z0, int x1, int y1, int z1, String block) {
			BlockPos a = origin.offset(x0, y0, z0);
			BlockPos b = origin.offset(x1, y1, z1);
			server.runCommand("fill " + a.getX() + " " + a.getY() + " " + a.getZ() + " "
					+ b.getX() + " " + b.getY() + " " + b.getZ() + " " + block);
		}
	}
}
