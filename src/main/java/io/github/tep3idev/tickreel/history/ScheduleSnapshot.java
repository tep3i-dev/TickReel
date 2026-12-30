package io.github.tep3idev.tickreel.history;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.ticks.LevelChunkTicks;

/**
 * ある tick の終わりの、範囲内の予約された tick（ブロック・液体）の写し。
 * chunks は写したときに読み込まれていたチャンク（戻すときに消して書き直す範囲）。
 */
public record ScheduleSnapshot(long gameTime, long[] chunks, List<TickSnap<Block>> blocks, List<TickSnap<Fluid>> fluids) {
	private static final Comparator<TickSnap<?>> ORDER = Comparator.comparingLong(TickSnap::subTickOrder);

	/** 範囲内（chunkKeys）の予約を写す。 */
	public static ScheduleSnapshot take(ServerLevel level, LongSet chunkKeys, ScheduleSnapshot previous) {
		long[] loaded = new long[chunkKeys.size()];
		int count = 0;
		List<TickSnap<Block>> blocks = new ArrayList<>();
		List<TickSnap<Fluid>> fluids = new ArrayList<>();
		for (long key : chunkKeys) {
			LevelChunk chunk = level.getChunkSource().getChunkNow(ChunkPos.getX(key), ChunkPos.getZ(key));
			if (chunk == null) {
				continue;
			}
			loaded[count++] = key;
			if (chunk.getBlockTicks() instanceof LevelChunkTicks<Block> ticks) {
				ticks.getAll().forEach(t -> blocks.add(
						new TickSnap<>(t.type(), t.pos().immutable(), t.triggerTick(), t.priority(), t.subTickOrder())));
			}
			if (chunk.getFluidTicks() instanceof LevelChunkTicks<Fluid> ticks) {
				ticks.getAll().forEach(t -> fluids.add(
						new TickSnap<>(t.type(), t.pos().immutable(), t.triggerTick(), t.priority(), t.subTickOrder())));
			}
		}
		long[] chunks = Arrays.copyOf(loaded, count);
		Arrays.sort(chunks);
		blocks.sort(ORDER);
		fluids.sort(ORDER);
		long gameTime = level.getGameTime();
		// 前と中身が同じなら、リストを共有してメモリを節約する（何も予約が無い tick が大半）
		if (previous != null && Arrays.equals(previous.chunks, chunks)
				&& previous.blocks.equals(blocks) && previous.fluids.equals(fluids)) {
			return new ScheduleSnapshot(gameTime, previous.chunks, previous.blocks, previous.fluids);
		}
		return new ScheduleSnapshot(gameTime, chunks, blocks, fluids);
	}
}
