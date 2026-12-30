package io.github.tep3idev.tickreel.gametest;

import static io.github.tep3idev.tickreel.gametest.GameTestSupport.defaultModes;
import static io.github.tep3idev.tickreel.gametest.GameTestSupport.look;
import static io.github.tep3idev.tickreel.gametest.GameTestSupport.only;
import static io.github.tep3idev.tickreel.gametest.GameTestSupport.prepareShotWorld;
import static io.github.tep3idev.tickreel.gametest.GameTestSupport.setGuiScale;
import static io.github.tep3idev.tickreel.gametest.GameTestSupport.setLanguage;
import static io.github.tep3idev.tickreel.gametest.GameTestSupport.tick;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;
import java.util.function.IntFunction;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.PrioritizeChunkUpdates;
import net.minecraft.client.Screenshot;
import net.minecraft.core.BlockPos;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

import io.github.tep3idev.tickreel.BarCorner;
import io.github.tep3idev.tickreel.DisplayMode;
import io.github.tep3idev.tickreel.StepConfig;

/**
 * README の動画の撮影（./gradlew runClientGameTest -Pgametest=ReadmeVideoShot。指定なしでは流れない）。
 * 1920x1080・GUI 倍率 2 で、日本語と英語の 60fps の連番の PNG（video_ja_*.png・video_en_*.png）を
 * build/run/clientGameTest/screenshots/ に出す。mp4 には続けて {@code bash docs/make-video.sh} で変換する
 * （build や別の撮影を流すと PNG は消えるので、その前に）。
 * <p>
 * 画面録画ではなく、1 tick 進むごとに、tick の途中の 3 か所（部分 tick 0・1/3・2/3）を描く。ゲームは毎秒 20 tick なので
 * 60fps になる。3 枚を描き終わって画像を受け取るまでを 1 つのクライアントの処理の中で行い、撮っている間に tick が進まないようにする。
 * どのコマも実際の画面で、コマの間の補間や描き足しはしない。
 */
public class TickReelReadmeVideoShotTest implements FabricClientGameTest {
	private static final GameTestSupport T = new GameTestSupport("[tickreel-video] ");
	private static final int FRAMES_PER_TICK = 3;
	/** 撮り始める前に普段の速さで動かしておく tick（建てた直後の明るさの変化を落ち着かせる） */
	private static final int SETTLE_TICKS = 120;
	/** 記録の長さ。短くすると、再生バーのつまみが巻き戻しで大きく動く */
	private static final int HISTORY = 100;
	/** 閉じた戸を見せる tick */
	private static final int CLOSED_TICKS = 24;
	/** 普段の速さのまま、レバーを切ってから止めるまでの tick（戸が半分開いたところ） */
	private static final int MOVING_TICKS = 22;
	private static final int PAUSED_TICKS = 24;
	/** 1 tick 送りの回数。最後の tick のまま回り込むので、出来事（順番の番号）が多い tick で終わる回数にする */
	private static final int STEPS = 4;
	/** 1 tick 送りの後に見せる tick（0.3 秒） */
	private static final int STEP_HOLD_TICKS = 6;
	/** カメラが回り込んで戻るまでの tick（4 秒）と、いちばん回り込んだときの角度 */
	private static final int ORBIT_TICKS = 80;
	private static final double ORBIT_DEGREES = 30;
	/** 再生・逆再生の速さ（tick/秒） */
	private static final int PLAY_SPEED = 10;
	private static final int REWOUND_TICKS = 12;
	/** 開ききってから再生を止めるまでの tick と、最後に止めて見せる tick */
	private static final int AFTER_OPEN_TICKS = 4;
	private static final int END_TICKS = 20;

	@Override
	public void runTest(ClientGameTestContext context) {
		StepConfig config = StepConfig.get();
		config.setCompactBar(false);
		config.setBarCorner(BarCorner.BOTTOM_RIGHT);
		config.setLogFolded(false);
		context.getInput().resizeWindow(1920, 1080);
		setGuiScale(context, 2);
		// 戸が止まった直後の地形の組み直しが後のコマにずれ込むと、ブロックが一瞬消えて写る
		PrioritizeChunkUpdates chunkUpdates = context.computeOnClient(mc -> mc.options.prioritizeChunkUpdates().get());
		context.runOnClient(mc -> mc.options.prioritizeChunkUpdates().set(PrioritizeChunkUpdates.NEARBY));

		for (String code : new String[] {"ja_jp", "en_us"}) {
			setLanguage(context, code);
			video(context, code.substring(0, 2));
		}

		context.runOnClient(mc -> mc.options.prioritizeChunkUpdates().set(chunkUpdates));
		defaultModes();
		setLanguage(context, "ja_jp");
		setGuiScale(context, 0);
		context.getInput().resizeWindow(854, 480);
		context.waitTicks(5);
		T.log("ALL CHECKS PASSED");
	}

	private void video(ClientGameTestContext context, String lang) {
		try (TestSingleplayerContext world = context.worldBuilder().create();
				Film film = new Film(context, "video_" + lang)) {
			TestServerContext server = world.getServer();
			prepareShotWorld(context, server);
			server.runCommand("treel config history " + HISTORY);
			server.runCommand("treel speed " + PLAY_SPEED);
			double[] camera = TickReelReadmeShotTest.OVERVIEW_CAMERA;
			look(server, BlockPos.ZERO, camera);
			context.waitTicks(40);
			DemoCircuits.Door door = StudyCircuits.buildSacred3x3(context, server, BlockPos.ZERO);
			only(DisplayMode.ORDER, DisplayMode.SCHEDULE, DisplayMode.RANDOM, DisplayMode.BUD);
			context.waitTicks(SETTLE_TICKS);

			// 1. 普段の速さで戸が開く
			film.scene("normal speed");
			film.ticks(CLOSED_TICKS);
			long start = tick(server);
			DemoCircuits.pullLever(server, door);
			film.ticks(MOVING_TICKS);

			// 2. 途中で止める
			film.scene("freeze");
			server.runCommand("treel freeze");
			film.ticks(PAUSED_TICKS);
			T.check("frozen while the door is half way",
					server.computeOnServer(s -> s.tickRateManager().isFrozen() && !door.isOpen(s.overworld()) && !door.isClosed(s.overworld())));

			// 3. 1 tick ずつ
			film.scene("step");
			for (int i = 0; i < STEPS; i++) {
				long before = tick(server);
				server.runCommand("treel step");
				film.ticks(STEP_HOLD_TICKS);
				T.verify("stepped one tick", tick(server) == before + 1);
			}

			// 4. 止まった世界のまわりを回り込んで戻る
			film.scene("orbit");
			orbit(context, film, new Vec3(camera[3], camera[4], camera[5]));

			// 5. 動く前まで逆再生して、続けて開き切るまで再生する
			film.scene("reverse");
			server.runCommand("treel reverse");
			for (int i = 0; tick(server) > start; i++) {
				T.verify("reverse reaches the start", i < 200);
				film.ticks(1, () -> {
					if (tick(server) <= start) {
						server.runCommand("treel pause");
					}
				});
			}
			film.ticks(REWOUND_TICKS);
			T.check("reverse stops where the door was still closed",
					tick(server) == start && server.computeOnServer(s -> door.isClosed(s.overworld())));

			film.scene("play");
			server.runCommand("treel play");
			for (int i = 0, after = 0; after < AFTER_OPEN_TICKS; i++) {
				T.verify("play opens the door", i < 400);
				film.ticks(1);
				if (server.computeOnServer(s -> door.isOpen(s.overworld())) && !hasMovingPiston(server, door)) {
					after++;
				}
			}

			// 6. 最後に止める
			film.scene("end");
			server.runCommand("treel pause");
			film.ticks(END_TICKS);
			T.check("the door is open at the end", server.computeOnServer(s -> door.isOpen(s.overworld())));
		}
	}

	/** 見る点を通る縦の軸のまわりを回って戻る。始めと終わりと折り返しで速さが 0 になる。 */
	private static void orbit(ClientGameTestContext context, Film film, Vec3 target) {
		Pose from = context.computeOnClient(mc -> new Pose(mc.player.position(), mc.player.getYRot(), mc.player.getXRot()));
		int frames = ORBIT_TICKS * FRAMES_PER_TICK;
		film.camera = n -> {
			// 最後のコマ（n = frames - 1）で元の位置に戻る
			double degrees = ORBIT_DEGREES * (1 - Math.cos(2 * Math.PI * n / (frames - 1))) / 2;
			double a = Math.toRadians(degrees);
			double x = from.pos.x - target.x;
			double z = from.pos.z - target.z;
			Vec3 pos = new Vec3(target.x + x * Math.cos(a) - z * Math.sin(a), from.pos.y,
					target.z + x * Math.sin(a) + z * Math.cos(a));
			return new Pose(pos, (float) (from.yRot + degrees), from.xRot);
		};
		film.ticks(ORBIT_TICKS);
		film.camera = null;
	}

	private static boolean hasMovingPiston(TestServerContext server, DemoCircuits.Door door) {
		return server.computeOnServer(s -> BlockPos.betweenClosedStream(door.min(), door.max())
				.anyMatch(p -> s.overworld().getBlockState(p).is(Blocks.MOVING_PISTON)));
	}

	/** プレイヤー（カメラ）の足の位置と向き。 */
	private record Pose(Vec3 pos, float yRot, float xRot) {
	}

	/**
	 * 描画に渡す tick の途中の位置。vanilla の {@code DeltaTracker.Timer} と同じく、世界が止まっている間は、
	 * 止まる側（ブロックエンティティなど）には 1 を返す。
	 */
	private static DeltaTracker at(float partial, boolean frozen) {
		return new DeltaTracker() {
			@Override
			public float getGameTimeDeltaTicks() {
				return 1F / FRAMES_PER_TICK;
			}

			@Override
			public float getGameTimeDeltaPartialTick(boolean ignoreFrozenGame) {
				return !ignoreFrozenGame && frozen ? 1F : partial;
			}

			@Override
			public float getRealtimeDeltaTicks() {
				return 1F / FRAMES_PER_TICK;
			}
		};
	}

	/** 連番の PNG を書き出す。PNG の圧縮は別のスレッドに回す。 */
	private static final class Film implements AutoCloseable {
		private final ClientGameTestContext context;
		private final String prefix;
		private final Path dir = FabricLoader.getInstance().getGameDir().resolve("screenshots");
		private final ExecutorService writers = Executors.newFixedThreadPool(6);
		private final Semaphore queue = new Semaphore(24);
		private final List<CompletableFuture<Void>> written = new ArrayList<>();
		private int count;
		/** 入っている間は、{@link #ticks} の最初のコマからの番号で、コマごとのカメラの位置を決める */
		private IntFunction<Pose> camera;

		Film(ClientGameTestContext context, String prefix) {
			this.context = context;
			this.prefix = prefix;
			try {
				Files.createDirectories(dir);
			} catch (IOException e) {
				throw new AssertionError(e);
			}
		}

		/** 場面の始まりのコマの番号をログに残す。 */
		void scene(String name) {
			T.log(prefix + ": " + name + " from frame " + count);
		}

		void ticks(int ticks) {
			ticks(ticks, () -> {
			});
		}

		/** 1 tick 進むごとに 3 コマ撮る。afterTick は進んだ直後、撮る前に呼ぶ。 */
		void ticks(int ticks, Runnable afterTick) {
			for (int i = 0; i < ticks; i++) {
				context.waitTick();
				afterTick.run();
				int first = i * FRAMES_PER_TICK;
				for (NativeImage image : render(camera, first)) {
					write(image);
				}
			}
		}

		private List<NativeImage> render(IntFunction<Pose> camera, int first) {
			return context.computeOnClient(mc -> {
				mc.gui.hud.getChat().clearMessages(false);
				List<NativeImage> images = new ArrayList<>();
				boolean frozen = !mc.level.tickRateManager().runsNormally();
				// サーバーから届いたブロックの変化は、次の 1 回の描画では地形の組み直しが間に合わず、枠や文字だけが新しくなる。
				// 撮る前に 1 回描いて（この画像は使わない）、地形と枠がそろった画面を撮る
				draw(mc, at(0F, frozen));
				for (int k = 0; k < FRAMES_PER_TICK; k++) {
					if (camera != null) {
						Pose pose = camera.apply(first + k);
						mc.player.snapTo(pose.pos.x, pose.pos.y, pose.pos.z, pose.yRot, pose.xRot);
					}
					draw(mc, at((float) k / FRAMES_PER_TICK, frozen));
					Screenshot.takeScreenshot(mc.gameRenderer.mainRenderTarget(), images::add);
					RenderSystem.getDevice().createCommandEncoder().submit();
				}
				long deadline = System.nanoTime() + 10_000_000_000L;
				while (images.size() < FRAMES_PER_TICK) {
					if (System.nanoTime() > deadline) {
						throw new AssertionError("screenshot did not finish");
					}
					RenderSystem.executePendingTasks();
				}
				return images;
			});
		}

		/** {@link GameTestSupport#shot} と同じ手順（Gizmo を集める範囲の中で描く）。 */
		private static void draw(Minecraft mc, DeltaTracker delta) {
			try (Gizmos.TemporaryCollection ignored = mc.levelRenderer.collectPerFrameRenderThreadGizmos()) {
				mc.gameRenderer.update(delta);
				mc.gameRenderer.extract(delta, true);
				mc.gameRenderer.render();
			}
			RenderSystem.getDevice().createCommandEncoder().submit();
		}

		private void write(NativeImage image) {
			Path file = dir.resolve(String.format(Locale.ROOT, "%s_%05d.png", prefix, count++));
			queue.acquireUninterruptibly();
			written.add(CompletableFuture.runAsync(() -> {
				try (image) {
					image.writeToFile(file);
				} catch (IOException e) {
					throw new AssertionError(e);
				} finally {
					queue.release();
				}
			}, writers));
		}

		@Override
		public void close() {
			written.forEach(CompletableFuture::join);
			writers.shutdown();
			T.log(prefix + ": " + count + " frames");
		}
	}
}
