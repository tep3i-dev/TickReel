package io.github.tep3idev.tickreel;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.tree.LiteralCommandNode;

import net.minecraft.commands.CommandPermissionLevels;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.IntegerArgument;
import net.minecraft.commands.arguments.LongArgument;
import net.minecraft.network.chat.Component;

import io.github.tep3idev.tickreel.history.StepRecorder;
import io.github.tep3idev.tickreel.history.TickView;

/**
 * /treel freeze、/treel step [n]、/treel back [n]、/treel branch、/treel events [updates]、/treel play・reverse・pause・speed [値]・seek <tick>、/treel config [radius|history <n>|memory <MB>|corner <tl|tr|bl|br>]。
 * 権限は vanilla の /tick と同じ。
 */
public final class StepCommand {
	private StepCommand() {
	}

	public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
		LiteralCommandNode<CommandSourceStack> root = dispatcher.register(Commands.literal("treel")
				.requires(Commands.hasPermission(CommandPermissionLevels.LEVEL_ADMINS))
				.then(Commands.literal("freeze").executes(context -> freeze(context.getSource())))
				.then(Commands.literal("step")
						.executes(context -> step(context.getSource(), 1))
						.then(Commands.argument("n", IntegerArgument.integer(1, StepMath.MAX_STEPS))
								.executes(context -> step(context.getSource(),
										IntegerArgument.getInteger(context, "n")))))
				.then(Commands.literal("back")
						.executes(context -> back(context.getSource(), 1))
						.then(Commands.argument("n", IntegerArgument.integer(1, StepMath.MAX_STEPS))
								.executes(context -> back(context.getSource(),
										IntegerArgument.getInteger(context, "n")))))
				.then(Commands.literal("branch").executes(context -> branch(context.getSource())))
				.then(Commands.literal("events").executes(context -> events(context.getSource(), false))
						.then(Commands.literal("updates").executes(context -> events(context.getSource(), true))))
				.then(Commands.literal("play").executes(context -> clock(context.getSource(), StepControl.play(context.getSource().getServer()))))
				.then(Commands.literal("reverse").executes(context -> clock(context.getSource(), StepControl.reverse(context.getSource().getServer()))))
				.then(Commands.literal("pause").executes(context -> clock(context.getSource(), StepControl.pause(context.getSource().getServer()))))
				.then(speedCommand())
				.then(Commands.literal("seek")
						.then(Commands.argument("tick", LongArgument.longArg())
								.executes(context -> clock(context.getSource(),
										StepControl.seek(context.getSource().getServer(), LongArgument.getLong(context, "tick"))))))
				.then(Commands.literal("config")
						.executes(context -> showConfig(context.getSource()))
						.then(Commands.literal("radius")
								.then(Commands.argument("n", IntegerArgument.integer(1, StepMath.MAX_RADIUS))
										.executes(context -> setRadius(context.getSource(),
												IntegerArgument.getInteger(context, "n")))))
						.then(Commands.literal("history")
								.then(Commands.argument("n", IntegerArgument.integer(1, StepMath.MAX_HISTORY))
										.executes(context -> setHistory(context.getSource(),
												IntegerArgument.getInteger(context, "n")))))
						.then(Commands.literal("memory")
								.then(Commands.argument("mb", IntegerArgument.integer(StepMath.MIN_MEMORY_MB, StepMath.MAX_MEMORY_MB))
										.executes(context -> setMemory(context.getSource(),
												IntegerArgument.getInteger(context, "mb")))))
						.then(cornerCommand())));
		// 別名 /tickreel は同じ木を指す
		dispatcher.register(Commands.literal("tickreel")
				.requires(Commands.hasPermission(CommandPermissionLevels.LEVEL_ADMINS))
				.redirect(root));
	}

	/** /treel config corner <tl|tr|bl|br>（再生バーを置く隅。リテラルにして、文字列の引数型を使わない）。 */
	private static LiteralArgumentBuilder<CommandSourceStack> cornerCommand() {
		LiteralArgumentBuilder<CommandSourceStack> corner = Commands.literal("corner");
		for (BarCorner value : BarCorner.values()) {
			corner.then(Commands.literal(value.id()).executes(context -> setCorner(context.getSource(), value)));
		}
		return corner;
	}

	private static Component cornerName(BarCorner corner) {
		return Component.translatable("tickreel.corner." + corner.id());
	}

	private static int setCorner(CommandSourceStack source, BarCorner corner) {
		StepConfig.get().setBarCorner(corner);
		source.sendSuccess(() -> Component.translatable("tickreel.msg.config_corner", cornerName(corner)), false);
		return 1;
	}

	/** /treel speed [0.25|0.5|1|2|5|10|20]（段階のリテラル。小数の引数型を使わずに済ませる）。 */
	private static LiteralArgumentBuilder<CommandSourceStack> speedCommand() {
		LiteralArgumentBuilder<CommandSourceStack> speed = Commands.literal("speed")
				.executes(context -> showSpeed(context.getSource()));
		for (int i = 0; i < PlaybackClock.SPEED_COUNT; i++) {
			int index = i;
			speed.then(Commands.literal(PlaybackClock.format(i))
					.executes(context -> clock(context.getSource(), StepControl.setSpeed(context.getSource().getServer(), index))));
		}
		return speed;
	}

	private static int showSpeed(CommandSourceStack source) {
		StepRecorder recorder = StepRecorder.current();
		if (recorder == null) {
			source.sendFailure(Component.translatable("tickreel.msg.back_unavailable"));
			return 0;
		}
		source.sendSuccess(() -> Component.translatable("tickreel.msg.speed_now",
				PlaybackClock.format(recorder.clock().speedIndex())), false);
		return 1;
	}

	private static int clock(CommandSourceStack source, StepControl.ClockResult result) {
		if (result.failed()) {
			source.sendFailure(result.message());
			return 0;
		}
		source.sendSuccess(result::message, false);
		return 1;
	}

	/**
	 * /treel events: いま見ている tick の 1 tick 内の出来事（通し番号順）・予約の残り・BUD をチャットへ出す。確認用。
	 * /treel events updates: 記録した近隣更新・形の更新（何も起きなかったものも含む）を並べる。
	 */
	private static int events(CommandSourceStack source, boolean updates) {
		StepRecorder recorder = StepRecorder.current();
		if (recorder == null) {
			source.sendFailure(Component.translatable("tickreel.msg.back_unavailable"));
			return 0;
		}
		TickView view = recorder.view(source.getLevel());
		for (Component line : updates ? EventText.updateLines(view) : EventText.lines(view)) {
			source.sendSuccess(() -> line, false);
		}
		if (updates) {
			return (int) java.util.stream.Stream.concat(view.events().stream(), view.pending().stream())
					.filter(event -> event.kind().isUpdate()).count();
		}
		return view.events().size() + view.pending().size();
	}

	private static int freeze(CommandSourceStack source) {
		StepControl.ToggleResult result = StepControl.toggleFreeze(source.getServer());
		source.sendSuccess(result::message, true);
		return 1;
	}

	private static int branch(CommandSourceStack source) {
		StepControl.BranchResult result = StepControl.branch(source.getServer());
		if (result.failed()) {
			source.sendFailure(result.message());
			return 0;
		}
		source.sendSuccess(result::message, false);
		return result.discarded();
	}

	private static int step(CommandSourceStack source, int steps) {
		if (!StepControl.step(source.getServer(), steps)) {
			source.sendFailure(Component.translatable("tickreel.msg.not_frozen"));
			return 0;
		}
		source.sendSuccess(() -> Component.translatable("tickreel.msg.stepped", steps), false);
		return steps;
	}

	private static int back(CommandSourceStack source, int steps) {
		StepControl.BackResult result = StepControl.back(source.getServer(), steps);
		if (result.failed()) {
			source.sendFailure(result.message());
			return 0;
		}
		source.sendSuccess(result::message, false);
		return result.done();
	}

	private static int showConfig(CommandSourceStack source) {
		StepConfig config = StepConfig.get();
		source.sendSuccess(() -> Component.translatable("tickreel.msg.config",
				config.radius(), config.history(), config.memoryMb(), cornerName(config.barCorner())), false);
		return 1;
	}

	private static int setMemory(CommandSourceStack source, int megabytes) {
		StepConfig.get().setMemoryMb(megabytes);
		StepRecorder recorder = StepRecorder.current();
		if (recorder != null) {
			recorder.onConfigChanged();
		}
		source.sendSuccess(() -> Component.translatable("tickreel.msg.config_memory", StepConfig.get().memoryMb()), true);
		return 1;
	}

	private static int setRadius(CommandSourceStack source, int radius) {
		StepConfig.get().setRadius(radius);
		source.sendSuccess(() -> Component.translatable("tickreel.msg.config_radius", StepConfig.get().radius()), true);
		return 1;
	}

	private static int setHistory(CommandSourceStack source, int history) {
		StepConfig.get().setHistory(history);
		StepRecorder recorder = StepRecorder.current();
		if (recorder != null) {
			recorder.onConfigChanged();
		}
		source.sendSuccess(() -> Component.translatable("tickreel.msg.config_history", StepConfig.get().history()), true);
		return 1;
	}
}
