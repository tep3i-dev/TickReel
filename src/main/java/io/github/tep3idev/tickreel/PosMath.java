package io.github.tep3idev.tickreel;

/**
 * ブロックの位置（{@code BlockPos#asLong} と同じ詰め方の long）の計算。Minecraft に依らない（JUnit で確かめるため。
 * 詰め方は x 26 bit・z 26 bit・y 12 bit で、BlockPos と一致する）。向きは Direction#ordinal の順
 * （0 DOWN・1 UP・2 NORTH・3 SOUTH・4 WEST・5 EAST）。
 */
public final class PosMath {
	private static final int[] DX = {0, 0, 0, 0, -1, 1};
	private static final int[] DY = {-1, 1, 0, 0, 0, 0};
	private static final int[] DZ = {0, 0, -1, 1, 0, 0};

	private PosMath() {
	}

	public static long pack(int x, int y, int z) {
		return ((long) (x & 0x3FFFFFF) << 38) | ((long) (z & 0x3FFFFFF) << 12) | (y & 0xFFFL);
	}

	public static int x(long pos) {
		return (int) (pos >> 38);
	}

	public static int y(long pos) {
		return (int) (pos << 52 >> 52);
	}

	public static int z(long pos) {
		return (int) (pos << 26 >> 38);
	}

	public static long offset(long pos, int dx, int dy, int dz) {
		return pack(x(pos) + dx, y(pos) + dy, z(pos) + dz);
	}

	/** 向き（Direction#ordinal）の方向の隣。 */
	public static long neighbor(long pos, int direction) {
		return offset(pos, DX[direction], DY[direction], DZ[direction]);
	}
}
