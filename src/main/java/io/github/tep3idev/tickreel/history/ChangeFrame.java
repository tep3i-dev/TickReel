package io.github.tep3idev.tickreel.history;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

/**
 * 1 tick ぶんの差分（その tick で変わった位置の「変わる前の値」と「変わった後の値」）。
 * 同じ位置が何度変わっても、前は最初の値、後は tick の終わりの値だけ残す。
 * 戻すときは前を、なぞって進むときは後を書き戻す。
 */
public final class ChangeFrame {
	/**
	 * setBlock で置き換わる前のブロックの状態と、その場のブロックエンティティの NBT（無ければ null）。
	 * newState / newBlockEntity は tick の終わりの値（frame を閉じるまでは null。閉じるときにチャンクが読み込まれていなければ null のまま）。
	 */
	public record BlockChange(BlockState oldState, CompoundTag oldBlockEntity, BlockState newState, CompoundTag newBlockEntity) {
		public BlockChange withAfter(BlockState state, CompoundTag blockEntity) {
			return new BlockChange(oldState, oldBlockEntity, state, blockEntity);
		}
	}

	/** 1 つのディメンションの差分。 */
	public static final class LevelDiff {
		/** 位置（BlockPos#asLong）→ 変わる前・変わった後のブロック */
		public final Long2ObjectOpenHashMap<BlockChange> blocks = new Long2ObjectOpenHashMap<>();
		/** setBlock を通らないブロックエンティティの変化。位置 → 変わる前の NBT */
		public final Long2ObjectOpenHashMap<CompoundTag> blockEntities = new Long2ObjectOpenHashMap<>();
		/** 同じ位置の、変わった後（tick の終わり）の NBT。blockEntities と同じ位置を持つ */
		public final Long2ObjectOpenHashMap<CompoundTag> blockEntitiesAfter = new Long2ObjectOpenHashMap<>();
		/** この tick の前（直前の tick の終わり）の予約された tick。取れていなければ null */
		public ScheduleSnapshot schedulePre;
		/** この tick の終わりの予約された tick。同じ中身なら前後の frame と共有する。取れていなければ null */
		public ScheduleSnapshot schedulePost;
		/** 1 tick の中の出来事（通し番号つき。段 6） */
		public final EventBuffer events = new EventBuffer();
		/** この tick の終わりの BUD 状態の装置（frame を閉じるときに調べる。段 6） */
		public List<BudEntry> buds = List.of();

		public int entries() {
			return blocks.size() + blockEntities.size() + events.size();
		}
	}

	private final Map<ResourceKey<Level>, LevelDiff> levels = new HashMap<>();
	/** この tick の終わりの gameTime（記録の目印。戻すときには使わない） */
	public long gameTime;
	/** このフレームを適用する前の「論理 tick」（戻すとこの値になる。停止中の編集だけのフレームは今の tick と同じ） */
	public long tickBefore;
	/** このフレームを適用した後の「論理 tick」（なぞって進むとこの値になる。編集だけのフレームは tickBefore と同じ） */
	public long tickAfter;
	/** トラックの点のビット（{@link TrackMarks}）。frame を閉じるときに決める */
	public int marks;

	public LevelDiff level(ResourceKey<Level> dimension) {
		return levels.computeIfAbsent(dimension, k -> new LevelDiff());
	}

	public LevelDiff levelOrNull(ResourceKey<Level> dimension) {
		return levels.get(dimension);
	}

	public Map<ResourceKey<Level>, LevelDiff> levels() {
		return levels;
	}

	public int entries() {
		int sum = 0;
		for (LevelDiff diff : levels.values()) {
			sum += diff.entries();
		}
		return sum;
	}
}
