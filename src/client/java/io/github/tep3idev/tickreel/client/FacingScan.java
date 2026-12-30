package io.github.tep3idev.tickreel.client;

import java.util.ArrayList;
import java.util.List;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientChunkEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ComparatorBlock;
import net.minecraft.world.level.block.CrafterBlock;
import net.minecraft.world.level.block.DispenserBlock;
import net.minecraft.world.level.block.DropperBlock;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.world.level.block.ObserverBlock;
import net.minecraft.world.level.block.RepeaterBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.piston.PistonBaseBlock;
import net.minecraft.world.level.block.piston.PistonMovingBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;

import io.github.tep3idev.tickreel.ClientBlockChanges;
import io.github.tep3idev.tickreel.FacingMarks;

/**
 * 「向き」の表示の対象の装置を、クライアントの世界から探す（向きはブロックの状態で分かるので、サーバーからは送らない）。
 * <p>
 * 毎フレームは走査しない: 見つけた位置を持っておき、世界・tick・ブロック（{@link ClientBlockChanges}）・範囲・プレイヤーとカメラの
 * チャンクのどれかが変わったときだけ調べ直す。区画のパレットに対象が無い区画は {@link LevelChunkSection#maybeHas} で飛ばす。
 * 向きと遅延は持たず、描くときに今のブロックの状態から読む（{@link #markAt}）。
 */
final class FacingScan {
	private record Key(ClientLevel level, long tick, long changes, int radius, ChunkPos player, ChunkPos camera) {
	}

	private static Key cachedKey;
	private static List<Long> cached = List.of();

	private FacingScan() {
	}

	static void register() {
		ClientChunkEvents.CHUNK_LOAD.register((level, chunk) -> ClientBlockChanges.mark());
		// 世界を抜けたあとに、前の世界を持ち続けない
		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
			cachedKey = null;
			cached = List.of();
		});
	}

	/**
	 * プレイヤーの周り radius チャンク（記録の範囲と同じ）のうち、カメラから reach ブロック以内に掛かるチャンクの装置の位置
	 * （{@code BlockPos#asLong}。動いているブロックの位置も含む）。
	 */
	static List<Long> positions(ClientLevel level, ChunkPos player, ChunkPos camera, int radius, int reach, long tick) {
		Key key = new Key(level, tick, ClientBlockChanges.count(), radius, player, camera);
		if (!key.equals(cachedKey)) {
			cached = scan(level, player, camera, radius, SectionPos.blockToSectionCoord(reach) + 1);
			cachedKey = key;
		}
		return cached;
	}

	/** その位置の装置の向きと遅延。対象でなくなっていれば null。 */
	static FacingMarks.Mark markAt(ClientLevel level, BlockPos pos) {
		BlockState state = level.getBlockState(pos);
		if (state.is(Blocks.MOVING_PISTON)) {
			// 動いている途中の装置（飛行機械のオブザーバー・引っ込む途中のピストン）は、行き先の位置に出す
			BlockEntity be = level.getBlockEntity(pos);
			if (!(be instanceof PistonMovingBlockEntity moving)) {
				return null;
			}
			state = moving.getMovedState();
		}
		FacingMarks.Device device = deviceOf(state);
		if (device == null) {
			return null;
		}
		int setting = device == FacingMarks.Device.REPEATER ? state.getValue(BlockStateProperties.DELAY) : 0;
		return FacingMarks.of(device, facingOf(state, device), setting);
	}

	private static List<Long> scan(ClientLevel level, ChunkPos player, ChunkPos camera, int radius, int chunkReach) {
		List<Long> out = new ArrayList<>();
		for (int cx = camera.x() - chunkReach; cx <= camera.x() + chunkReach; cx++) {
			for (int cz = camera.z() - chunkReach; cz <= camera.z() + chunkReach; cz++) {
				if (Math.abs(cx - player.x()) > radius || Math.abs(cz - player.z()) > radius) {
					continue;
				}
				LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
				if (chunk != null) {
					scanChunk(chunk, out);
				}
			}
		}
		return out;
	}

	private static void scanChunk(LevelChunk chunk, List<Long> out) {
		LevelChunkSection[] sections = chunk.getSections();
		int minX = chunk.getPos().getMinBlockX();
		int minZ = chunk.getPos().getMinBlockZ();
		for (int i = 0; i < sections.length; i++) {
			LevelChunkSection section = sections[i];
			if (section.hasOnlyAir() || !section.maybeHas(FacingScan::isCandidate)) {
				continue;
			}
			int minY = SectionPos.sectionToBlockCoord(chunk.getSectionYFromSectionIndex(i));
			for (int y = 0; y < 16; y++) {
				for (int z = 0; z < 16; z++) {
					for (int x = 0; x < 16; x++) {
						if (isCandidate(section.getBlockState(x, y, z))) {
							out.add(BlockPos.asLong(minX + x, minY + y, minZ + z));
						}
					}
				}
			}
		}
	}

	private static boolean isCandidate(BlockState state) {
		return deviceOf(state) != null || state.is(Blocks.MOVING_PISTON);
	}

	private static FacingMarks.Device deviceOf(BlockState state) {
		return switch (state.getBlock()) {
			case RepeaterBlock b -> FacingMarks.Device.REPEATER;
			case ComparatorBlock b -> FacingMarks.Device.COMPARATOR;
			case ObserverBlock b -> FacingMarks.Device.OBSERVER;
			case PistonBaseBlock b -> FacingMarks.Device.PISTON;
			// ドロッパーはディスペンサーの下位のクラスなので先に
			case DropperBlock b -> FacingMarks.Device.DROPPER;
			case DispenserBlock b -> FacingMarks.Device.DISPENSER;
			case HopperBlock b -> FacingMarks.Device.HOPPER;
			case CrafterBlock b -> FacingMarks.Device.CRAFTER;
			default -> null;
		};
	}

	/** 向きのプロパティ（Direction#ordinal）。クラフターは前の面。 */
	private static int facingOf(BlockState state, FacingMarks.Device device) {
		return switch (device) {
			case REPEATER, COMPARATOR -> state.getValue(BlockStateProperties.HORIZONTAL_FACING).ordinal();
			case HOPPER -> state.getValue(BlockStateProperties.FACING_HOPPER).ordinal();
			case CRAFTER -> state.getValue(BlockStateProperties.ORIENTATION).front().ordinal();
			case OBSERVER, PISTON, DISPENSER, DROPPER -> state.getValue(BlockStateProperties.FACING).ordinal();
		};
	}
}
