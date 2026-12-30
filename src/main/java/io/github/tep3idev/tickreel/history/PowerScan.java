package io.github.tep3idev.tickreel.history;

import java.util.ArrayList;
import java.util.List;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.NoteBlock;
import net.minecraft.world.level.block.RedstoneLampBlock;
import net.minecraft.world.level.block.RedstoneWireBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;

/**
 * 通電・方向の表示のためのデータ（段 7）。範囲内の信号源（{@link BlockState#isSignalSource}。ワイヤー・リピーター・コンパレーター・
 * トーチ・レバー・ボタン・レッドストーンブロックなど）の周りだけを、今の世界から読む。frame には持たない
 * （なぞる・戻す・シークのあと、世界はカーソルの tick の状態そのものなので、見るときに計算すれば足りる）。
 *
 * 範囲全体のブロックを毎回全部見ると重いので、チャンクの区画（section）のパレットに信号源が無い区画は
 * {@link LevelChunkSection#maybeHas} で飛ばす（BudScan と同じ）。隣のチャンクが読み込まれていない場所は、動力の判定が隣のブロックを
 * 読んでチャンクを読み込んでしまうので調べない。
 *
 * 出すもの（{@link PowerEntry}）: ワイヤーの強さ、ワイヤー以外の信号源の出力の強さと向き、そして信号源に隣り合う導体ブロックのうち
 * 動力を受けているもの（直接の動力を受けていれば「強い」、隣の信号だけなら「弱い」）。あわせて、動力を受ける側のブロック
 * （{@link #isReceiver}: ピストン・ディスペンサー・ドロッパー・ランプ・ドア・トラップドア・フェンスゲート・音符ブロック）が
 * 受電しているもの（vanilla の hasNeighborSignal）を {@link PowerMath#RECEIVER} で出す。
 */
final class PowerScan {
	private static final Direction[] DIRECTIONS = Direction.values();

	private PowerScan() {
	}

	/**
	 * 動力を受ける側のブロック（受電したかを {@link PowerMath#RECEIVER} で出す）。ピストン・ディスペンサー・ドロッパー
	 * （{@link BudScan#isCandidate}）・ランプ・ドア・トラップドア・フェンスゲート・音符ブロック。
	 */
	static boolean isReceiver(BlockState state) {
		Block block = state.getBlock();
		return BudScan.isCandidate(state) || block instanceof RedstoneLampBlock || block instanceof DoorBlock
				|| block instanceof TrapDoorBlock || block instanceof FenceGateBlock || block instanceof NoteBlock;
	}

	/** 区画のパレットに調べる対象（信号源・動力を受ける側のブロック）があるか。 */
	private static boolean isInteresting(BlockState state) {
		return state.isSignalSource() || isReceiver(state);
	}

	/** chunks（範囲内のチャンク）の信号源・動力を受けているブロックを、位置の順に返す（件数の上限は掛けない）。 */
	static List<PowerEntry> scan(ServerLevel level, LongSet chunks) {
		List<PowerEntry> out = new ArrayList<>();
		LongOpenHashSet examined = new LongOpenHashSet();
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		int[] signals = new int[DIRECTIONS.length];
		for (long key : chunks) {
			LevelChunk chunk = level.getChunkSource().getChunkNow(ChunkPos.getX(key), ChunkPos.getZ(key));
			if (chunk == null) {
				continue;
			}
			LevelChunkSection[] sections = chunk.getSections();
			int minX = chunk.getPos().getMinBlockX();
			int minZ = chunk.getPos().getMinBlockZ();
			Boolean neighborsLoaded = null;
			for (int i = 0; i < sections.length; i++) {
				LevelChunkSection section = sections[i];
				if (section.hasOnlyAir() || !section.maybeHas(PowerScan::isInteresting)) {
					continue;
				}
				if (neighborsLoaded == null) {
					neighborsLoaded = BudScan.neighborsLoaded(level, ChunkPos.getX(key), ChunkPos.getZ(key));
				}
				if (!neighborsLoaded) {
					break;
				}
				int minY = SectionPos.sectionToBlockCoord(chunk.getSectionYFromSectionIndex(i));
				for (int y = 0; y < 16; y++) {
					for (int z = 0; z < 16; z++) {
						for (int x = 0; x < 16; x++) {
							BlockState state = section.getBlockState(x, y, z);
							boolean receiver = isReceiver(state);
							if (!receiver && !state.isSignalSource()) {
								continue;
							}
							pos.set(minX + x, minY + y, minZ + z);
							if (receiver) {
								receiver(level, pos, state, out);
							} else {
								source(level, pos, state, signals, examined, out);
							}
						}
					}
				}
			}
		}
		out.sort(PowerMath.ORDER);
		return out;
	}

	/** 動力を受ける側のブロック。vanilla の hasNeighborSignal が true なら RECEIVER（level = 隣から受けている一番強い信号）。 */
	private static void receiver(ServerLevel level, BlockPos.MutableBlockPos pos, BlockState state, List<PowerEntry> out) {
		if (!level.hasNeighborSignal(pos)) {
			return;
		}
		out.add(new PowerEntry(pos.asLong(), BuiltInRegistries.BLOCK.getId(state.getBlock()), PowerMath.RECEIVER,
				Math.max(1, level.getBestNeighborSignal(pos)), 0));
	}

	private static void source(ServerLevel level, BlockPos.MutableBlockPos pos, BlockState state, int[] signals,
			LongOpenHashSet examined, List<PowerEntry> out) {
		int blockId = BuiltInRegistries.BLOCK.getId(state.getBlock());
		long key = pos.asLong();
		int powered;
		int dirs;
		if (state.is(Blocks.REDSTONE_WIRE)) {
			powered = state.getValue(RedstoneWireBlock.POWER);
			dirs = PowerMath.ALL_DIRS;
			out.add(new PowerEntry(key, blockId, PowerMath.WIRE, powered, 0));
		} else {
			for (int d = 0; d < signals.length; d++) {
				signals[d] = state.getSignal(level, pos, DIRECTIONS[d]);
			}
			powered = PowerMath.outputLevel(signals);
			dirs = PowerMath.outputDirs(signals);
			out.add(new PowerEntry(key, blockId, PowerMath.SOURCE, powered, dirs));
		}
		if (powered <= 0) {
			return;
		}
		BlockPos.MutableBlockPos neighbor = new BlockPos.MutableBlockPos();
		for (int j = 0; j < DIRECTIONS.length; j++) {
			if (!PowerMath.hasDir(dirs, j)) {
				continue;
			}
			neighbor.setWithOffset(pos, DIRECTIONS[j]);
			if (!examined.add(neighbor.asLong())) {
				continue;
			}
			BlockState neighborState = level.getBlockState(neighbor);
			// 動力を受ける側のブロック（ランプ・音符ブロックなど、導体でもあるもの）は RECEIVER として別に出す（二重に出さない）
			if (isReceiver(neighborState) || !neighborState.isRedstoneConductor(level, neighbor)) {
				continue;
			}
			int direct = level.getDirectSignalTo(neighbor);
			int best = level.getBestNeighborSignal(neighbor);
			int kind = PowerMath.poweredKind(direct, best);
			if (kind >= 0) {
				out.add(new PowerEntry(neighbor.asLong(), BuiltInRegistries.BLOCK.getId(neighborState.getBlock()), kind,
						PowerMath.poweredLevel(direct, best), 0));
			}
		}
	}
}
