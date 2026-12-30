package io.github.tep3idev.tickreel.gametest;

import java.util.LinkedHashMap;
import java.util.Map;

import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.block.Block;

/**
 * 解説の題材にする、レッドストーン界隈で知られた回路。配置は図を読んで自分のコードで組んでいる（図や画像は使わない）。
 * 座標の説明は原点からの相対（x = 東、y = 上、z = 南）。
 */
final class StudyCircuits {
	/** 閉じたとき、開口の各マスに来る戸のブロックの色（上の段から、列 2..4）。色で 9 個を追えるようにしてある。 */
	private static final String[][] CLOSED = {
		{"yellow_concrete", "red_concrete", "orange_concrete"},
		{"lime_concrete", "magenta_concrete", "green_concrete"},
		{"cyan_concrete", "purple_concrete", "blue_concrete"},
	};
	/** レバーを切ってから開ききる（9 マスが空いて動きも終わる）までの tick の上限。実測は 44。 */
	private static final int OPEN_TICKS = 46;
	/** レバーを入れてから閉じきるまでの tick の上限。実測は 40。 */
	private static final int CLOSE_TICKS = 42;

	private StudyCircuits() {
	}

	/**
	 * SacredRedstone の 7x8x1（56 ブロック）の 3x3 ピストンドア（Java 版専用）。
	 * 原作者: SacredRedstone。原作: https://www.youtube.com/watch?v=rH34dMlb1Q8
	 * 原点 = 南（裏）から見て左下のマス（床の 1 つ上）。x が列 0..6、y が高さ 0..7、奥行きは z = 0 の 1 マス。
	 * 開口は x 2..4・y 2..4。戻り値は戸が閉じた状態（レバーは入）。レバーを切ると開き、入れると閉じる。
	 */
	static DemoCircuits.Door buildSacred3x3(ClientGameTestContext context, TestServerContext server, BlockPos origin) {
		// 高さ 7 から 0 の順。1 マスずつ、開いた静止状態を置く。null は空気
		String o = null;
		String[][] rows = {
			{"repeater[facing=east,delay=1]", "repeater[facing=east,delay=2]", "observer[facing=east]",
					"sticky_piston[facing=down]", "iron_block", "redstone_wire[east=side,west=side]", "comparator[facing=west]"},
			{"observer[facing=up]", "stone", "repeater[facing=west,delay=2]", "sticky_piston[facing=down]",
					"sticky_piston[facing=down]", "observer[facing=down]", "observer[facing=up]"},
			{"stone", "observer[facing=down]", "white_glazed_terracotta", "red_concrete", "orange_concrete",
					"repeater[facing=east,delay=4]", "dropper[facing=north]"},
			{"sticky_piston[facing=east]", "yellow_concrete", o, o, o, "white_glazed_terracotta", "observer[facing=up]"},
			{"sticky_piston[facing=east]", "lime_concrete", o, o, o, "green_concrete", "sticky_piston[facing=west]"},
			{"sticky_piston[facing=east]", "cyan_concrete", o, o, o, "blue_concrete", "sticky_piston[facing=west]"},
			{"observer[facing=down]", "sticky_piston[facing=east]", "purple_concrete", "magenta_concrete",
					"white_glazed_terracotta", "obsidian", "observer[facing=up]"},
			{"redstone_lamp", "stone", "observer[facing=east]", "sticky_piston[facing=up]", "observer[facing=east]",
					"observer[facing=east]", "redstone_lamp"},
		};
		set(server, origin, -4, -1, -4, 10, -1, 4, "light_gray_concrete");
		set(server, origin, -4, 0, -4, 10, 9, 4, "air");
		for (int r = 0; r < rows.length; r++) {
			for (int x = 0; x < rows[r].length; x++) {
				if (rows[r][x] != null) {
					// strict: 形の更新・近隣更新を出さずに置く（観察者が置いた直後に暴発しない）
					place(server, origin.offset(x, 7 - r, 0), rows[r][x] + " strict");
				}
			}
		}
		BlockPos lever = origin.offset(4, 7, -1);
		place(server, lever, "lever[face=wall,facing=north,powered=false] strict");

		Map<BlockPos, Block> doorway = new LinkedHashMap<>();
		for (int y = 2; y <= 4; y++) {
			for (int x = 2; x <= 4; x++) {
				doorway.put(origin.offset(x, y, 0),
						BuiltInRegistries.BLOCK.getValue(Identifier.withDefaultNamespace(CLOSED[4 - y][x - 2])));
			}
		}
		DemoCircuits.Door door = new DemoCircuits.Door(origin, lever, doorway, origin.offset(-2, -1, -2), origin.offset(8, 9, 2),
				OPEN_TICKS, CLOSE_TICKS);
		// 開いた形で組んだあと、レバーを入れて戸を閉じる
		context.waitTicks(10);
		DemoCircuits.pullLever(server, door);
		context.waitTicks(CLOSE_TICKS + 20);
		return door;
	}

	private static void place(TestServerContext server, BlockPos p, String block) {
		server.runCommand("setblock " + p.getX() + " " + p.getY() + " " + p.getZ() + " " + block);
	}

	private static void set(TestServerContext server, BlockPos origin, int x0, int y0, int z0, int x1, int y1, int z1,
			String block) {
		BlockPos a = origin.offset(x0, y0, z0);
		BlockPos b = origin.offset(x1, y1, z1);
		server.runCommand("fill " + a.getX() + " " + a.getY() + " " + a.getZ() + " "
				+ b.getX() + " " + b.getY() + " " + b.getZ() + " " + block);
	}
}
