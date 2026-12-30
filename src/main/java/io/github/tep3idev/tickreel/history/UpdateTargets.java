package io.github.tep3idev.tickreel.history;

import net.minecraft.world.level.block.DiodeBlock;
import net.minecraft.world.level.block.ObserverBlock;
import net.minecraft.world.level.block.RedstoneTorchBlock;
import net.minecraft.world.level.block.state.BlockState;

/**
 * 近隣更新・形の更新（段 7）の届いた先が「注目するブロック」か。注目するブロックに届いた更新は、何も起きなくても位置つきで
 * 記録する（届いたのに動かなかった、を BUD の検証で見られるように）。それ以外のブロックに届いた更新は、何か起きた（子の出来事がある）
 * ものだけ位置つきで記録し、何も起きなかったものは数だけにする。空気への更新は数えもしない。
 *
 * 注目するブロック: 動力を受ける側のブロック（{@link PowerScan#isReceiver}: ピストン・ディスペンサー・ドロッパー・ランプ・ドア・
 * トラップドア・フェンスゲート・音符ブロック）、リピーター・コンパレーター、レッドストーントーチ、オブザーバー。
 * いずれも、更新を受けると予約 tick やブロックイベントを入れる（その予約はこの記録の出来事ではない）、または状態を変えるので、
 * 変化が見えなくても意味がある。
 */
final class UpdateTargets {
	private UpdateTargets() {
	}

	static boolean isReactive(BlockState state) {
		return PowerScan.isReceiver(state) || state.getBlock() instanceof DiodeBlock
				|| state.getBlock() instanceof RedstoneTorchBlock || state.getBlock() instanceof ObserverBlock;
	}
}
