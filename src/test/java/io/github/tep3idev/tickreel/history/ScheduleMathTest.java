package io.github.tep3idev.tickreel.history;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class ScheduleMathTest {
	@Test
	void remainingIsRelativeToSnapshot() {
		assertEquals(4, ScheduleMath.remaining(104, 100));
		assertEquals(0, ScheduleMath.remaining(100, 100));
	}

	/** gameTime は戻さないので、記録時の残りを今の gameTime に足す。 */
	@Test
	void rebasePreservesRemainingTicks() {
		// 100 の時点で「あと 4 tick」だった予約 → 今が 130 なら 134
		assertEquals(134, ScheduleMath.rebase(104, 100, 130));
		// 順序は保たれる（残り 1 と残り 3 のまま）
		assertEquals(131, ScheduleMath.rebase(101, 100, 130));
		assertEquals(133, ScheduleMath.rebase(103, 100, 130));
	}

	@Test
	void rebaseToSameTimeIsIdentity() {
		assertEquals(104, ScheduleMath.rebase(104, 100, 100));
	}
}
