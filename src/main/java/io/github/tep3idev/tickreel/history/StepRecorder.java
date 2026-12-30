package io.github.tep3idev.tickreel.history;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundBundlePacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.level.BlockEventData;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.ComparatorBlockEntity;
import net.minecraft.world.level.block.entity.CrafterBlockEntity;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.level.block.entity.SculkSensorBlockEntity;
import net.minecraft.world.level.block.piston.PistonMovingBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.ticks.ScheduledTick;

import io.github.tep3idev.tickreel.MovingPistonsPayload;
import io.github.tep3idev.tickreel.PlaybackClock;
import io.github.tep3idev.tickreel.PowerPayload;
import io.github.tep3idev.tickreel.StepConfig;
import io.github.tep3idev.tickreel.mixin.PistonMovingBlockEntityAccessor;
import io.github.tep3idev.tickreel.StatusPayload;
import io.github.tep3idev.tickreel.TickEventsPayload;
import io.github.tep3idev.tickreel.TrackPayload;

/**
 * プレイヤーの周りの変化を、tick ごとの差分（変わる前の値と変わった後の値）として記録し、停止中に
 * 戻す（前を当てる）・なぞって進む（後を当てる）。
 * 内蔵サーバーのサーバースレッドだけで使う（Mixin から呼ばれる静的メソッドも同じスレッドのときだけ記録する）。
 *
 * 1 つの「フレーム」= 進行した 1 tick（END_SERVER_TICK で gameTime が進んでいたら閉じる）。
 * 停止中にプレイヤーが置いた・壊したものは、次に閉じるフレームへ入る（戻すときは「編集」として 1 段ぶんにする）。
 *
 * 1 tick の中の出来事（予約 tick の実行・ランダムティック・ブロックイベント・プレイヤー操作・ブロックの変化）も、通し番号と
 * 原因の結びつきつきで frame に持つ（段 6。{@link TickEvent}・{@link EventLog}）。frame の終わりに BUD 状態も調べる。
 *
 * 履歴にはカーソル（いまの位置）があり、戻しても未来の記録は捨てない。カーソルが先端より手前のときの前進は
 * 記録をなぞる（tick を回さない）。分岐する・範囲内を編集する・実際に tick が進むと、未来を捨てて先端にする。
 */
public final class StepRecorder {
	/**
	 * 書き戻しのフラグ。近隣更新（1）・形状更新（16）・ドロップ（32）・ブロックエンティティの撤去の副作用（256）・
	 * onPlace（512）を避け、クライアントへの反映（2）だけを行う。光の更新は LevelChunk 側で常に行われる。
	 */
	static final int RESTORE_FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SUPPRESS_DROPS
			| Block.UPDATE_SKIP_BLOCK_ENTITY_SIDEEFFECTS | Block.UPDATE_SKIP_ON_PLACE;
	/** 停止中にトラックの点を送る間隔（サーバー tick）。毎 tick は送らない */
	private static final int TRACK_INTERVAL_TICKS = 10;
	private static StepRecorder current;

	private final MinecraftServer server;
	private final RingBuffer<ChangeFrame> frames;
	/** いま積んでいるフレーム（直前に閉じた tick の終わり以降の変化） */
	private ChangeFrame open = new ChangeFrame();
	/** 範囲内のブロックエンティティの NBT（直前の tick の終わりの値） */
	private final Map<ResourceKey<Level>, Long2ObjectOpenHashMap<CompoundTag>> beCache = new HashMap<>();
	/** この tick に setChanged されたブロックエンティティの位置 */
	private final Map<ResourceKey<Level>, LongOpenHashSet> dirty = new HashMap<>();
	/** 直前の tick の終わりの予約された tick */
	private final Map<ResourceKey<Level>, ScheduleSnapshot> lastSnapshots = new HashMap<>();
	private long lastGameTime = Long.MIN_VALUE;
	/** 論理 tick = カーソルの位置の tick（進めると増え、戻すと減る。gameTime とは別。最初は gameTime から始める） */
	private long tick;
	/** 記録が使っているバイト数の見積もり（増分で持つ。設定の上限を超えたら古い側から捨てる） */
	private final ByteLedger ledger = new ByteLedger();
	/** バイト数の上限で記録を捨てた（いまの上限で記録が短くなっている）。HUD に知らせる */
	private boolean limited;
	/** 再生の時計（再生・逆再生・速度。サーバーごとに 1 つ）。進める処理は StepControl が END_SERVER_TICK で行う */
	private final PlaybackClock clock = new PlaybackClock();
	private boolean restoring;
	private StatusPayload lastSent;
	/** 1 tick の中の出来事の入れ子（実行中の予約 tick・ブロックイベント・ランダムティック・プレイヤー操作） */
	private final EventLog eventLog = new EventLog();
	/** トラックの点が前に送ったときから変わった（frame が増減した）。停止中に間引いて送る */
	private boolean marksDirty = true;
	private int lastTrackSentTick = Integer.MIN_VALUE;
	/** 出来事の payload を前に送ったときの、カーソルの frame・積んでいる編集の数（変わったときだけ送る） */
	private boolean eventsSent;
	private ChangeFrame lastEventsFrame;
	private int lastEventsPending;

	private StepRecorder(MinecraftServer server) {
		this.server = server;
		this.frames = new RingBuffer<>(StepConfig.get().history());
	}

	public static StepRecorder current() {
		return current;
	}

	/** サーバー起動時。専用サーバーでは作らない（シングルプレイ専用）。 */
	public static void install(MinecraftServer server) {
		current = server.isDedicatedServer() ? null : new StepRecorder(server);
	}

	public static void uninstall() {
		current = null;
	}

	public int recordedTicks() {
		return frames.size();
	}

	/** カーソルより未来（なぞって進める）の記録の数。 */
	public int rewoundTicks() {
		return frames.future();
	}

	/** カーソルの位置（0〜recordedTicks）。先端なら recordedTicks と同じ。 */
	public int cursor() {
		return frames.cursor();
	}

	/** いまの論理 tick（カーソルの位置）。 */
	public long tick() {
		return tick;
	}

	/** 記録の先端の論理 tick（タイムラインの右端）。 */
	public long tip() {
		ChangeFrame last = frames.peekLast();
		return last == null ? tick : last.tickAfter;
	}

	public int capacity() {
		return frames.capacity();
	}

	/** 記録の一番古い tick（空なら今の tick）。シークの下限。 */
	public long oldestTick() {
		ChangeFrame first = frames.peekFirst();
		return first == null ? tick : first.tickBefore;
	}

	/** カーソルが一番古い位置か（これ以上戻せない）。 */
	public boolean atOldest() {
		return frames.cursor() == 0;
	}

	/** カーソルが先端か（なぞる記録が無い）。 */
	public boolean atTip() {
		return frames.atTip();
	}

	/** 再生の時計。状態を変えたら {@link #refreshStatus} でクライアントへ知らせる。 */
	public PlaybackClock clock() {
		return clock;
	}

	/** 記録が使っているバイト数の見積もり（増分の合計）。 */
	public long usedBytes() {
		return ledger.total();
	}

	/** バイト数の上限で古い記録を捨てて、記録が短くなっているか。 */
	public boolean limited() {
		return limited;
	}

	// ---- Mixin から呼ばれる入口 ----

	/** LevelChunk#setBlockState の先頭。置き換わる前の状態を記録する。 */
	public static void onBlockChange(LevelChunk chunk, BlockPos pos, BlockState newState) {
		StepRecorder recorder = current;
		if (recorder != null) {
			recorder.recordBlock(chunk, pos, newState);
		}
	}

	/** Level#blockEntityChanged（BlockEntity#setChanged）の先頭。 */
	public static void onBlockEntityChanged(Level level, BlockPos pos) {
		StepRecorder recorder = current;
		if (recorder != null) {
			recorder.markDirty(level, pos);
		}
	}

	// 1 tick の中の出来事（段 6）。いずれも範囲内・サーバースレッド・restoring でないときだけ。実行の前後を enter / exit で挟む
	// （exit に null を渡してもよい。範囲外などで enter が null を返したとき）

	/** 予約 tick（ブロック）の実行に入る。 */
	public static EventLog.Scope enterScheduledBlock(ServerLevel level, BlockPos pos, Block type) {
		StepRecorder recorder = current;
		if (recorder == null) {
			return null;
		}
		return recorder.enter(level, pos, TickEvent.Kind.SCHEDULED_BLOCK, false, BuiltInRegistries.BLOCK.getId(type),
				level.getBlockState(pos).is(type) ? 1 : 0);
	}

	/** 予約 tick（液体）の実行に入る。 */
	public static EventLog.Scope enterScheduledFluid(ServerLevel level, BlockPos pos, Fluid type) {
		StepRecorder recorder = current;
		if (recorder == null) {
			return null;
		}
		return recorder.enter(level, pos, TickEvent.Kind.SCHEDULED_FLUID, false, BuiltInRegistries.FLUID.getId(type),
				level.getFluidState(pos).is(type) ? 1 : 0);
	}

	/** ブロックのランダムティックに入る（中で何か起きるまで出来事にしない）。 */
	public static EventLog.Scope enterRandomTickBlock(ServerLevel level, BlockPos pos, Block block) {
		StepRecorder recorder = current;
		return recorder == null ? null
				: recorder.enter(level, pos, TickEvent.Kind.RANDOM_TICK, true, BuiltInRegistries.BLOCK.getId(block), 0);
	}

	/** 液体のランダムティックに入る。 */
	public static EventLog.Scope enterRandomTickFluid(ServerLevel level, BlockPos pos, Fluid fluid) {
		StepRecorder recorder = current;
		return recorder == null ? null
				: recorder.enter(level, pos, TickEvent.Kind.RANDOM_TICK, true, BuiltInRegistries.FLUID.getId(fluid), 1);
	}

	/** ブロックイベントの実行に入る。 */
	public static EventLog.Scope enterBlockEvent(ServerLevel level, BlockEventData data) {
		StepRecorder recorder = current;
		return recorder == null ? null
				: recorder.enter(level, data.pos(), TickEvent.Kind.BLOCK_EVENT_RUN, false,
						BuiltInRegistries.BLOCK.getId(data.block()), TickEvent.packBlockEvent(data.paramA(), data.paramB()));
	}

	/** プレイヤー操作に入る（中で何か起きるまで出来事にしない）。action は {@link TickEvent#PLAYER_DESTROY} など。 */
	public static EventLog.Scope enterPlayer(ServerPlayer player, BlockPos pos, int action) {
		StepRecorder recorder = current;
		if (recorder == null) {
			return null;
		}
		Level level = player.level();
		int target = level.isLoaded(pos) ? BuiltInRegistries.BLOCK.getId(level.getBlockState(pos).getBlock()) : 0;
		return recorder.enter(level, pos, TickEvent.Kind.PLAYER, true, action, target);
	}

	/**
	 * 近隣更新（NC）が届いた先 target の処理に入る（段 7）。changed = 出所のブロック、origin = 出所の位置（分からなければ null）。
	 * 空気への更新・範囲外・restoring 中は何もせず null。
	 */
	public static EventLog.Scope enterNeighborUpdate(Level level, BlockPos target, Block changed, BlockPos origin) {
		StepRecorder recorder = current;
		return recorder == null ? null
				: recorder.enterUpdate(level, target, TickEvent.Kind.NEIGHBOR_UPDATE, changed, origin);
	}

	/** 形の更新（PP）が届いた先 target の処理に入る（段 7）。neighbor = 変わった隣（出所）のブロック、origin = その位置。 */
	public static EventLog.Scope enterShapeUpdate(Level level, BlockPos target, Block neighbor, BlockPos origin) {
		StepRecorder recorder = current;
		return recorder == null ? null
				: recorder.enterUpdate(level, target, TickEvent.Kind.SHAPE_UPDATE, neighbor, origin);
	}

	/** enter で入った出来事の実行が終わった。 */
	public static void exitEvent(EventLog.Scope scope) {
		StepRecorder recorder = current;
		if (recorder != null) {
			recorder.eventLog.exit(scope);
		}
	}

	/** ブロックイベントの予約（ServerLevel#blockEvent）。 */
	public static void onBlockEventQueued(ServerLevel level, BlockPos pos, Block block, int b0, int b1) {
		StepRecorder recorder = current;
		if (recorder != null) {
			recorder.recordBlockEventQueued(level, pos, block, b0, b1);
		}
	}

	private EventLog.Scope enter(Level level, BlockPos pos, TickEvent.Kind kind, boolean lazy, int a, int b) {
		if (restoring || !(level instanceof ServerLevel serverLevel) || !server.isSameThread() || !inRange(serverLevel, pos)) {
			return null;
		}
		return eventLog.enter(open.level(serverLevel.dimension()).events, kind, pos.asLong(), a, b, lazy);
	}

	/**
	 * 近隣更新・形の更新の届いた先の処理に入る。注目するブロック（{@link UpdateTargets}）に届いたものは、何も起きなくても出来事にする。
	 * それ以外は、中で何か起きるまで出来事にしない（何も起きなければ数だけ）。空気に届いたものは数えもしない。
	 */
	private EventLog.Scope enterUpdate(Level level, BlockPos target, TickEvent.Kind kind, Block source, BlockPos origin) {
		if (restoring || !(level instanceof ServerLevel serverLevel) || !server.isSameThread() || !inRange(serverLevel, target)) {
			return null;
		}
		BlockState state = serverLevel.getBlockState(target);
		if (state.isAir()) {
			return null;
		}
		return eventLog.enterUpdate(open.level(serverLevel.dimension()).events, kind, target.asLong(),
				BuiltInRegistries.BLOCK.getId(source), origin == null ? EventLog.NO_POS : origin.asLong(),
				!UpdateTargets.isReactive(state));
	}

	private void recordBlockEventQueued(ServerLevel level, BlockPos pos, Block block, int b0, int b1) {
		if (restoring || !server.isSameThread() || !inRange(level, pos)) {
			return;
		}
		eventLog.point(open.level(level.dimension()).events, TickEvent.Kind.BLOCK_EVENT_QUEUED, pos.asLong(),
				BuiltInRegistries.BLOCK.getId(block), TickEvent.packBlockEvent(b0, b1));
	}

	private void recordBlock(LevelChunk chunk, BlockPos pos, BlockState newState) {
		if (restoring || !(chunk.getLevel() instanceof ServerLevel level) || !server.isSameThread()) {
			return;
		}
		BlockState old = chunk.getBlockState(pos);
		if (old == newState || !inRange(level, pos)) {
			return;
		}
		ChangeFrame.LevelDiff diff = open.level(level.dimension());
		long key = pos.asLong();
		branchIfEditedInPast();
		// 同じ位置が同じ tick に何度変わっても、出来事は 1 つずつ通し番号をつけて残す（差分は最初の値だけ）
		eventLog.block(diff.events, key, Block.getId(old), Block.getId(newState));
		if (diff.blocks.containsKey(key)) {
			return;
		}
		CompoundTag nbt = null;
		if (old.hasBlockEntity()) {
			// 直前の tick の終わりの値を優先する（この tick の途中で書き換わった値ではなく、フレームの頭の値）
			nbt = cache(level).get(key);
			if (nbt == null) {
				BlockEntity be = chunk.getBlockEntity(pos);
				if (be != null) {
					nbt = save(be, level);
				}
			}
		}
		diff.blocks.put(key, new ChangeFrame.BlockChange(old, nbt, null, null));
	}

	private void markDirty(Level level, BlockPos pos) {
		if (restoring || !(level instanceof ServerLevel serverLevel) || !server.isSameThread() || !inRange(serverLevel, pos)) {
			return;
		}
		branchIfEditedInPast();
		dirty.computeIfAbsent(serverLevel.dimension(), k -> new LongOpenHashSet()).add(pos.asLong());
	}

	/**
	 * 停止中に、カーソルが先端より手前の状態で範囲内を編集された（restoring 中ではない）。
	 * なぞって進むと after が編集と食い違うので、自動で分岐（未来の記録を捨てる）してアクションバーで知らせる。
	 */
	private void branchIfEditedInPast() {
		if (!frames.atTip() && server.tickRateManager().isFrozen()) {
			discardFuture();
			sendStatusIfChanged();
			Component message = Component.translatable("tickreel.msg.auto_branched");
			for (ServerPlayer player : server.getPlayerList().getPlayers()) {
				player.sendSystemMessage(message, true);
			}
		}
	}

	/** カーソルより未来の記録を捨てる（カーソルが先端になる）。捨てた frame の数を返す。 */
	private int discardFuture() {
		// 未来を捨てる操作（分岐・自動分岐・再開・実際の tick の安全網）は、再生の時計を止めてから行う
		clock.stop();
		List<ChangeFrame> removed = frames.truncateFuture();
		for (ChangeFrame frame : removed) {
			FrameCost.release(ledger, frame);
		}
		if (!removed.isEmpty()) {
			marksDirty = true;
		}
		return removed.size();
	}

	/** 分岐: いまのカーソルより未来の記録を捨てて、次の前進から実際に計算する。捨てた tick 数（frame 数）を返す。 */
	public int branch() {
		int discarded = discardFuture();
		if (discarded > 0) {
			sendStatusIfChanged();
		}
		return discarded;
	}

	// ---- tick の終わり ----

	/** END_SERVER_TICK。進行した tick ならフレームを閉じる。 */
	public void onServerTickEnd() {
		long gameTime = server.overworld().getGameTime();
		if (lastGameTime == Long.MIN_VALUE) {
			lastGameTime = gameTime;
			tick = gameTime;
			rebaseline();
		} else if (gameTime != lastGameTime) {
			lastGameTime = gameTime;
			closeFrame(false);
		}
		sendStatusIfChanged();
		sendEventsIfChanged();
		sendTrackIfNeeded();
	}

	/**
	 * いま積んでいるフレームを閉じて履歴に足す。
	 * edit = true は、戻すときに停止中の編集を 1 段として取り込む場合（tick は進めない・空なら足さない・
	 * 手元の予約の写しは更新しない。直後に rebaseline される）。
	 */
	private void closeFrame(boolean edit) {
		ChangeFrame frame = open;
		// exit し忘れ（例外など）が残っていても、次の tick の出来事に持ち越さない
		eventLog.clear();
		for (ServerLevel level : server.getAllLevels()) {
			ResourceKey<Level> dimension = level.dimension();
			if (level.players().isEmpty()) {
				beCache.remove(dimension);
				dirty.remove(dimension);
				lastSnapshots.remove(dimension);
				continue;
			}
			LongSet chunks = rangeChunks(level);
			ChangeFrame.LevelDiff diff = frame.level(dimension);
			diffBlockEntities(level, diff, chunks);
			captureAfter(level, diff);
			diff.buds = BudScan.scan(level, chunks);
			ScheduleSnapshot last = lastSnapshots.get(dimension);
			diff.schedulePre = last;
			// この tick の終わりの写し。次の frame の schedulePre と同じ物になる（同じ中身ならリストも共有）
			ScheduleSnapshot post = ScheduleSnapshot.take(level, chunks, last);
			diff.schedulePost = post;
			if (!edit) {
				lastSnapshots.put(dimension, post);
			}
		}
		dirty.clear();
		for (ChangeFrame.LevelDiff diff : frame.levels().values()) {
			// 出所の変化を引くための作業用の表は、frame を閉じたら捨てる
			diff.events.endTick();
		}
		frame.gameTime = lastGameTime;
		frame.tickBefore = tick;
		if (!edit) {
			tick++;
		}
		frame.tickAfter = tick;
		open = new ChangeFrame();
		if (edit && frame.entries() == 0) {
			return;
		}
		if (!frames.atTip()) {
			// 未来の記録が残ったまま実際に tick が進んだ（/tick unfreeze など）。ここから先は計算し直しなので捨てる
			discardFuture();
		}
		frame.marks = marksOf(frame, frames.peekLast());
		FrameCost.retain(ledger, frame);
		ChangeFrame evicted = frames.add(frame);
		marksDirty = true;
		if (evicted != null) {
			// 長さ（history）の上限で普通に溢れた = いまはバイト数の上限で短くなってはいない
			FrameCost.release(ledger, evicted);
			limited = false;
		}
		trimToLimit();
	}

	/**
	 * トラックの点（{@link TrackMarks}）。変化 = ブロックが変わった、RT = ランダムティックでブロックが変わった、
	 * BUD = 直前の frame（previous。無ければ無し）には無かった BUD 状態が新しく現れた。
	 */
	private static int marksOf(ChangeFrame frame, ChangeFrame previous) {
		boolean change = false;
		boolean random = false;
		boolean budStart = false;
		for (Map.Entry<ResourceKey<Level>, ChangeFrame.LevelDiff> entry : frame.levels().entrySet()) {
			ChangeFrame.LevelDiff diff = entry.getValue();
			change |= !diff.blocks.isEmpty();
			for (TickEvent event : diff.events.list()) {
				if (event.kind() == TickEvent.Kind.RANDOM_TICK && event.changed()) {
					random = true;
					break;
				}
			}
			ChangeFrame.LevelDiff before = previous == null ? null : previous.levelOrNull(entry.getKey());
			budStart |= BudMath.hasNewEntry(diff.buds, before == null ? List.of() : before.buds);
		}
		return TrackMarks.of(change, random, budStart);
	}

	/** バイト数の上限（設定のメガバイト）を超えていたら、古い側から捨てる。捨てたら limited を立てる。 */
	private void trimToLimit() {
		if (ledger.trim(frames, StepConfig.get().memoryLimitBytes(), frame -> FrameCost.release(ledger, frame)) > 0) {
			limited = true;
			marksDirty = true;
		}
	}

	/** ブロックエンティティの NBT を比べて、変わっていたら古い値を差分に入れ、手元の値を更新する。 */
	private void diffBlockEntities(ServerLevel level, ChangeFrame.LevelDiff diff, LongSet chunks) {
		Long2ObjectOpenHashMap<CompoundTag> cache = cache(level);
		LongOpenHashSet dirtySet = dirty.get(level.dimension());
		LongOpenHashSet seen = new LongOpenHashSet();
		for (long chunkKey : chunks) {
			LevelChunk chunk = level.getChunkSource().getChunkNow(ChunkPos.getX(chunkKey), ChunkPos.getZ(chunkKey));
			if (chunk == null) {
				continue;
			}
			for (BlockEntity be : chunk.getBlockEntities().values()) {
				if (be.isRemoved()) {
					continue;
				}
				long key = be.getBlockPos().asLong();
				seen.add(key);
				CompoundTag cached = cache.get(key);
				if (cached == null || diff.blocks.containsKey(key)) {
					// 初めて見た・setBlock で置き換わった: 比べずに今の値を持つ（置き換わる前の値は BlockChange が持っている）
					cache.put(key, save(be, level));
				} else if ((dirtySet != null && dirtySet.contains(key)) || isWatched(be)) {
					CompoundTag now = save(be, level);
					if (!now.equals(cached)) {
						diff.blockEntities.putIfAbsent(key, cached);
						diff.blockEntitiesAfter.put(key, now);
						cache.put(key, now);
					}
				}
			}
		}
		cache.keySet().retainAll(seen);
	}

	/**
	 * frame を閉じるときに、before に入っている位置の今の値（BlockState と、あれば BE の NBT）を after として読む。
	 * チャンクが読み込まれていない位置は after を持たない（なぞるときは飛ばす）。
	 */
	private void captureAfter(ServerLevel level, ChangeFrame.LevelDiff diff) {
		Long2ObjectOpenHashMap<CompoundTag> cache = cache(level);
		for (Long2ObjectMap.Entry<ChangeFrame.BlockChange> entry : diff.blocks.long2ObjectEntrySet()) {
			BlockPos pos = BlockPos.of(entry.getLongKey());
			LevelChunk chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
			if (chunk == null) {
				continue;
			}
			BlockState state = chunk.getBlockState(pos);
			CompoundTag nbt = null;
			if (state.hasBlockEntity()) {
				// diffBlockEntities が今の値を手元に持っている（前の frame の after と同じ物なので共有される）
				nbt = cache.get(entry.getLongKey());
				if (nbt == null) {
					BlockEntity be = chunk.getBlockEntities().get(pos);
					if (be != null && !be.isRemoved()) {
						nbt = save(be, level);
					}
				}
			}
			entry.setValue(entry.getValue().withAfter(state, nbt));
		}
	}

	/**
	 * setChanged せずに中身が変わる（毎 tick 値が動く）ブロックエンティティ。dirty でなくても毎 tick 比べる。
	 * ホッパーの転送クールダウン・コンパレーターの出力・動いているピストン・クラフターなど。
	 */
	private static boolean isWatched(BlockEntity be) {
		return be instanceof HopperBlockEntity || be instanceof ComparatorBlockEntity
				|| be instanceof PistonMovingBlockEntity || be instanceof CrafterBlockEntity
				|| be instanceof SculkSensorBlockEntity;
	}

	private static CompoundTag save(BlockEntity be, ServerLevel level) {
		return be.saveWithFullMetadata(level.registryAccess());
	}

	private Long2ObjectOpenHashMap<CompoundTag> cache(ServerLevel level) {
		return beCache.computeIfAbsent(level.dimension(), k -> new Long2ObjectOpenHashMap<>());
	}

	// ---- 範囲 ----

	private boolean inRange(ServerLevel level, BlockPos pos) {
		int radius = StepConfig.get().radius();
		int cx = pos.getX() >> 4;
		int cz = pos.getZ() >> 4;
		for (ServerPlayer player : level.players()) {
			ChunkPos center = player.chunkPosition();
			if (Math.abs(center.x() - cx) <= radius && Math.abs(center.z() - cz) <= radius) {
				return true;
			}
		}
		return false;
	}

	/** 範囲内のチャンク（プレイヤーごとの正方形の和）。 */
	private LongSet rangeChunks(ServerLevel level) {
		int radius = StepConfig.get().radius();
		LongOpenHashSet chunks = new LongOpenHashSet();
		for (ServerPlayer player : level.players()) {
			ChunkPos center = player.chunkPosition();
			for (int dx = -radius; dx <= radius; dx++) {
				for (int dz = -radius; dz <= radius; dz++) {
					chunks.add(ChunkPos.pack(center.x() + dx, center.z() + dz));
				}
			}
		}
		return chunks;
	}

	// ---- 戻す ----

	/**
	 * カーソルを n tick ぶん戻す（変わる前を新しい側から当てる）。戻せた tick 数を返す（記録が尽きたら n より小さい）。
	 * 未来の記録は捨てずに残す。呼ぶのは停止中のサーバースレッドだけ（呼び出し側が確かめる）。この操作自体は記録に入れない。
	 */
	public int rewind(int n) {
		return rewindLoop(n, Long.MIN_VALUE);
	}

	/**
	 * 論理 tick が target 以下になるまで戻す（シーク）。target が一番古い tick より前なら、一番古い位置まで。
	 * 戻した frame の数を返す。
	 */
	public int rewindToTick(long target) {
		return rewindLoop(Integer.MAX_VALUE, target);
	}

	private int rewindLoop(int maxFrames, long target) {
		restoring = true;
		try {
			// 停止中の編集があれば、先に 1 段として取り込む（編集があるのはカーソルが先端のときだけ）
			if (frames.atTip() && (open.entries() > 0 || !dirty.isEmpty())) {
				closeFrame(true);
			}
			int done = 0;
			ChangeFrame oldest = null;
			while (done < maxFrames && tick > target) {
				ChangeFrame frame = frames.stepBack();
				if (frame == null) {
					break;
				}
				tick = frame.tickBefore;
				applyBefore(frame);
				oldest = frame;
				done++;
			}
			if (oldest != null) {
				restoreSchedules(oldest, diff -> diff.schedulePre);
			}
			// 戻した結果を新しい基準にする
			open = new ChangeFrame();
			eventLog.clear();
			rebaseline();
			if (done > 0) {
				sendMovingPistons();
			}
			sendStatusIfChanged();
			sendEventsIfChanged();
			return done;
		} finally {
			restoring = false;
		}
	}

	/**
	 * カーソルを n tick ぶん、記録をなぞって進める（変わった後を古い側から当てる。tick は回さない）。
	 * 進めた tick 数を返す（先端に着いたら n より小さい）。呼ぶのは停止中のサーバースレッドだけ。
	 */
	public int replay(int n) {
		return replayLoop(n, Long.MAX_VALUE);
	}

	/** 論理 tick が target 以上になるまで、記録をなぞって進める（先端で止まる）。進めた frame の数を返す。 */
	public int replayToTick(long target) {
		return replayLoop(Integer.MAX_VALUE, target);
	}

	private int replayLoop(int maxFrames, long target) {
		if (frames.atTip()) {
			// なぞる記録が無い。積んでいる編集（open）を壊さないよう、何も触らない
			return 0;
		}
		restoring = true;
		try {
			int done = 0;
			ChangeFrame last = null;
			while (done < maxFrames && tick < target) {
				ChangeFrame frame = frames.stepForward();
				if (frame == null) {
					break;
				}
				applyAfter(frame);
				tick = frame.tickAfter;
				last = frame;
				done++;
			}
			if (last != null) {
				restoreSchedules(last, diff -> diff.schedulePost);
			}
			open = new ChangeFrame();
			eventLog.clear();
			rebaseline();
			if (done > 0) {
				sendMovingPistons();
			}
			sendStatusIfChanged();
			sendEventsIfChanged();
			return done;
		} finally {
			restoring = false;
		}
	}

	private void applyBefore(ChangeFrame frame) {
		for (Map.Entry<ResourceKey<Level>, ChangeFrame.LevelDiff> entry : frame.levels().entrySet()) {
			ServerLevel level = server.getLevel(entry.getKey());
			if (level == null) {
				continue;
			}
			ChangeFrame.LevelDiff diff = entry.getValue();
			for (Long2ObjectMap.Entry<ChangeFrame.BlockChange> change : diff.blocks.long2ObjectEntrySet()) {
				BlockPos pos = BlockPos.of(change.getLongKey());
				if (!isLoaded(level, pos)) {
					continue;
				}
				level.setBlock(pos, change.getValue().oldState(), RESTORE_FLAGS);
				if (change.getValue().oldBlockEntity() != null) {
					loadBlockEntity(level, pos, change.getValue().oldBlockEntity());
				}
			}
			for (Long2ObjectMap.Entry<CompoundTag> change : diff.blockEntities.long2ObjectEntrySet()) {
				BlockPos pos = BlockPos.of(change.getLongKey());
				if (isLoaded(level, pos)) {
					loadBlockEntity(level, pos, change.getValue());
				}
			}
		}
	}

	/** 変わった後（tick の終わりの値）を当てる。フラグは戻すときと同じ（近隣更新なし）。 */
	private void applyAfter(ChangeFrame frame) {
		for (Map.Entry<ResourceKey<Level>, ChangeFrame.LevelDiff> entry : frame.levels().entrySet()) {
			ServerLevel level = server.getLevel(entry.getKey());
			if (level == null) {
				continue;
			}
			ChangeFrame.LevelDiff diff = entry.getValue();
			for (Long2ObjectMap.Entry<ChangeFrame.BlockChange> change : diff.blocks.long2ObjectEntrySet()) {
				BlockPos pos = BlockPos.of(change.getLongKey());
				ChangeFrame.BlockChange value = change.getValue();
				if (value.newState() == null || !isLoaded(level, pos)) {
					continue;
				}
				level.setBlock(pos, value.newState(), RESTORE_FLAGS);
				if (value.newBlockEntity() != null) {
					loadBlockEntity(level, pos, value.newBlockEntity());
				}
			}
			for (Long2ObjectMap.Entry<CompoundTag> change : diff.blockEntitiesAfter.long2ObjectEntrySet()) {
				BlockPos pos = BlockPos.of(change.getLongKey());
				if (isLoaded(level, pos)) {
					loadBlockEntity(level, pos, change.getValue());
				}
			}
		}
	}

	/**
	 * 移った先の tick で動いているピストンをクライアントへ送る（vanilla の更新パケットには入らない）。
	 * クライアントでは moving_piston のブロックが置かれた後で BE を作る必要がある（先に作ると、ブロックが置き換わるときに消える）。
	 * vanilla のブロックの更新は後の tick でまとめて送られるので待たず、ここで同じ位置の更新を送り、続けて payload を
	 * 1 つの bundle に入れる（この順で処理され、間に描画も挟まらない）。後から届く vanilla の更新は同じ状態なので BE は残る。
	 */
	private void sendMovingPistons() {
		for (ServerPlayer player : server.getPlayerList().getPlayers()) {
			if (!ServerPlayNetworking.canSend(player, MovingPistonsPayload.TYPE)) {
				continue;
			}
			ServerLevel level = player.level();
			List<MovingPistonsPayload.Entry> pistons = movingPistons(level);
			if (pistons.isEmpty()) {
				// 消すのはブロックの更新（moving_piston でなくなる）だけで足りる
				continue;
			}
			List<Packet<? super ClientGamePacketListener>> packets = new ArrayList<>(pistons.size() + 1);
			for (MovingPistonsPayload.Entry piston : pistons) {
				packets.add(new ClientboundBlockUpdatePacket(level, piston.pos()));
			}
			packets.add(ServerPlayNetworking.createClientboundPacket(new MovingPistonsPayload(pistons)));
			player.connection.send(new ClientboundBundlePacket(packets));
		}
	}

	private List<MovingPistonsPayload.Entry> movingPistons(ServerLevel level) {
		List<MovingPistonsPayload.Entry> found = new ArrayList<>();
		for (long chunkKey : rangeChunks(level)) {
			LevelChunk chunk = level.getChunkSource().getChunkNow(ChunkPos.getX(chunkKey), ChunkPos.getZ(chunkKey));
			if (chunk == null) {
				continue;
			}
			for (BlockEntity be : chunk.getBlockEntities().values()) {
				if (be instanceof PistonMovingBlockEntity piston && !be.isRemoved()
						&& found.size() < MovingPistonsPayload.MAX_PISTONS) {
					found.add(new MovingPistonsPayload.Entry(be.getBlockPos(), piston.getMovedState(), piston.getDirection(),
							piston.isExtending(), piston.isSourcePiston(), piston.getProgress(0.0F), piston.getProgress(1.0F)));
				}
			}
		}
		return found;
	}

	private static boolean isLoaded(ServerLevel level, BlockPos pos) {
		return level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) != null;
	}

	private static void loadBlockEntity(ServerLevel level, BlockPos pos, CompoundTag nbt) {
		BlockEntity be = level.getBlockEntity(pos);
		if (be == null) {
			// setBlock が作らないブロックエンティティ（動いているピストンなど）は、記録した NBT から作り直す
			be = BlockEntity.loadStatic(pos, level.getBlockState(pos), nbt, level.registryAccess());
			if (be != null) {
				level.setBlockEntity(be);
				fixUnsavedState(level, be);
				level.getChunkSource().blockChanged(pos);
			}
			return;
		}
		be.loadWithComponents(TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), nbt));
		fixUnsavedState(level, be);
		// NBT でしか変わらない部分（中身など）をクライアントへ送る。setChanged は近隣へ波及するので呼ばない
		level.getChunkSource().blockChanged(pos);
	}

	/**
	 * NBT に入らない内部の値を合わせる。動いているピストンは progressO だけが保存され、tick の終わりの progress は
	 * その 0.5 先（1.0 で頭打ち）なので、そこに合わせる。lastTicked は「その tick の終わり」を今の gameTime に読み替える。
	 */
	private static void fixUnsavedState(ServerLevel level, BlockEntity be) {
		if (be instanceof PistonMovingBlockEntity piston) {
			PistonMovingBlockEntityAccessor accessor = (PistonMovingBlockEntityAccessor) piston;
			accessor.tickreel$setProgress(Math.min(1.0F, accessor.tickreel$getProgressO() + 0.5F));
			accessor.tickreel$setLastTicked(level.getGameTime());
		}
	}

	/**
	 * 動かした先の tick の終わりの予約された tick を書き戻す（戻すときは最後に戻した frame の schedulePre、
	 * なぞって進むときは最後に進めた frame の schedulePost）。
	 * 範囲内のチャンクの予約をいったん全部消し、記録した順序情報（優先度・subTickOrder）のまま、残り時間を今の gameTime 基準にして予約し直す。
	 */
	private void restoreSchedules(ChangeFrame frame, Function<ChangeFrame.LevelDiff, ScheduleSnapshot> pick) {
		for (Map.Entry<ResourceKey<Level>, ChangeFrame.LevelDiff> entry : frame.levels().entrySet()) {
			ServerLevel level = server.getLevel(entry.getKey());
			ScheduleSnapshot snap = pick.apply(entry.getValue());
			if (level == null || snap == null) {
				continue;
			}
			LongOpenHashSet loaded = new LongOpenHashSet();
			for (long chunkKey : snap.chunks()) {
				int x = ChunkPos.getX(chunkKey);
				int z = ChunkPos.getZ(chunkKey);
				if (level.getChunkSource().getChunkNow(x, z) == null) {
					continue;
				}
				loaded.add(chunkKey);
				BoundingBox area = new BoundingBox(x << 4, level.getMinY(), z << 4, (x << 4) + 15, level.getMaxY(), (z << 4) + 15);
				level.getBlockTicks().clearArea(area);
				level.getFluidTicks().clearArea(area);
			}
			long now = level.getGameTime();
			for (TickSnap<Block> t : snap.blocks()) {
				if (loaded.contains(ChunkPos.pack(t.pos()))) {
					level.getBlockTicks().schedule(new ScheduledTick<>(t.type(), t.pos(),
							ScheduleMath.rebase(t.triggerTick(), snap.gameTime(), now), t.priority(), t.subTickOrder()));
				}
			}
			for (TickSnap<Fluid> t : snap.fluids()) {
				if (loaded.contains(ChunkPos.pack(t.pos()))) {
					level.getFluidTicks().schedule(new ScheduledTick<>(t.type(), t.pos(),
							ScheduleMath.rebase(t.triggerTick(), snap.gameTime(), now), t.priority(), t.subTickOrder()));
				}
			}
		}
	}

	/** 手元のブロックエンティティの値・予約の写しを、今の世界から取り直す。 */
	private void rebaseline() {
		beCache.clear();
		dirty.clear();
		lastSnapshots.clear();
		for (ServerLevel level : server.getAllLevels()) {
			if (level.players().isEmpty()) {
				continue;
			}
			LongSet chunks = rangeChunks(level);
			Long2ObjectOpenHashMap<CompoundTag> cache = cache(level);
			for (long chunkKey : chunks) {
				LevelChunk chunk = level.getChunkSource().getChunkNow(ChunkPos.getX(chunkKey), ChunkPos.getZ(chunkKey));
				if (chunk == null) {
					continue;
				}
				for (BlockEntity be : chunk.getBlockEntities().values()) {
					if (!be.isRemoved()) {
						cache.put(be.getBlockPos().asLong(), save(be, level));
					}
				}
			}
			lastSnapshots.put(level.dimension(), ScheduleSnapshot.take(level, chunks, null));
		}
	}

	// ---- メモリの見積もり ----

	/**
	 * 記録のメモリの見積もり（段 4: after を持たせたので増えた分を測るため）。frame の数・差分の件数・NBT の実数と大きさ・
	 * 予約の写しの実数から、おおよそのバイト数を出す。同じ物を共有している NBT・予約の写しは 1 度だけ数える。
	 * 係数は {@link FrameCost} と同じ。ここは毎回全部を数え直す版（確認用）で、上限の判定に使う増分の合計
	 * （{@link #usedBytes}）とは同じ値になる。
	 */
	public MemoryReport estimateMemory() {
		long blockEntries = 0;
		long beEntries = 0;
		long eventEntries = 0;
		long budEntries = 0;
		long updateEntries = 0;
		long quietUpdates = 0;
		long levelDiffs = 0;
		Set<CompoundTag> nbts = Collections.newSetFromMap(new IdentityHashMap<>());
		Set<ScheduleSnapshot> snaps = Collections.newSetFromMap(new IdentityHashMap<>());
		Set<List<?>> lists = Collections.newSetFromMap(new IdentityHashMap<>());
		long tickSnaps = 0;
		for (ChangeFrame frame : frames) {
			for (ChangeFrame.LevelDiff diff : frame.levels().values()) {
				levelDiffs++;
				blockEntries += diff.blocks.size();
				beEntries += diff.blockEntities.size();
				eventEntries += diff.events.size();
				budEntries += diff.buds.size();
				for (TickEvent event : diff.events.list()) {
					if (event.kind().isUpdate()) {
						updateEntries++;
					}
				}
				quietUpdates += diff.events.neighborQuiet() + diff.events.shapeQuiet();
				for (ChangeFrame.BlockChange change : diff.blocks.values()) {
					addNbt(nbts, change.oldBlockEntity());
					addNbt(nbts, change.newBlockEntity());
				}
				diff.blockEntities.values().forEach(nbt -> addNbt(nbts, nbt));
				diff.blockEntitiesAfter.values().forEach(nbt -> addNbt(nbts, nbt));
				for (ScheduleSnapshot snap : new ScheduleSnapshot[] {diff.schedulePre, diff.schedulePost}) {
					if (snap != null && snaps.add(snap)) {
						if (lists.add(snap.blocks())) {
							tickSnaps += snap.blocks().size();
						}
						if (lists.add(snap.fluids())) {
							tickSnaps += snap.fluids().size();
						}
					}
				}
			}
		}
		long nbtBytes = 0;
		for (CompoundTag nbt : nbts) {
			nbtBytes += nbt.sizeInBytes();
		}
		long approx = blockEntries * FrameCost.BLOCK_ENTRY + beEntries * FrameCost.BLOCK_ENTITY_ENTRY + nbtBytes
				+ tickSnaps * FrameCost.TICK_SNAP + snaps.size() * FrameCost.SNAPSHOT
				+ eventEntries * FrameCost.EVENT + budEntries * FrameCost.BUD_ENTRY
				+ (long) frames.size() * FrameCost.FRAME + levelDiffs * FrameCost.LEVEL_DIFF;
		return new MemoryReport(frames.size(), blockEntries, beEntries, nbts.size(), nbtBytes, snaps.size(), tickSnaps, approx,
				eventEntries, budEntries, updateEntries, quietUpdates);
	}

	private static void addNbt(Set<CompoundTag> set, CompoundTag nbt) {
		if (nbt != null) {
			set.add(nbt);
		}
	}

	/**
	 * estimateMemory の結果。eventEntries は出来事の件数（updateEntries = そのうち近隣更新・形の更新）、
	 * quietUpdates は何も起きなかったので数だけにした近隣更新・形の更新の数（位置つきで残していたら、1 件 64 B ずつ増えていた分）。
	 */
	public record MemoryReport(int frames, long blockEntries, long blockEntityEntries, long distinctNbt, long nbtBytes,
			long distinctSchedules, long tickSnaps, long approxBytes, long eventEntries, long budEntries, long updateEntries,
			long quietUpdates) {
	}

	// ---- 1 tick の中の出来事・予約の残り・BUD の一覧（段 6） ----

	/** カーソルの位置の frame（直近に当てた frame = いま見ている tick の出来事を持つ）。一番古い位置・記録が空なら null。 */
	private ChangeFrame cursorFrame() {
		return frames.cursor() == 0 ? null : frames.get(frames.cursor() - 1);
	}

	/** 先端で、停止中の編集（まだ frame に取り込まれていないもの）が積まれているか。 */
	private boolean hasPendingEdits() {
		return frames.atTip() && (open.entries() > 0 || !dirty.isEmpty());
	}

	/**
	 * いま見ている tick（カーソルの位置）の出来事・予約の残り・BUD。出来事はカーソルの frame に記録したもので、再計算しない
	 * （なぞる・戻す・シークで見る tick も同じ）。
	 * 予約・BUD も frame の終わりに記録したものを使うが、記録の一番古い位置にいる・先端で停止中の編集が積まれているときは、
	 * 記録が無い（または古い）ので今の世界から読む（live）。
	 */
	public TickView view(ServerLevel level) {
		ChangeFrame frame = cursorFrame();
		ChangeFrame.LevelDiff diff = frame == null ? null : frame.levelOrNull(level.dimension());
		boolean pendingEdits = hasPendingEdits();
		boolean live = frame == null || pendingEdits;
		List<TickEvent> events = diff == null ? List.of() : diff.events.list();
		int unchanged = diff == null ? 0 : diff.events.randomUnchanged();
		int neighborQuiet = diff == null ? 0 : diff.events.neighborQuiet();
		int shapeQuiet = diff == null ? 0 : diff.events.shapeQuiet();
		int dropped = diff == null ? 0 : diff.events.dropped() + diff.events.updatesDropped();
		List<TickEvent> pending = List.of();
		if (frames.atTip()) {
			ChangeFrame.LevelDiff pendingDiff = open.levelOrNull(level.dimension());
			if (pendingDiff != null) {
				pending = List.copyOf(pendingDiff.events.list());
				unchanged += pendingDiff.events.randomUnchanged();
				neighborQuiet += pendingDiff.events.neighborQuiet();
				shapeQuiet += pendingDiff.events.shapeQuiet();
				dropped += pendingDiff.events.dropped() + pendingDiff.events.updatesDropped();
			}
		}
		ScheduleSnapshot snapshot;
		List<BudEntry> buds;
		if (live) {
			LongSet chunks = rangeChunks(level);
			snapshot = ScheduleSnapshot.take(level, chunks, null);
			buds = BudScan.scan(level, chunks);
		} else {
			snapshot = diff == null ? null : diff.schedulePost;
			buds = diff == null ? List.of() : diff.buds;
		}
		List<ScheduledEntry> schedules = new ArrayList<>();
		if (snapshot != null) {
			for (TickSnap<Block> t : snapshot.blocks()) {
				schedules.add(new ScheduledEntry(t.pos().asLong(), BuiltInRegistries.BLOCK.getId(t.type()), false,
						(int) ScheduleMath.remaining(t.triggerTick(), snapshot.gameTime()), t.priority().getValue()));
			}
			for (TickSnap<Fluid> t : snapshot.fluids()) {
				schedules.add(new ScheduledEntry(t.pos().asLong(), BuiltInRegistries.FLUID.getId(t.type()), true,
						(int) ScheduleMath.remaining(t.triggerTick(), snapshot.gameTime()), t.priority().getValue()));
			}
		}
		schedules.sort(Comparator.comparingInt(ScheduledEntry::remaining).thenComparingLong(ScheduledEntry::pos));
		int total = schedules.size();
		List<ScheduledEntry> shown = total > TickView.MAX_SCHEDULES ? List.copyOf(schedules.subList(0, TickView.MAX_SCHEDULES)) : schedules;
		return new TickView(tick, live, unchanged, neighborQuiet, shapeQuiet, dropped, total, events, pending, shown, buds);
	}

	/**
	 * いま見ている tick（カーソルの位置）の通電・方向のデータ（段 7）。frame には持たず、今の世界から計算する
	 * （なぞる・戻す・シークのあと、世界はカーソルの tick の状態そのものなので）。
	 */
	public PowerView powerView(ServerLevel level) {
		List<PowerEntry> all = PowerScan.scan(level, rangeChunks(level));
		return new PowerView(tick, all.size(), PowerMath.sortedAndLimited(all, PowerMath.MAX_ENTRIES));
	}

	/** トラックの点: 記録の新しい側 {@link TrackPayload#MAX_FRAMES} frame のうち、印のあるもの。 */
	public TrackPayload trackMarks() {
		int start = Math.max(0, frames.size() - TrackPayload.MAX_FRAMES);
		List<long[]> found = new ArrayList<>();
		for (int i = start; i < frames.size(); i++) {
			ChangeFrame frame = frames.get(i);
			if (frame.marks == 0) {
				continue;
			}
			long[] last = found.isEmpty() ? null : found.get(found.size() - 1);
			if (last != null && last[0] == frame.tickAfter) {
				last[1] |= frame.marks;
			} else {
				found.add(new long[] {frame.tickAfter, frame.marks});
			}
		}
		long[] ticks = new long[found.size()];
		int[] marks = new int[found.size()];
		for (int i = 0; i < ticks.length; i++) {
			ticks[i] = found.get(i)[0];
			marks[i] = (int) found.get(i)[1];
		}
		return new TrackPayload(ticks, marks);
	}

	/** 停止中に、カーソルの frame・積んでいる編集が変わったときだけ、各プレイヤーのディメンションの出来事を送る。 */
	private void sendEventsIfChanged() {
		if (!server.tickRateManager().isFrozen()) {
			// 進行中は送らない（再開したあと、止めたときに送り直す）
			eventsSent = false;
			return;
		}
		ChangeFrame frame = cursorFrame();
		int pending = frames.atTip() ? open.entries() + (dirty.isEmpty() ? 0 : 1) : 0;
		if (eventsSent && frame == lastEventsFrame && pending == lastEventsPending) {
			return;
		}
		eventsSent = true;
		lastEventsFrame = frame;
		lastEventsPending = pending;
		sendEvents(server.getPlayerList().getPlayers());
	}

	private void sendEvents(List<ServerPlayer> players) {
		Map<ResourceKey<Level>, TickEventsPayload> byDimension = new HashMap<>();
		Map<ResourceKey<Level>, PowerPayload> powerByDimension = new HashMap<>();
		for (ServerPlayer player : players) {
			ServerLevel level = player.level();
			if (ServerPlayNetworking.canSend(player, TickEventsPayload.TYPE)) {
				ServerPlayNetworking.send(player, byDimension.computeIfAbsent(level.dimension(),
						k -> TickEventsPayload.of(view(level))));
			}
			if (ServerPlayNetworking.canSend(player, PowerPayload.TYPE)) {
				ServerPlayNetworking.send(player, powerByDimension.computeIfAbsent(level.dimension(),
						k -> PowerPayload.of(powerView(level))));
			}
		}
	}

	/** トラックの点を、停止中に、変わっていれば間引いて（10 サーバー tick に 1 回まで）送る。 */
	private void sendTrackIfNeeded() {
		if (!marksDirty || !server.tickRateManager().isFrozen()) {
			return;
		}
		int now = server.getTickCount();
		if (lastTrackSentTick != Integer.MIN_VALUE && now - lastTrackSentTick < TRACK_INTERVAL_TICKS) {
			return;
		}
		marksDirty = false;
		lastTrackSentTick = now;
		TrackPayload payload = trackMarks();
		for (ServerPlayer player : server.getPlayerList().getPlayers()) {
			if (ServerPlayNetworking.canSend(player, TrackPayload.TYPE)) {
				ServerPlayNetworking.send(player, payload);
			}
		}
	}

	// ---- 設定の反映・クライアントへの通知 ----

	/** 記録の長さが変わったとき。縮めたら古い側から捨てる。 */
	public void onConfigChanged() {
		for (ChangeFrame evicted : frames.setCapacity(StepConfig.get().history())) {
			FrameCost.release(ledger, evicted);
			marksDirty = true;
		}
		// 上限が変わったので「上限で短くなった」の印は付け直す（まだ超えていれば trimToLimit が立てる）
		limited = false;
		trimToLimit();
		sendStatusIfChanged();
	}

	private StatusPayload status() {
		return new StatusPayload(frames.size(), frames.future(), frames.capacity(), tick, oldestTick(), tip(), limited,
				clock.mode().id(), clock.speedIndex());
	}

	/** 再生の時計の状態・速度が変わったときなどに、変化があればクライアントへ送る。 */
	public void refreshStatus() {
		sendStatusIfChanged();
	}

	private void sendStatusIfChanged() {
		StatusPayload status = status();
		if (status.equals(lastSent)) {
			return;
		}
		lastSent = status;
		for (ServerPlayer player : server.getPlayerList().getPlayers()) {
			send(player, status);
		}
	}

	/** 参加したプレイヤーへ今の値を送る。 */
	public void sendStatus(ServerPlayer player) {
		send(player, status());
		// 出来事・トラックの点は、停止中の次の tick の終わりに全員へ送り直す
		eventsSent = false;
		marksDirty = true;
		lastTrackSentTick = Integer.MIN_VALUE;
	}

	private static void send(ServerPlayer player, StatusPayload status) {
		if (ServerPlayNetworking.canSend(player, StatusPayload.TYPE)) {
			ServerPlayNetworking.send(player, status);
		}
	}
}
