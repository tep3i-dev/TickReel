package io.github.tep3idev.tickreel;

import net.minecraft.commands.CommandPermissionLevels;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.ServerTickRateManager;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.PermissionSet;

import io.github.tep3idev.tickreel.history.StepRecorder;

/** サーバー側で tick manager（vanilla の /tick freeze・/tick step と同じもの）と記録の巻き戻しを操作する。 */
public final class StepControl {
	private StepControl() {
	}

	/** 戻す操作の結果。 */
	public enum BackKind {
		/** 求めた tick 数だけ戻せた */
		OK,
		/** 記録が尽きて、求めた数より少なく戻した */
		EXHAUSTED,
		/** 戻せる記録が無かった */
		EMPTY,
		NOT_FROZEN,
		/** tick を進めている最中 */
		STEPPING,
		/** 記録していない（専用サーバーなど） */
		UNAVAILABLE
	}

	public record BackResult(BackKind kind, int done) {
		public boolean failed() {
			return kind != BackKind.OK && kind != BackKind.EXHAUSTED;
		}

		public Component message() {
			return switch (kind) {
				case OK -> Component.translatable("tickreel.msg.back_ok", done);
				case EXHAUSTED -> Component.translatable("tickreel.msg.back_exhausted", done);
				case EMPTY -> Component.translatable("tickreel.msg.back_empty");
				case NOT_FROZEN -> Component.translatable("tickreel.msg.not_frozen");
				case STEPPING -> Component.translatable("tickreel.msg.back_stepping");
				case UNAVAILABLE -> Component.translatable("tickreel.msg.back_unavailable");
			};
		}
	}

	/** 停止・再開の結果。再開したときに未来の記録を捨てた数（捨てていなければ 0）を持つ。 */
	public record ToggleResult(boolean frozen, int discarded) {
		public Component message() {
			if (frozen) {
				return Component.translatable("tickreel.msg.frozen");
			}
			return discarded > 0
					? Component.translatable("tickreel.msg.resumed_branched", discarded)
					: Component.translatable("tickreel.msg.resumed");
		}
	}

	/** 分岐の結果。 */
	public enum BranchKind {
		/** 未来の記録を捨てた */
		OK,
		/** 捨てる未来の記録が無かった（カーソルがすでに先端） */
		NOTHING,
		/** 記録していない（専用サーバーなど） */
		UNAVAILABLE
	}

	public record BranchResult(BranchKind kind, int discarded) {
		public boolean failed() {
			return kind == BranchKind.UNAVAILABLE;
		}

		public Component message() {
			return switch (kind) {
				case OK -> Component.translatable("tickreel.msg.branch_ok", discarded);
				case NOTHING -> Component.translatable("tickreel.msg.branch_nothing");
				case UNAVAILABLE -> Component.translatable("tickreel.msg.back_unavailable");
			};
		}
	}

	/** vanilla の /tick と同じ水準（チート許可）。 */
	public static boolean hasPermission(PermissionSet permissions) {
		return CommandPermissionLevels.LEVEL_ADMINS.check(permissions);
	}

	/**
	 * 停止と再開を切り替える。再開するときにカーソルが記録の先端より手前なら、未来の記録を捨ててから進める
	 * （そのまま進めると、なぞる記録と実際の計算が食い違うため）。
	 */
	public static ToggleResult toggleFreeze(MinecraftServer server) {
		stopClock(server);
		ServerTickRateManager manager = server.tickRateManager();
		boolean freeze = !manager.isFrozen();
		int discarded = 0;
		if (!freeze) {
			StepRecorder recorder = StepRecorder.current();
			if (recorder != null) {
				discarded = recorder.branch();
			}
		}
		manager.setFrozen(freeze);
		return new ToggleResult(freeze, discarded);
	}

	/**
	 * 停止中だけ n tick 進める。停止中でなければ false。
	 * カーソルが記録の先端より手前なら、先端までは記録をなぞる（tick を回さず、変わった後の値を書き戻す）。
	 * 先端より先へ進む分（なぞり切ってもなお残る tick 数）だけ、実際に tick を回す。
	 */
	public static boolean step(MinecraftServer server, int steps) {
		stopClock(server);
		ServerTickRateManager manager = server.tickRateManager();
		if (!manager.isFrozen()) {
			return false;
		}
		int remaining = StepMath.clampSteps(steps);
		StepRecorder recorder = StepRecorder.current();
		if (recorder != null && !manager.isSteppingForward()) {
			remaining -= recorder.replay(remaining);
		}
		if (remaining > 0) {
			manager.stepGameIfPaused(remaining);
		}
		return true;
	}

	/** 分岐: いまのカーソルより未来の記録を捨てて、次の前進から実際に計算する。 */
	public static BranchResult branch(MinecraftServer server) {
		stopClock(server);
		StepRecorder recorder = StepRecorder.current();
		if (recorder == null) {
			return new BranchResult(BranchKind.UNAVAILABLE, 0);
		}
		int discarded = recorder.branch();
		return new BranchResult(discarded > 0 ? BranchKind.OK : BranchKind.NOTHING, discarded);
	}

	/** 停止中だけ n tick 戻す。 */
	public static BackResult back(MinecraftServer server, int steps) {
		stopClock(server);
		ServerTickRateManager manager = server.tickRateManager();
		if (!manager.isFrozen()) {
			return new BackResult(BackKind.NOT_FROZEN, 0);
		}
		if (manager.isSteppingForward()) {
			return new BackResult(BackKind.STEPPING, 0);
		}
		StepRecorder recorder = StepRecorder.current();
		if (recorder == null) {
			return new BackResult(BackKind.UNAVAILABLE, 0);
		}
		int requested = StepMath.clampBack(steps);
		int done = recorder.rewind(requested);
		BackKind kind = done == requested ? BackKind.OK : done == 0 ? BackKind.EMPTY : BackKind.EXHAUSTED;
		return new BackResult(kind, done);
	}

	// ---- 再生の時計（段 4）----

	/** 再生・逆再生・停止・速度・シークの結果。 */
	public enum ClockKind {
		OK,
		/** 逆再生しようとしたが、すでに一番古い記録にいる */
		AT_OLDEST,
		/** 目標が記録の範囲より前だったので、一番古い位置まで動いた */
		CLAMPED,
		/** すでにその tick にいる */
		SAME,
		NOT_FROZEN,
		/** tick を進めている最中 */
		STEPPING,
		/** 記録していない（専用サーバーなど） */
		UNAVAILABLE
	}

	public record ClockResult(ClockKind kind, Component ok) {
		public boolean failed() {
			return kind == ClockKind.NOT_FROZEN || kind == ClockKind.STEPPING || kind == ClockKind.UNAVAILABLE
					|| kind == ClockKind.AT_OLDEST;
		}

		public Component message() {
			return switch (kind) {
				case OK, CLAMPED, SAME -> ok;
				case AT_OLDEST -> Component.translatable("tickreel.msg.at_oldest");
				case NOT_FROZEN -> Component.translatable("tickreel.msg.not_frozen");
				case STEPPING -> Component.translatable("tickreel.msg.back_stepping");
				case UNAVAILABLE -> Component.translatable("tickreel.msg.back_unavailable");
			};
		}
	}

	/** 再生の時計を止める（手動のコマ送り・分岐・編集・再開の前に呼ぶ）。動いていなければ何もしない。 */
	public static void stopClock(MinecraftServer server) {
		StepRecorder recorder = StepRecorder.current();
		if (recorder != null && recorder.clock().mode() != PlaybackClock.Mode.STOPPED) {
			recorder.clock().stop();
			recorder.refreshStatus();
		}
	}

	/** 再生（前へ）。停止中だけ。先端を越えても、実際に計算しながら続ける。 */
	public static ClockResult play(MinecraftServer server) {
		return startClock(server, PlaybackClock.Mode.FORWARD);
	}

	/** 逆再生。停止中だけ。一番古い記録に着いたら自動で止まる。 */
	public static ClockResult reverse(MinecraftServer server) {
		return startClock(server, PlaybackClock.Mode.REVERSE);
	}

	private static ClockResult startClock(MinecraftServer server, PlaybackClock.Mode mode) {
		ClockResult failure = checkPlayable(server, false);
		if (failure != null) {
			return failure;
		}
		StepRecorder recorder = StepRecorder.current();
		if (mode == PlaybackClock.Mode.REVERSE && recorder.atOldest()) {
			recorder.clock().stop();
			recorder.refreshStatus();
			return new ClockResult(ClockKind.AT_OLDEST, null);
		}
		recorder.clock().start(mode);
		recorder.refreshStatus();
		String speed = PlaybackClock.format(recorder.clock().speedIndex());
		return new ClockResult(ClockKind.OK, Component.translatable(
				mode == PlaybackClock.Mode.FORWARD ? "tickreel.msg.play" : "tickreel.msg.reverse", speed));
	}

	/** 再生・逆再生を止める（世界は停止のまま）。 */
	public static ClockResult pause(MinecraftServer server) {
		StepRecorder recorder = StepRecorder.current();
		if (recorder == null) {
			return new ClockResult(ClockKind.UNAVAILABLE, null);
		}
		boolean was = recorder.clock().mode() != PlaybackClock.Mode.STOPPED;
		stopClock(server);
		return new ClockResult(ClockKind.OK, Component.translatable(was
				? "tickreel.msg.pause" : "tickreel.msg.pause_idle"));
	}

	/** 再生速度の段階（0〜6）を決める。再生中でもよい。 */
	public static ClockResult setSpeed(MinecraftServer server, int index) {
		StepRecorder recorder = StepRecorder.current();
		if (recorder == null) {
			return new ClockResult(ClockKind.UNAVAILABLE, null);
		}
		recorder.clock().setSpeedIndex(index);
		recorder.refreshStatus();
		return new ClockResult(ClockKind.OK, Component.translatable("tickreel.msg.speed",
				PlaybackClock.format(recorder.clock().speedIndex())));
	}

	/**
	 * 目標の論理 tick へ動く（絶対）。停止中だけ。
	 * 記録の範囲内は、なぞる・戻すで一気にそこまで。先端より先は、先端までなぞってから、残りを実際に tick を回して進める
	 * （実際の tick は vanilla の step なので、着くまで少しかかる）。目標が記録の範囲より前なら一番古い位置まで。
	 * STEP_FORWARD / STEP_BACK（相対の n tick）と違い、編集だけのフレーム（tick が進まない）を挟んでも目標の tick で止まる。
	 */
	public static ClockResult seek(MinecraftServer server, long target) {
		ClockResult failure = checkPlayable(server, true);
		if (failure != null) {
			return failure;
		}
		StepRecorder recorder = StepRecorder.current();
		stopClock(server);
		long oldest = recorder.oldestTick();
		boolean clamped = target < oldest;
		long goal = Math.max(target, oldest);
		long now = recorder.tick();
		if (goal == now) {
			return new ClockResult(clamped ? ClockKind.CLAMPED : ClockKind.SAME,
					Component.translatable("tickreel.msg.seek_same", now));
		}
		if (goal < now) {
			recorder.rewindToTick(goal);
			return new ClockResult(clamped ? ClockKind.CLAMPED : ClockKind.OK,
					Component.translatable(clamped ? "tickreel.msg.seek_clamped" : "tickreel.msg.seek_ok", recorder.tick()));
		}
		long tip = recorder.tip();
		if (goal <= tip) {
			recorder.replayToTick(goal);
			return new ClockResult(ClockKind.OK, Component.translatable("tickreel.msg.seek_ok", recorder.tick()));
		}
		recorder.replayToTick(tip);
		int compute = StepMath.clampSteps((int) Math.min(goal - recorder.tick(), StepMath.MAX_STEPS));
		server.tickRateManager().stepGameIfPaused(compute);
		return new ClockResult(ClockKind.OK, Component.translatable("tickreel.msg.seek_computing", goal, compute));
	}

	/** 再生・シークの前提（停止中・実際に進めている最中でない・記録がある）を確かめる。問題が無ければ null。 */
	private static ClockResult checkPlayable(MinecraftServer server, boolean seek) {
		ServerTickRateManager manager = server.tickRateManager();
		if (!manager.isFrozen()) {
			return new ClockResult(ClockKind.NOT_FROZEN, null);
		}
		if (StepRecorder.current() == null) {
			return new ClockResult(ClockKind.UNAVAILABLE, null);
		}
		if (seek && manager.isSteppingForward()) {
			return new ClockResult(ClockKind.STEPPING, null);
		}
		return null;
	}

	/**
	 * END_SERVER_TICK ごとに 1 回（記録の frame を閉じたあと）。停止中もサーバー tick は回るので、ここで時計を進める。
	 * 動かす frame が 1 つ出たら、記録の範囲内なら記録をなぞり（前）・戻し（逆）、先端の先なら実際に 1 tick 計算する。
	 * vanilla の step が終わるまでは次を出さない（1 サーバー tick に 1 回を超えて実際の tick を回さない）。
	 */
	public static void onServerTickEnd(MinecraftServer server) {
		StepRecorder recorder = StepRecorder.current();
		if (recorder == null) {
			return;
		}
		PlaybackClock clock = recorder.clock();
		if (clock.mode() == PlaybackClock.Mode.STOPPED) {
			return;
		}
		ServerTickRateManager manager = server.tickRateManager();
		if (!manager.isFrozen()) {
			// /tick unfreeze など、こちらを通らずに再開された
			clock.stop();
			recorder.refreshStatus();
			return;
		}
		if (manager.isSteppingForward()) {
			return;
		}
		switch (clock.tick(recorder.atOldest())) {
			case BACK -> {
				recorder.rewind(1);
				clock.settle(recorder.atOldest());
			}
			case FORWARD -> {
				if (!recorder.atTip()) {
					recorder.replay(1);
				} else {
					manager.stepGameIfPaused(1);
				}
			}
			case NONE -> {
			}
		}
		recorder.refreshStatus();
	}

	/** キーからの操作を実行して、結果を操作したプレイヤーのアクションバーに出す。 */
	public static void handle(ServerPlayer player, StepPayload payload) {
		if (!hasPermission(player.permissions())) {
			player.sendSystemMessage(Component.translatable("tickreel.msg.no_permission"), true);
			return;
		}
		StepAction action = StepAction.fromId(payload.action());
		if (action == null) {
			return;
		}
		MinecraftServer server = player.level().getServer();
		switch (action) {
			case TOGGLE_FREEZE -> player.sendSystemMessage(toggleFreeze(server).message(), true);
			case STEP_FORWARD -> {
				int steps = StepMath.clampSteps(payload.count());
				player.sendSystemMessage(step(server, steps)
						? Component.translatable("tickreel.msg.stepped", steps)
						: Component.translatable("tickreel.msg.not_frozen"), true);
			}
			case STEP_BACK -> player.sendSystemMessage(back(server, payload.count()).message(), true);
			case BRANCH -> player.sendSystemMessage(branch(server).message(), true);
			case PLAY -> player.sendSystemMessage(play(server).message(), true);
			case REVERSE -> player.sendSystemMessage(reverse(server).message(), true);
			case PAUSE -> player.sendSystemMessage(pause(server).message(), true);
			case SET_SPEED -> player.sendSystemMessage(setSpeed(server, payload.count()).message(), true);
			case SEEK -> player.sendSystemMessage(seek(server, payload.target()).message(), true);
		}
	}
}
