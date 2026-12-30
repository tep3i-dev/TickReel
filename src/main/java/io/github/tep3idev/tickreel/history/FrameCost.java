package io.github.tep3idev.tickreel.history;

import java.util.List;

import net.minecraft.nbt.CompoundTag;

/**
 * frame 1 つぶんのバイト数の見積もりを {@link ByteLedger} に出し入れする。係数は JVM（圧縮 oops）の目安:
 * ブロックの差分 1 件 約 64 B（fastutil の map 1 件 32 + BlockChange 32）、ブロックエンティティの差分 1 件 約 64 B
 * （before と after の map 1 件ずつ）、frame・ディメンションごとの差分の入れ物 約 256 B、予約の写し 1 つ 約 48 B、
 * その中の予約 1 件 約 64 B（TickSnap + BlockPos）、1 tick の中の出来事 1 件 約 64 B、BUD の装置 1 件 約 48 B。NBT は {@link CompoundTag#sizeInBytes} で数える。
 * NBT・予約の写し・そのリストは frame をまたいで共有されるので、同じ物は 1 度だけ数える（ByteLedger.retain）。
 * {@link StepRecorder#estimateMemory} と同じ式なので、合計は一致する。
 */
final class FrameCost {
	static final long BLOCK_ENTRY = 64;
	static final long BLOCK_ENTITY_ENTRY = 64;
	static final long FRAME = 256;
	static final long LEVEL_DIFF = 256;
	static final long SNAPSHOT = 48;
	static final long TICK_SNAP = 64;
	/** 1 tick の中の出来事 1 件（TickEvent 約 48 B + ArrayList の参照 4 B。切り上げ）。 */
	static final long EVENT = 64;
	/** BUD 状態の装置 1 件（BudEntry 約 32 B + 参照）。 */
	static final long BUD_ENTRY = 48;

	private FrameCost() {
	}

	/** frame を履歴に足すとき。 */
	static void retain(ByteLedger ledger, ChangeFrame frame) {
		apply(ledger, frame, true);
	}

	/** frame を履歴から捨てるとき。retain と同じ frame の同じ内容を渡す（足したあとに frame を書き換えない）。 */
	static void release(ByteLedger ledger, ChangeFrame frame) {
		apply(ledger, frame, false);
	}

	private static void apply(ByteLedger ledger, ChangeFrame frame, boolean retain) {
		ledger.add(retain ? FRAME : -FRAME);
		for (ChangeFrame.LevelDiff diff : frame.levels().values()) {
			long own = LEVEL_DIFF + diff.blocks.size() * BLOCK_ENTRY + diff.blockEntities.size() * BLOCK_ENTITY_ENTRY
					+ diff.events.size() * EVENT + diff.buds.size() * BUD_ENTRY;
			ledger.add(retain ? own : -own);
			for (ChangeFrame.BlockChange change : diff.blocks.values()) {
				nbt(ledger, change.oldBlockEntity(), retain);
				nbt(ledger, change.newBlockEntity(), retain);
			}
			for (CompoundTag nbt : diff.blockEntities.values()) {
				nbt(ledger, nbt, retain);
			}
			for (CompoundTag nbt : diff.blockEntitiesAfter.values()) {
				nbt(ledger, nbt, retain);
			}
			snapshot(ledger, diff.schedulePre, retain);
			snapshot(ledger, diff.schedulePost, retain);
		}
	}

	private static void nbt(ByteLedger ledger, CompoundTag nbt, boolean retain) {
		if (nbt == null) {
			return;
		}
		if (retain) {
			ledger.retain(nbt, nbt::sizeInBytes);
		} else {
			ledger.release(nbt);
		}
	}

	private static void snapshot(ByteLedger ledger, ScheduleSnapshot snap, boolean retain) {
		if (snap == null) {
			return;
		}
		if (retain) {
			if (ledger.retain(snap, () -> SNAPSHOT)) {
				list(ledger, snap.blocks(), true);
				list(ledger, snap.fluids(), true);
			}
		} else if (ledger.release(snap)) {
			list(ledger, snap.blocks(), false);
			list(ledger, snap.fluids(), false);
		}
	}

	private static void list(ByteLedger ledger, List<?> list, boolean retain) {
		if (retain) {
			ledger.retain(list, () -> list.size() * TICK_SNAP);
		} else {
			ledger.release(list);
		}
	}
}
