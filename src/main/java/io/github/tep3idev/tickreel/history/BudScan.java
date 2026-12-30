package io.github.tep3idev.tickreel.history;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DispenserBlock;
import net.minecraft.world.level.block.piston.PistonBaseBlock;
import net.minecraft.world.level.block.piston.PistonStructureResolver;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;

import io.github.tep3idev.tickreel.mixin.PistonBaseBlockInvoker;

/**
 * 範囲内のピストン・ディスペンサー・ドロッパーで、「いま動力を受けていると判定されるか」と「今の状態」が食い違うもの
 * （BUD 状態）を調べる。判定の純粋な部分は {@link BudMath}。
 *
 * 範囲全体のブロックを毎 tick 全部見ると重いので、チャンクの区画（section）のパレットに該当のブロックが無い区画
 * （{@link LevelChunkSection#maybeHas}）は飛ばす。パレットが大きすぎる区画（256 種類を超える状態がある）は
 * 「あるかもしれない」と答えるので、そのときだけ 4096 マスを見る。
 */
final class BudScan {
	private static final Comparator<BudEntry> BY_POS = Comparator.comparingLong(BudEntry::pos);

	private BudScan() {
	}

	static boolean isCandidate(BlockState state) {
		return state.getBlock() instanceof PistonBaseBlock || state.getBlock() instanceof DispenserBlock;
	}

	/** chunks（範囲内のチャンク）にある BUD 状態の装置を、位置の順に返す。 */
	static List<BudEntry> scan(ServerLevel level, LongSet chunks) {
		List<BudEntry> out = new ArrayList<>();
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		for (long key : chunks) {
			LevelChunk chunk = level.getChunkSource().getChunkNow(ChunkPos.getX(key), ChunkPos.getZ(key));
			if (chunk == null) {
				continue;
			}
			LevelChunkSection[] sections = chunk.getSections();
			int minX = chunk.getPos().getMinBlockX();
			int minZ = chunk.getPos().getMinBlockZ();
			// 隣のチャンクが読み込まれていないと、動力の判定（隣のブロックを読む）がチャンクを読み込んでしまう。必要になったときだけ調べる
			Boolean neighborsLoaded = null;
			for (int i = 0; i < sections.length; i++) {
				LevelChunkSection section = sections[i];
				if (section.hasOnlyAir() || !section.maybeHas(BudScan::isCandidate)) {
					continue;
				}
				if (neighborsLoaded == null) {
					neighborsLoaded = neighborsLoaded(level, ChunkPos.getX(key), ChunkPos.getZ(key));
				}
				if (!neighborsLoaded) {
					break;
				}
				int minY = SectionPos.sectionToBlockCoord(chunk.getSectionYFromSectionIndex(i));
				for (int y = 0; y < 16; y++) {
					for (int z = 0; z < 16; z++) {
						for (int x = 0; x < 16; x++) {
							BlockState state = section.getBlockState(x, y, z);
							if (!isCandidate(state)) {
								continue;
							}
							pos.set(minX + x, minY + y, minZ + z);
							BudEntry entry = check(level, pos, state);
							if (entry != null) {
								out.add(entry);
							}
						}
					}
				}
			}
		}
		out.sort(BY_POS);
		return out.isEmpty() ? List.of() : out;
	}

	static boolean neighborsLoaded(ServerLevel level, int cx, int cz) {
		for (int dx = -1; dx <= 1; dx++) {
			for (int dz = -1; dz <= 1; dz++) {
				if (level.getChunkSource().getChunkNow(cx + dx, cz + dz) == null) {
					return false;
				}
			}
		}
		return true;
	}

	/** 1 つの装置を調べる。食い違っていなければ null。 */
	static BudEntry check(ServerLevel level, BlockPos at, BlockState state) {
		BlockPos pos = at.immutable();
		if (state.getBlock() instanceof PistonBaseBlock piston) {
			Direction facing = state.getValue(PistonBaseBlock.FACING);
			boolean extended = state.getValue(PistonBaseBlock.EXTENDED);
			boolean powered = ((PistonBaseBlockInvoker) piston).tickreel$getNeighborSignal(level, pos, facing);
			if (powered == extended) {
				return null;
			}
			boolean canAct = extended || new PistonStructureResolver(level, pos, facing, true).resolve();
			boolean inMotion = level.getBlockState(pos.relative(facing)).is(Blocks.MOVING_PISTON);
			int kind = BudMath.judge(powered, extended, canAct, inMotion);
			if (kind == BudMath.NONE) {
				return null;
			}
			boolean viaQc = BudMath.viaQc(powered, directPistonSignal(level, pos, facing));
			return new BudEntry(pos.asLong(), BuiltInRegistries.BLOCK.getId(state.getBlock()), kind, viaQc);
		}
		if (state.getBlock() instanceof DispenserBlock) {
			boolean direct = level.hasNeighborSignal(pos);
			boolean powered = direct || level.hasNeighborSignal(pos.above());
			boolean triggered = state.getValue(DispenserBlock.TRIGGERED);
			int kind = BudMath.judge(powered, triggered, true, false);
			if (kind == BudMath.NONE) {
				return null;
			}
			return new BudEntry(pos.asLong(), BuiltInRegistries.BLOCK.getId(state.getBlock()), kind,
					BudMath.viaQc(powered, direct));
		}
		return null;
	}

	/** ピストンが、真上のマスの隣（準接続）を使わずに、直接動力を受けているか。 */
	private static boolean directPistonSignal(ServerLevel level, BlockPos pos, Direction facing) {
		for (Direction direction : Direction.values()) {
			if (direction != facing && level.hasSignal(pos.relative(direction), direction)) {
				return true;
			}
		}
		return level.hasSignal(pos, Direction.DOWN);
	}
}
