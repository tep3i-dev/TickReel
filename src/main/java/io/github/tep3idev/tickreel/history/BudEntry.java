package io.github.tep3idev.tickreel.history;

/**
 * BUD 状態の装置 1 つ（段 6）。pos = BlockPos#asLong、block = ブロックの registry id、
 * kind = {@link BudMath#POWERED_IDLE} / {@link BudMath#UNPOWERED_ACTIVE}、
 * viaQc = 動力を受けている判定が準接続（真上のマスの隣の動力）だけによる（直接の動力は無い）。
 */
public record BudEntry(long pos, int block, int kind, boolean viaQc) {
}
