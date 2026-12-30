package io.github.tep3idev.tickreel.gametest;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;

import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.minecraft.core.BlockPos;

import io.github.tep3idev.tickreel.DisplayMode;
import io.github.tep3idev.tickreel.StepConfig;
import io.github.tep3idev.tickreel.client.OverlayProbe;
import io.github.tep3idev.tickreel.history.StepRecorder;

/**
 * gametest の共通の補助（ログの行の印つきの確認・記録の読み取り・1 tick 進める/なぞる）。
 * 各 gametest に複製されていた同じ関数のうち、新しい gametest から使い始めたもの。既存の gametest は複製のまま
 * （移行は別の機会。挙動は変えない）。
 */
final class GameTestSupport {
	private final String tag;

	GameTestSupport(String tag) {
		this.tag = tag;
	}

	void log(String message) {
		System.out.println(tag + message);
	}

	void check(String name, boolean ok) {
		System.out.println(tag + (ok ? "OK   " : "FAIL ") + name);
		if (!ok) {
			throw new AssertionError("check failed: " + name);
		}
	}

	/** 繰り返しの中で使う確認。成功したときは何も出さず、失敗したときだけ出して例外。 */
	void verify(String name, boolean ok) {
		if (!ok) {
			check(name, false);
		}
	}

	/** 2 つのリストが同じであること。違えば差を出して例外。 */
	<T> void assertSame(String name, List<T> expected, List<T> actual) {
		assertSame(name, expected, actual, false);
	}

	/** 繰り返しの中で使う assertSame。成功したときは何も出さない。 */
	<T> void assertSameQuiet(String name, List<T> expected, List<T> actual) {
		assertSame(name, expected, actual, true);
	}

	private <T> void assertSame(String name, List<T> expected, List<T> actual, boolean quiet) {
		if (expected.equals(actual)) {
			if (!quiet) {
				System.out.println(tag + "OK   " + name + " (" + expected.size() + " entries)");
			}
			return;
		}
		List<T> missing = new ArrayList<>(expected);
		missing.removeAll(actual);
		List<T> extra = new ArrayList<>(actual);
		extra.removeAll(expected);
		System.out.println(tag + "FAIL " + name);
		missing.forEach(s -> System.out.println(tag + "  expected only: " + s));
		extra.forEach(s -> System.out.println(tag + "  actual only:   " + s));
		throw new AssertionError("state mismatch: " + name);
	}

	static StepRecorder recorder() {
		StepRecorder recorder = StepRecorder.current();
		if (recorder == null) {
			throw new AssertionError("recorder is not installed");
		}
		return recorder;
	}

	static <T> T onRecorder(TestServerContext server, Function<StepRecorder, T> fn) {
		return server.computeOnServer(s -> fn.apply(recorder()));
	}

	static long tick(TestServerContext server) {
		return onRecorder(server, StepRecorder::tick);
	}

	static long tip(TestServerContext server) {
		return onRecorder(server, StepRecorder::tip);
	}

	static int rewound(TestServerContext server) {
		return onRecorder(server, StepRecorder::rewoundTicks);
	}

	static long gameTime(TestServerContext server) {
		return server.computeOnServer(s -> s.overworld().getGameTime());
	}

	/** プレイヤーを難易度ピースフル・時刻と天候の固定・op にする。世界を作った直後に呼ぶ。 */
	static void prepareWorld(ClientGameTestContext context, TestServerContext server) {
		server.runCommand("difficulty peaceful");
		server.runCommand("gamerule advance_time false");
		server.runCommand("gamerule advance_weather false");
		context.waitTicks(20);
		server.runOnServer(s -> s.getPlayerList()
				.op(new net.minecraft.server.players.NameAndId(s.getPlayerList().getPlayers().get(0).getGameProfile())));
		context.waitTicks(5);
	}

	static void setGuiScale(ClientGameTestContext context, int scale) {
		// OptionInstance#set が値の更新のコールバック（画面の大きさの再計算）を呼ぶ
		context.runOnClient(mc -> mc.options.guiScale().set(scale));
		context.waitTicks(3);
	}

	static void setLanguage(ClientGameTestContext context, String code) {
		context.runOnClient(mc -> {
			mc.options.languageCode = code;
			mc.getLanguageManager().setSelected(code);
		});
		java.util.concurrent.CompletableFuture<Void> reload = context.computeOnClient(net.minecraft.client.Minecraft::reloadResourcePacks);
		// 読み込みが終わり、読み込み中の画面（Mojang のロゴ）が消えるまで待つ。残ると写真にも、後の Alt の操作にも掛かる
		for (int i = 0; i < 600 && !reload.isDone(); i++) {
			context.waitTick();
		}
		context.waitTicks(80);
	}

	/**
	 * 撮影。サーバーのコマンドの返事（チャット）が画面に残らないよう、直前に消す。
	 * <p>
	 * {@code context.takeScreenshot} は使わない。あれは {@code gameRenderer.render()} を単独で呼ぶが、vanilla の Gizmo（枠・文字）は
	 * {@code Minecraft#renderFrame} の中でだけ集める仕組み（{@code LevelRenderer#collectPerFrameRenderThreadGizmos}）で、その外では
	 * 捨てられる。そのため世界の枠が写らない・前に集めた古い枠が写る、ということが起きていた（段 6 コミット 3 で原因を確認）。
	 * ここでは同じ手順を、Gizmo を集める範囲の中で行う。
	 */
	static void shot(ClientGameTestContext context, String name) {
		context.runOnClient(mc -> mc.gui.hud.getChat().clearMessages(false));
		context.waitTicks(3);
		java.nio.file.Path dir = net.fabricmc.loader.api.FabricLoader.getInstance().getGameDir().resolve("screenshots");
		java.util.concurrent.CompletableFuture<Void> done = context.computeOnClient(mc -> {
			java.util.concurrent.CompletableFuture<Void> future = new java.util.concurrent.CompletableFuture<>();
			net.minecraft.client.DeltaTracker delta = mc.getDeltaTracker();
			try (net.minecraft.gizmos.Gizmos.TemporaryCollection ignored = mc.levelRenderer.collectPerFrameRenderThreadGizmos()) {
				mc.gameRenderer.update(delta);
				mc.gameRenderer.extract(delta, true);
				mc.gameRenderer.render();
			}
			com.mojang.blaze3d.systems.RenderSystem.getDevice().createCommandEncoder().submit();
			net.minecraft.client.Screenshot.takeScreenshot(mc.gameRenderer.mainRenderTarget(), image -> {
				try (image) {
					java.nio.file.Files.createDirectories(dir);
					image.writeToFile(dir.resolve(name + ".png"));
					future.complete(null);
				} catch (Throwable e) {
					future.completeExceptionally(e);
				}
			});
			return future;
		});
		while (!done.isDone()) {
			context.waitTick();
		}
		done.join();
	}

	/**
	 * 撮影用の世界を準備して、回路を建てる原点を返す。プレイヤーはスペクテイターにする
	 * （腕・体力・ホットバー・見ているブロックの枠が写らず、空中に立てる）。
	 */
	static BlockPos prepareShotWorld(ClientGameTestContext context, TestServerContext server) {
		prepareWorld(context, server);
		server.runCommand("gamemode spectator @p");
		server.runCommand("gamerule random_tick_speed 0");
		server.runCommand("treel config radius 4");
		server.runCommand("treel config history 600");
		server.runCommand("treel config memory 256");
		context.waitTicks(3);
		return server.computeOnServer(s -> s.getPlayerList().getPlayers().get(0).blockPosition()).offset(0, 0, 8);
	}

	/** 建て終わった回路を落ち着かせてから止め、1 tick 進めて記録の起点を作る。 */
	static void freeze(ClientGameTestContext context, TestServerContext server) {
		context.waitTicks(20);
		server.runCommand("treel freeze");
		context.waitTicks(5);
		stepOne(context, server);
	}

	/** 目の位置から見る点の方を向く。camera は {目の x, y, z, 見る点の x, y, z}（どちらも原点からの相対）。 */
	static void look(TestServerContext server, BlockPos origin, double[] camera) {
		double dx = camera[3] - camera[0];
		double dy = camera[4] - camera[1];
		double dz = camera[5] - camera[2];
		double yaw = Math.toDegrees(Math.atan2(-dx, dz));
		double pitch = Math.toDegrees(Math.atan2(-dy, Math.hypot(dx, dz)));
		// tp は足の位置なので、目の高さ（1.62）を引く
		server.runCommand(String.format(Locale.ROOT, "tp @p %.2f %.2f %.2f %.1f %.1f",
				origin.getX() + camera[0], origin.getY() + camera[1] - 1.62, origin.getZ() + camera[2], yaw, pitch));
	}

	/** その表示で、いま世界に描いている数。 */
	static int drawn(ClientGameTestContext context, String mode) {
		return context.computeOnClient(mc -> OverlayProbe.drawn(mode));
	}

	/** 挙げた表示モードだけを入れる。 */
	static void only(DisplayMode... modes) {
		List<DisplayMode> on = List.of(modes);
		for (DisplayMode mode : DisplayMode.values()) {
			StepConfig.get().setMode(mode, on.contains(mode));
		}
	}

	static void defaultModes() {
		for (DisplayMode mode : DisplayMode.values()) {
			StepConfig.get().setMode(mode, mode.defaultOn());
		}
	}

	/** 1 tick 実際に進めて、進み終わるまで待つ。 */
	static void stepOne(ClientGameTestContext context, TestServerContext server) {
		long t0 = gameTime(server);
		long tick0 = tick(server);
		server.runCommand("treel step");
		for (int i = 0; i < 60; i++) {
			context.waitTick();
			if (gameTime(server) > t0) {
				break;
			}
		}
		context.waitTicks(2);
		long t1 = gameTime(server);
		if (t1 != t0 + 1 || tick(server) != tick0 + 1) {
			throw new AssertionError("real step moved gameTime by " + (t1 - t0) + " and tick by " + (tick(server) - tick0));
		}
	}

	/** 1 tick なぞって進む（tick は回らない: gameTime が変わらず、論理 tick だけ 1 進む）。 */
	static void traceOne(ClientGameTestContext context, TestServerContext server) {
		long t0 = gameTime(server);
		long tick0 = tick(server);
		server.runCommand("treel step");
		context.waitTicks(3);
		if (gameTime(server) != t0 || tick(server) != tick0 + 1) {
			throw new AssertionError("trace step moved gameTime by " + (gameTime(server) - t0) + " and tick by " + (tick(server) - tick0));
		}
	}
}
