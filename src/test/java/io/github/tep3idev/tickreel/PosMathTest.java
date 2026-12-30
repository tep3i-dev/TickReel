package io.github.tep3idev.tickreel;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

/** BlockPos#asLong と同じ詰め方（x 26 bit・z 26 bit・y 12 bit）で、位置を詰めて取り出し、隣を引ける。 */
class PosMathTest {
	@Test
	void packAndUnpackRoundTripIncludingNegatives() {
		int[][] samples = {{0, 0, 0}, {1, 2, 3}, {-1, -60, -1}, {12345, 319, -54321}, {-30000000, -64, 29999999}};
		for (int[] s : samples) {
			long pos = PosMath.pack(s[0], s[1], s[2]);
			assertEquals(s[0], PosMath.x(pos));
			assertEquals(s[1], PosMath.y(pos));
			assertEquals(s[2], PosMath.z(pos));
		}
	}

	@Test
	void layoutMatchesBlockPosAsLong() {
		// BlockPos#asLong(x, y, z) = (x & 0x3FFFFFF) << 38 | (z & 0x3FFFFFF) << 12 | (y & 0xFFF)
		assertEquals(((1L) << 38) | (3L << 12) | 2L, PosMath.pack(1, 2, 3));
		assertEquals(((0x3FFFFFFL) << 38) | (0x3FFFFFFL << 12) | 0xFFFL, PosMath.pack(-1, -1, -1));
	}

	@Test
	void neighborFollowsDirectionOrdinalOrder() {
		long pos = PosMath.pack(10, 64, -5);
		assertEquals(PosMath.pack(10, 63, -5), PosMath.neighbor(pos, 0));
		assertEquals(PosMath.pack(10, 65, -5), PosMath.neighbor(pos, 1));
		assertEquals(PosMath.pack(10, 64, -6), PosMath.neighbor(pos, 2));
		assertEquals(PosMath.pack(10, 64, -4), PosMath.neighbor(pos, 3));
		assertEquals(PosMath.pack(9, 64, -5), PosMath.neighbor(pos, 4));
		assertEquals(PosMath.pack(11, 64, -5), PosMath.neighbor(pos, 5));
	}
}
