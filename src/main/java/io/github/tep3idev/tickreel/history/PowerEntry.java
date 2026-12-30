package io.github.tep3idev.tickreel.history;

/**
 * 通電・方向の表示のための、1 つのブロックの「いまの信号」（段 7）。カーソルの位置の tick の世界から計算して、
 * クライアントへ送る（frame には持たない）。
 * <ul>
 * <li>pos = BlockPos#asLong、block = ブロックの registry id</li>
 * <li>kind = {@link PowerMath#WIRE}（レッドストーンワイヤー。level = 信号の強さ 0〜15）、{@link PowerMath#SOURCE}
 * （ワイヤー以外の信号源。リピーター・コンパレーター・トーチ・レバー・レッドストーンブロックなど。level = 出している強さ、dirs = 出している向き）、
 * {@link PowerMath#STRONG}（強く動力を受けているブロック。level = 受けている強さ）、{@link PowerMath#WEAK}（弱く動力を受けているブロック）、
 * {@link PowerMath#RECEIVER}（動力を受ける側のブロック。ピストン・ランプ・ドア・音符ブロックなどが受電しているとき。level = 受けている強さ）</li>
 * <li>dirs = 信号を出している向きのビット（{@link PowerMath#dirBit}。bit j は Direction.values()[j] の側のブロックへ出している）。SOURCE 以外は 0</li>
 * </ul>
 */
public record PowerEntry(long pos, int block, int kind, int level, int dirs) {
}
