package io.github.tep3idev.tickreel.client;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.ToLongFunction;

import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelSubmitContext;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gizmos.CircleGizmo;
import net.minecraft.gizmos.GizmoProperties;
import net.minecraft.gizmos.GizmoStyle;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.gizmos.TextGizmo;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3fc;

import io.github.tep3idev.tickreel.DisplayMode;
import io.github.tep3idev.tickreel.FacingMarks;
import io.github.tep3idev.tickreel.OverlayMarks;
import io.github.tep3idev.tickreel.PosMath;
import io.github.tep3idev.tickreel.PowerLines;
import io.github.tep3idev.tickreel.PowerPayload;
import io.github.tep3idev.tickreel.StepConfig;
import io.github.tep3idev.tickreel.TickEventsPayload;
import io.github.tep3idev.tickreel.UpdateMarks;
import io.github.tep3idev.tickreel.history.BudEntry;
import io.github.tep3idev.tickreel.history.PowerEntry;
import io.github.tep3idev.tickreel.history.PowerMath;
import io.github.tep3idev.tickreel.history.ScheduledEntry;

/**
 * 世界に重ねる表示（停止中だけ・範囲内）。変化順（枠 + ①②③）・予約（あと n）・RT（緑の枠）・BUD（橙の枠 + 警告）・
 * 通電（ワイヤーの強さの数字と床の板・信号源の出力・動力を受けたブロックの枠）・方向（強い側 → 弱い側と部品の出力の向きの矢印）・
 * 更新（近隣更新 NC・形の更新 PP の出所 → 届いた先の矢印、ブロックイベントの輪）・向き（装置の向きの矢印と遅延の数字、オブザーバーが見ている面の印）。
 * 描き方は vanilla の Gizmos（デバッグ表示と同じ仕組み。{@link LevelRenderEvents#BEFORE_GIZMOS} の中で呼べば、そのフレームの
 * 描画に入る）。枠は {@link Gizmos#cuboid}、文字は {@link Gizmos#billboardText}（常にカメラを向く）。
 * 色は docs/ui-mock.html の凡例。見た目の決めごと（壁越しに見えるか・遠いものを省くか・文字の大きさ）は定数にしてある。
 * サーバーから届いた出来事（{@link TickEventsPayload}）が、いまの tick（status.tick）のものでないときは描かない。
 */
public final class WorldOverlay {
	/** カメラからこれより遠いブロックの印は描かない（文字が大きくなりすぎる・数が多すぎるため）。 */
	static final double MAX_DISTANCE = 32;
	/** 1 フレームに描く印の上限（ブロックの数）。 */
	static final int MAX_MARKERS = 300;
	/** 枠・文字を壁越しに見せるか（デバッグ表示と同じ「手前に出す」）。 */
	static final boolean BOX_ON_TOP = true;
	static final boolean TEXT_ON_TOP = true;

	/** 文字の影のずらし幅（ドット。縁取り 4 方向は、小さい文字のすき間が埋まって読めなくなったので影 1 つにした）。 */
	static final float OUTLINE_DOTS = 1.0f;
	/** 文字の色を白へ寄せる割合（0 = モードの色のまま、1 = 白）。 */
	static final float TEXT_LIGHTEN = 0.55f;
	/** 変化順の番号は、ほかの文字より大きく出す（この画面でいちばん読みたいもの）。 */
	static final float ORDER_SIZE = 1.3f;
	/** 文字の列の一番上（ブロックの中心から上へ。ブロックの上面は 0.5）。 */
	static final double LABEL_TOP = 0.46;
	/** 行と行の間（文字の大きさ scale の何倍か）。 */
	static final double LINE_GAP = 0.08;

	private static final int COLOR_ORDER = 0xFF000000 | DisplayMode.ORDER.rgb();
	private static final int COLOR_RANDOM = 0xFF000000 | DisplayMode.RANDOM.rgb();
	private static final int COLOR_BUD = 0xFF000000 | DisplayMode.BUD.rgb();
	private static final int COLOR_SCHEDULE = 0xFF000000 | DisplayMode.SCHEDULE.rgb();
	private static final int COLOR_SHADOW = 0xFF000000;
	private static final int COLOR_POWER = 0xFF000000 | DisplayMode.POWER.rgb();
	private static final int COLOR_DIRECTION = 0xFF000000 | DisplayMode.DIRECTION.rgb();
	/** 近隣更新（NC）・形の更新（PP）・ブロックイベントの色（docs/ui-mock.html の凡例）。 */
	private static final int COLOR_NC = 0xFF000000 | DisplayMode.FLOW.rgb();
	private static final int COLOR_PP = 0xFFC48BFF;
	private static final int COLOR_BLOCK_EVENT = 0xFF59A8FF;
	private static final int COLOR_FACING = 0xFF000000 | DisplayMode.FACING.rgb();
	/** 強さ 0 のワイヤーの数字（灰色）。 */
	private static final int COLOR_POWER_OFF = 0xFF9A9A9A;

	// ---- 通電・方向・更新の描き方の定数（見た目の調整はここ） ----

	/** 通電・方向・更新それぞれで 1 フレームに描く印（ブロック・矢印）の上限。近い順に残す。 */
	static final int MAX_POWER_MARKS = 300;
	static final int MAX_ARROWS = 300;
	static final int MAX_FLOWS = 300;
	/** 通電: 数字の列の一番下（ブロックの中心から。ブロックの下面は -0.5）。ワイヤーは床にあるので下に置く。 */
	static final double POWER_LABEL_BOTTOM = -0.46;
	/** 通電: 強さのあるワイヤーの下に敷く板（床に貼る薄い塗り）の厚さと、強さ 1・15 のときの塗りの濃さ（0〜255）。 */
	static final double WIRE_PLATE_HEIGHT = 0.05;
	static final int WIRE_PLATE_ALPHA_MIN = 0x28;
	static final int WIRE_PLATE_ALPHA_MAX = 0x70;
	/** 方向・更新の矢印の高さ（ブロックの下面から）。方向（部品・ワイヤー）は床に近く、更新はブロックの真ん中。 */
	static final double DIRECTION_ARROW_Y = 0.22;
	static final double FLOW_ARROW_Y = 0.5;
	/** 矢印の始点・終点（出所の中心から届いた先の中心までの距離のうち、どこからどこまで描くか）。 */
	static final double ARROW_START = 0.12;
	static final double ARROW_END = 0.74;
	/** NC と PP が同じ辺に重なるとき、横へずらす幅（ブロック）。NC は +、PP は −。 */
	static final double FLOW_SIDE_OFFSET = 0.11;
	/** 矢印の太さ（{@link ArrowShape} の倍率）。更新は往復が並ぶので細め。 */
	static final float DIRECTION_ARROW_SCALE = 1.15f;
	static final float FLOW_ARROW_SCALE = 0.8f;
	/** 何も起きなかった更新（注目するブロックに届いただけ）は、細く・薄く描く。 */
	static final float FLOW_QUIET_SCALE = 0.55f;
	static final int FLOW_QUIET_ALPHA = 0x90;
	/** 矢印の暗い縁。薄く描く矢印には付けない。 */
	static final int ARROW_OUTLINE = 0xB0101418;
	/** 遠い矢印は少しずつ太くする（この距離を超えたら比例。上限つき）。 */
	static final double ARROW_NEAR = 8;
	static final double ARROW_MAX_GROW = 1.8;
	/** 全方向へ出す信号源（トーチ・レバー）の「放射」の輪の半径。 */
	static final float RADIATE_RADIUS = 0.3f;
	/** ブロックイベントの輪（予約・実行）と、出所不明の NC の輪の半径。 */
	static final float RING_RUN_RADIUS = 0.4f;
	static final float RING_QUEUED_RADIUS = 0.3f;
	static final float RING_UNKNOWN_RADIUS = 0.2f;
	static final int RING_QUEUED_ALPHA = 0xA0;
	/** 向き: 1 フレームに描く装置の上限（近い順）。矢印の位置は {@link FacingMarks}。 */
	static final int MAX_FACINGS = 300;
	static final float FACING_ARROW_SCALE = 1.0f;
	static final float FACING_LABEL_SIZE = 1.3f;
	static final float FACING_DELAY_SIZE = 1.0f;
	/** オブザーバーが見ている面の印（面に沿った輪と中心の点）。 */
	static final float WATCH_RING_RADIUS = 0.16f;
	static final float WATCH_DOT_SIZE = 7.0f;

	private static TickEventsPayload cachedFor;
	private static List<OverlayMarks.Marker> cachedMarkers = List.of();
	/** 直近のフレームで描いた印の数（モードごと。gametest が読む）。 */
	private static volatile int[] lastCounts = new int[DisplayMode.values().length];
	private static volatile Map<DisplayMode, Set<Long>> lastPositions = Map.of();

	private WorldOverlay() {
	}

	public static void register() {
		LevelRenderEvents.BEFORE_GIZMOS.register(WorldOverlay::onGizmos);
	}

	static int lastCount(DisplayMode mode) {
		return lastCounts[mode.ordinal()];
	}

	private static PowerPayload cachedPowerFor;
	private static PowerLines.Result cachedLines = new PowerLines.Result(List.of(), List.of(), List.of());
	private static TickEventsPayload cachedUpdatesFor;
	private static UpdateMarks.Result cachedUpdates = new UpdateMarks.Result(List.of(), List.of());

	private static PowerLines.Result lines(PowerPayload payload) {
		if (payload != cachedPowerFor) {
			cachedLines = PowerLines.build(payload.entries());
			cachedPowerFor = payload;
		}
		return cachedLines;
	}

	private static UpdateMarks.Result updates(TickEventsPayload payload) {
		if (payload != cachedUpdatesFor) {
			cachedUpdates = UpdateMarks.build(payload.events());
			cachedUpdatesFor = payload;
		}
		return cachedUpdates;
	}

	private static List<OverlayMarks.Marker> markers(TickEventsPayload payload) {
		if (payload != cachedFor) {
			cachedMarkers = OverlayMarks.build(payload.events(), payload.schedules(), payload.buds());
			cachedFor = payload;
		}
		return cachedMarkers;
	}

	/** 直近のフレームで描いた向き（位置 → 矢印の向き。gametest が読む）。 */
	private static volatile Map<Long, Integer> lastFacings = Map.of();

	static Map<Long, Integer> lastFacings() {
		return lastFacings;
	}

	/** 直近のフレームで描いた遅延の数字（位置 → 文字。gametest が読む）。 */
	private static volatile Map<Long, String> lastDelays = Map.of();

	static Map<Long, String> lastDelays() {
		return lastDelays;
	}

	private static void onGizmos(LevelSubmitContext context) {
		int[] counts = new int[DisplayMode.values().length];
		Map<DisplayMode, Set<Long>> positions = new EnumMap<>(DisplayMode.class);
		Map<Long, Integer> facings = new HashMap<>();
		Map<Long, String> delays = new HashMap<>();
		try {
			draw(Minecraft.getInstance(), context.gameRenderer().mainCamera(), counts, positions, facings, delays);
		} finally {
			lastCounts = counts;
			lastPositions = positions;
			lastFacings = facings;
			lastDelays = delays;
		}
	}

	private static void tally(int[] counts, Map<DisplayMode, Set<Long>> positions, DisplayMode mode, long pos) {
		counts[mode.ordinal()]++;
		positions.computeIfAbsent(mode, m -> new HashSet<>()).add(pos);
	}

	/** 直近のフレームで、そのモードの印を描いたブロックの位置（{@code BlockPos#asLong}。gametest が読む）。 */
	static Set<Long> lastPositions(DisplayMode mode) {
		return lastPositions.getOrDefault(mode, Set.of());
	}

	private static void draw(Minecraft mc, Camera camera, int[] counts, Map<DisplayMode, Set<Long>> positions,
			Map<Long, Integer> facings, Map<Long, String> delays) {
		if (!camera.isInitialized()) {
			return;
		}
		StepConfig config = StepConfig.get();
		Vec3 eye = camera.position();
		Vector3fc left = camera.leftVector();
		Vector3fc up = camera.upVector();
		// 向きはクライアントの世界のブロックの状態だけで分かるので、サーバーの出来事が届くのを待たない
		if (config.modeOn(DisplayMode.FACING) && StepHud.barVisible(mc)) {
			drawFacing(mc, eye, left, up, config.radius(), counts, positions, facings, delays);
		}
		TickEventsPayload payload = StepHud.currentEvents(mc);
		if (payload == null) {
			return;
		}
		PowerPayload power = StepHud.currentPower(mc);
		if (power != null) {
			if (config.modeOn(DisplayMode.POWER)) {
				drawPower(power, eye, left, up, counts, positions);
			}
			if (config.modeOn(DisplayMode.DIRECTION)) {
				drawDirection(power, eye, counts, positions);
			}
		}
		if (config.modeOn(DisplayMode.FLOW)) {
			drawFlow(payload, eye, counts, positions);
		}
		boolean order = config.modeOn(DisplayMode.ORDER);
		boolean schedule = config.modeOn(DisplayMode.SCHEDULE);
		boolean random = config.modeOn(DisplayMode.RANDOM);
		boolean bud = config.modeOn(DisplayMode.BUD);
		if (!order && !schedule && !random && !bud) {
			return;
		}
		int drawn = 0;
		for (OverlayMarks.Marker marker : markers(payload)) {
			BlockPos pos = BlockPos.of(marker.pos());
			double dx = pos.getX() + 0.5 - eye.x;
			double dy = pos.getY() + 0.5 - eye.y;
			double dz = pos.getZ() + 0.5 - eye.z;
			double dist = Math.sqrt(dx * dx + dy * dy + dz * dz);
			if (dist > MAX_DISTANCE) {
				continue;
			}
			// 文字は、ブロックの中央に 1 列で、上から 変化順 → 予約 → RT → BUD の順に積む（横にずらして並べると、遠くで文字が大きくなったとき
			// 隣の文字と重なって読めなかった）。1 行ずつの高さは文字の大きさに合わせる
			List<Label> labels = new ArrayList<>();
			if (order && !marker.order().isEmpty()) {
				box(pos, 0.02f, COLOR_ORDER, 2.5f);
				tally(counts, positions, DisplayMode.ORDER, marker.pos());
				labels.add(new Label(OverlayMarks.orderLabel(marker.order()), COLOR_ORDER, ORDER_SIZE));
			}
			if (schedule) {
				for (ScheduledEntry entry : marker.schedules()) {
					tally(counts, positions, DisplayMode.SCHEDULE, marker.pos());
					labels.add(new Label(Component.translatable(entry.fluid() ? "tickreel.overlay.schedule_fluid"
							: "tickreel.overlay.schedule", entry.remaining()).getString(), COLOR_SCHEDULE, 1.0f));
				}
			}
			if (random && marker.random()) {
				box(pos, 0.07f, COLOR_RANDOM, 2.5f);
				tally(counts, positions, DisplayMode.RANDOM, marker.pos());
				labels.add(new Label(Component.translatable("tickreel.overlay.random").getString(), COLOR_RANDOM, 1.0f));
			}
			BudEntry budEntry = marker.bud();
			if (bud && budEntry != null) {
				box(pos, 0.12f, COLOR_BUD, 3.5f);
				tally(counts, positions, DisplayMode.BUD, marker.pos());
				labels.add(new Label(Component.translatable(budEntry.viaQc() ? "tickreel.overlay.bud_qc" : "tickreel.overlay.bud")
						.getString(), COLOR_BUD, 1.0f));
			}
			float scale = scaleAt(dist);
			Vec3 center = new Vec3(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5);
			double top = LABEL_TOP;
			for (Label label : labels) {
				float size = scale * label.sizeMul;
				// 1 行の高さ = 文字の高さ（9 ドット）。文字の位置は文字の下端の中央なので、行の下端に合わせる
				double height = 9.0 / 16.0 * size;
				double v = top - height;
				Vec3 at = center.add(up.x() * v, up.y() * v, up.z() * v);
				text(label.text, at, label.color, size, left, up);
				top = v - LINE_GAP * scale;
			}
			if (++drawn >= MAX_MARKERS) {
				break;
			}
		}
	}

	// ---- 通電（Alt+1）: ワイヤーの強さ・信号源の出力・動力を受けているブロック ----

	private static List<PowerEntry> cachedMarkable = List.of();
	private static PowerPayload cachedMarkableFor;

	/** 通電の印を付けるエントリ（{@link PowerLines#markable}。payload ごとに 1 度だけ作る）。 */
	private static List<PowerEntry> markable(PowerPayload payload) {
		if (payload != cachedMarkableFor) {
			cachedMarkable = PowerLines.markable(payload.entries());
			cachedMarkableFor = payload;
		}
		return cachedMarkable;
	}

	private static void drawPower(PowerPayload payload, Vec3 eye, Vector3fc left, Vector3fc up, int[] counts,
			Map<DisplayMode, Set<Long>> positions) {
		// 位置ごとにまとめる（エントリは位置の順に並んでいる）
		List<List<PowerEntry>> groups = new ArrayList<>();
		List<PowerEntry> current = null;
		for (PowerEntry entry : markable(payload)) {
			if (distance(eye, entry.pos()) > MAX_DISTANCE) {
				continue;
			}
			if (current == null || current.get(0).pos() != entry.pos()) {
				current = new ArrayList<>();
				groups.add(current);
			}
			current.add(entry);
		}
		if (groups.size() > MAX_POWER_MARKS) {
			groups.sort(Comparator.comparingDouble(group -> distance(eye, group.get(0).pos())));
			groups = groups.subList(0, MAX_POWER_MARKS);
		}
		for (List<PowerEntry> group : groups) {
			long key = group.get(0).pos();
			BlockPos pos = BlockPos.of(key);
			double dist = distance(eye, key);
			List<Label> labels = new ArrayList<>();
			for (PowerEntry entry : group) {
				tally(counts, positions, DisplayMode.POWER, key);
				switch (entry.kind()) {
					case PowerMath.WIRE -> {
						if (entry.level() > 0) {
							plate(pos, wirePlateAlpha(entry.level()));
						}
						labels.add(new Label(Integer.toString(entry.level()), entry.level() > 0 ? COLOR_POWER : COLOR_POWER_OFF,
								1.0f, entry.level() > 0));
					}
					case PowerMath.SOURCE -> labels.add(new Label(
							Component.translatable("tickreel.overlay.power_source", entry.level()).getString(), COLOR_POWER, 1.0f));
					case PowerMath.STRONG -> {
						box(pos, 0.04f, COLOR_POWER, 3.0f, 0x44);
						labels.add(new Label(Component.translatable("tickreel.overlay.power_strong", entry.level()).getString(),
								COLOR_POWER, 1.0f));
					}
					case PowerMath.WEAK -> {
						box(pos, 0.04f, COLOR_POWER, 1.5f, 0x16);
						labels.add(new Label(Component.translatable("tickreel.overlay.power_weak", entry.level()).getString(),
								COLOR_POWER, 1.0f));
					}
					case PowerMath.RECEIVER -> {
						// 動力を受ける側（ランプ・ドア・ピストンなど）は、導体の強い・弱いの枠より少し内側に、別の枠で
						box(pos, -0.05f, COLOR_POWER, 2.0f, 0x28);
						labels.add(new Label(Component.translatable("tickreel.overlay.power_receiver").getString(), COLOR_POWER, 1.0f));
					}
					default -> {
					}
				}
			}
			float scale = scaleAt(dist);
			Vec3 center = new Vec3(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5);
			double bottom = POWER_LABEL_BOTTOM;
			for (Label label : labels) {
				float size = scale * label.sizeMul;
				Vec3 at = center.add(up.x() * bottom, up.y() * bottom, up.z() * bottom);
				text(label.text, at, label.color, size, left, up, label.lighten);
				bottom += 9.0 / 16.0 * size + LINE_GAP * scale;
			}
		}
	}

	/** ワイヤーの強さ（1〜15）→ 床の板の塗りの濃さ。 */
	static int wirePlateAlpha(int level) {
		int clamped = Math.max(1, Math.min(15, level));
		return WIRE_PLATE_ALPHA_MIN + (WIRE_PLATE_ALPHA_MAX - WIRE_PLATE_ALPHA_MIN) * (clamped - 1) / 14;
	}

	private static void plate(BlockPos pos, int alpha) {
		AABB aabb = new AABB(pos.getX() + 0.06, pos.getY(), pos.getZ() + 0.06, pos.getX() + 0.94, pos.getY() + WIRE_PLATE_HEIGHT,
				pos.getZ() + 0.94);
		GizmoProperties props = Gizmos.cuboid(aabb, GizmoStyle.fill((alpha << 24) | (COLOR_POWER & 0xFFFFFF)));
		if (BOX_ON_TOP) {
			props.setAlwaysOnTop();
		}
	}

	// ---- 方向（Alt+2）: ワイヤーの流れの向き・部品の出力の向き ----

	private static void drawDirection(PowerPayload payload, Vec3 eye, int[] counts, Map<DisplayMode, Set<Long>> positions) {
		PowerLines.Result lines = lines(payload);
		List<PowerLines.Arrow> arrows = new ArrayList<>(lines.outputs());
		arrows.addAll(lines.wireFlows());
		for (PowerLines.Arrow arrow : nearest(arrows, PowerLines.Arrow::from, eye, MAX_ARROWS)) {
			arrow(ArrowShape.Kind.CHEVRONS, arrow.from(), arrow.to(), COLOR_DIRECTION, ARROW_OUTLINE, DIRECTION_ARROW_SCALE,
					DIRECTION_ARROW_Y, 0, eye);
			tally(counts, positions, DisplayMode.DIRECTION, arrow.from());
		}
		for (long key : nearest(lines.radiating(), k -> k, eye, MAX_ARROWS)) {
			ring(key, DIRECTION_ARROW_Y, RADIATE_RADIUS, COLOR_DIRECTION, 2.5f);
			tally(counts, positions, DisplayMode.DIRECTION, key);
		}
	}

	// ---- 更新（Alt+4）: 近隣更新（NC）・形の更新（PP）・ブロックイベント ----

	private static void drawFlow(TickEventsPayload payload, Vec3 eye, int[] counts, Map<DisplayMode, Set<Long>> positions) {
		UpdateMarks.Result result = updates(payload);
		List<UpdateMarks.Flow> changed = new ArrayList<>();
		List<UpdateMarks.Flow> quiet = new ArrayList<>();
		for (UpdateMarks.Flow flow : result.flows()) {
			(flow.changed() ? changed : quiet).add(flow);
		}
		// 何かが変わった更新を先に残し、余った枠で何も起きなかった更新を出す
		List<UpdateMarks.Flow> shown = new ArrayList<>(nearest(changed, UpdateMarks.Flow::to, eye, MAX_FLOWS));
		shown.addAll(nearest(quiet, UpdateMarks.Flow::to, eye, Math.max(0, MAX_FLOWS - shown.size())));
		for (UpdateMarks.Flow flow : shown) {
			int rgb = flow.pp() ? COLOR_PP : COLOR_NC;
			int color = flow.changed() ? rgb : ((FLOW_QUIET_ALPHA << 24) | (rgb & 0xFFFFFF));
			arrow(ArrowShape.Kind.DOTTED, flow.from(), flow.to(), color, flow.changed() ? ARROW_OUTLINE : 0,
					flow.changed() ? FLOW_ARROW_SCALE : FLOW_QUIET_SCALE, FLOW_ARROW_Y,
					flow.pp() ? -FLOW_SIDE_OFFSET : FLOW_SIDE_OFFSET, eye);
			tally(counts, positions, DisplayMode.FLOW, flow.to());
		}
		for (UpdateMarks.Ring ring : nearest(result.rings(), UpdateMarks.Ring::pos, eye, MAX_FLOWS)) {
			switch (ring.kind()) {
				case NC_UNKNOWN -> ring(ring.pos(), FLOW_ARROW_Y, RING_UNKNOWN_RADIUS, COLOR_NC, 2.0f);
				case QUEUED -> ring(ring.pos(), FLOW_ARROW_Y, RING_QUEUED_RADIUS, (RING_QUEUED_ALPHA << 24) | (COLOR_BLOCK_EVENT & 0xFFFFFF), 2.0f);
				case RUN -> ring(ring.pos(), FLOW_ARROW_Y, RING_RUN_RADIUS, COLOR_BLOCK_EVENT, 3.0f);
			}
			tally(counts, positions, DisplayMode.FLOW, ring.pos());
		}
	}

	// ---- 向き（Alt+8）: 装置の向き。通電に関係なく出す ----

	private static void drawFacing(Minecraft mc, Vec3 eye, Vector3fc left, Vector3fc up, int radius, int[] counts,
			Map<DisplayMode, Set<Long>> positions, Map<Long, Integer> facings, Map<Long, String> delays) {
		List<Long> devices = FacingScan.positions(mc.level, mc.player.chunkPosition(), ChunkPos.containing(BlockPos.containing(eye)), radius,
				(int) MAX_DISTANCE, StepClientState.status().tick());
		for (long key : nearest(devices, k -> k, eye, MAX_FACINGS)) {
			BlockPos pos = BlockPos.of(key);
			FacingMarks.Mark mark = FacingScan.markAt(mc.level, pos);
			if (mark == null) {
				continue;
			}
			FacingMarks.Segment segment = FacingMarks.arrow(mark.arrow());
			Vec3 start = at(pos, segment.start());
			arrow(ArrowShape.Kind.BLOCK, start, at(pos, segment.end()), COLOR_FACING, ARROW_OUTLINE, FACING_ARROW_SCALE, eye);
			if (mark.watch() != FacingMarks.NONE) {
				watchMark(at(pos, FacingMarks.watchPoint(mark.watch())), mark.watch());
			}
			if (mark.vertical()) {
				// 上下向きは、真上から見ると矢印がつぶれるので、文字も出す
				String label = mark.arrow() == Direction.UP.ordinal() ? "tickreel.overlay.facing_up" : "tickreel.overlay.facing_down";
				text(Component.translatable(label).getString(), at(pos, FacingMarks.verticalLabel()), COLOR_FACING,
						scaleAt(distance(eye, key)) * FACING_LABEL_SIZE, left, up);
			}
			if (mark.delay() > 0) {
				String label = FacingMarks.delayLabel(mark.delay());
				float size = scaleAt(distance(eye, key)) * FACING_DELAY_SIZE;
				Vec3 anchor;
				if (mark.vertical()) {
					// 上下向きは「上」「下」の文字の下の行に（画面の下へ 1 行分）
					double line = 9.0 / 16.0 * size;
					anchor = at(pos, FacingMarks.verticalLabel()).add(-up.x() * line, -up.y() * line, -up.z() * line);
				} else {
					anchor = at(pos, FacingMarks.delayPoint(mark.arrow(), up.x(), up.z()));
				}
				text(label, anchor, COLOR_FACING, size, left, up);
				delays.put(key, label);
			}
			tally(counts, positions, DisplayMode.FACING, key);
			facings.put(key, mark.arrow());
		}
	}

	private static Vec3 at(BlockPos pos, FacingMarks.Point point) {
		return new Vec3(pos.getX() + point.x(), pos.getY() + point.y(), pos.getZ() + point.z());
	}

	/** 面（向き direction の面）に沿った輪と、中心の点。点はどの角度から見ても形が変わらない。 */
	private static void watchMark(Vec3 center, int direction) {
		CircleGizmo.Plane plane = switch (Direction.values()[direction].getAxis()) {
			case X -> CircleGizmo.Plane.YZ;
			case Y -> CircleGizmo.Plane.XZ;
			case Z -> CircleGizmo.Plane.XY;
		};
		GizmoProperties ring = Gizmos.circle(center, WATCH_RING_RADIUS, plane, GizmoStyle.stroke(COLOR_FACING, 3.0f));
		GizmoProperties dot = Gizmos.point(center, COLOR_FACING, WATCH_DOT_SIZE);
		if (BOX_ON_TOP) {
			ring.setAlwaysOnTop();
			dot.setAlwaysOnTop();
		}
	}

	// ---- 共通 ----

	private static double distance(Vec3 eye, long pos) {
		double dx = PosMath.x(pos) + 0.5 - eye.x;
		double dy = PosMath.y(pos) + 0.5 - eye.y;
		double dz = PosMath.z(pos) + 0.5 - eye.z;
		return Math.sqrt(dx * dx + dy * dy + dz * dz);
	}

	/** カメラから {@link #MAX_DISTANCE} 以内のものを、max 件まで（多いときは近い順）。 */
	private static <T> List<T> nearest(List<T> items, ToLongFunction<T> posOf, Vec3 eye, int max) {
		List<T> near = new ArrayList<>();
		for (T item : items) {
			if (distance(eye, posOf.applyAsLong(item)) <= MAX_DISTANCE) {
				near.add(item);
			}
		}
		if (near.size() > max) {
			near.sort(Comparator.comparingDouble(item -> distance(eye, posOf.applyAsLong(item))));
			return near.subList(0, Math.max(0, max));
		}
		return near;
	}

	/**
	 * 隣り合う 2 つのブロック from → to の矢印。出所の中心から届いた先の中心まで（斜め・段差も同じ）の、{@link #ARROW_START} から
	 * {@link #ARROW_END} までの区間。side は矢印に直角（水平）な向きへずらす幅（NC と PP が同じ辺に重なるとき）。
	 */
	private static void arrow(ArrowShape.Kind kind, long from, long to, int color, int outline, float scale, double y, double side,
			Vec3 eye) {
		double fx = PosMath.x(from) + 0.5;
		double fy = PosMath.y(from) + y;
		double fz = PosMath.z(from) + 0.5;
		double dx = PosMath.x(to) - PosMath.x(from);
		double dy = PosMath.y(to) - PosMath.y(from);
		double dz = PosMath.z(to) - PosMath.z(from);
		double ox = 0;
		double oz = 0;
		if (side != 0) {
			double horizontal = Math.hypot(dx, dz);
			if (horizontal > 1e-6) {
				ox = -dz / horizontal * side;
				oz = dx / horizontal * side;
			} else {
				ox = side;
			}
		}
		Vec3 start = new Vec3(fx + dx * ARROW_START + ox, fy + dy * ARROW_START, fz + dz * ARROW_START + oz);
		Vec3 end = new Vec3(fx + dx * ARROW_END + ox, fy + dy * ARROW_END, fz + dz * ARROW_END + oz);
		arrow(kind, start, end, color, outline, scale, eye);
	}

	private static void arrow(ArrowShape.Kind kind, Vec3 start, Vec3 end, int color, int outline, float scale, Vec3 eye) {
		double grow = Math.clamp(eye.distanceTo(start) / ARROW_NEAR, 1, ARROW_MAX_GROW);
		GizmoProperties props = Gizmos.addGizmo(new ArrowShape(kind, start, end, eye, color, outline, (float) (scale * grow)));
		if (BOX_ON_TOP) {
			props.setAlwaysOnTop();
		}
	}

	/** ブロックの中心まわりの水平な輪。 */
	private static void ring(long pos, double y, float radius, int color, float width) {
		Vec3 center = new Vec3(PosMath.x(pos) + 0.5, PosMath.y(pos) + y, PosMath.z(pos) + 0.5);
		GizmoProperties props = Gizmos.circle(center, radius, CircleGizmo.Plane.XZ, GizmoStyle.stroke(color, width));
		if (BOX_ON_TOP) {
			props.setAlwaysOnTop();
		}
	}

	/** 1 行の文字。sizeMul = 文字の大きさの倍率（変化順の番号を大きくする）。lighten = 色を白へ寄せるか。 */
	private record Label(String text, int color, float sizeMul, boolean lighten) {
		Label(String text, int color, float sizeMul) {
			this(text, color, sizeMul, true);
		}
	}

	/**
	 * 文字の大きさ（ブロック換算。1 ドット = scale/16 ブロック）。近くは一定（0.5。ブロック 1 つの幅に「BUD QC」がほぼ収まる大きさ）、
	 * 遠くでは少しずつ大きくして画面上で読める大きさを保つ（8 ブロックを超えたら 1 ブロックごとに +0.025、上限 0.9）。
	 * 0.4 だと 1920x1080 で 1 ドットが 1 ピクセル前後になり、縁取りと重なって読めなかった。
	 */
	static float scaleAt(double distance) {
		return (float) Math.min(0.9, 0.5 + 0.025 * Math.max(0, distance - 8));
	}

	private static void box(BlockPos pos, float padding, int stroke, float width) {
		box(pos, padding, stroke, width, 0x22);
	}

	/** 枠線 + 薄い塗り（fillAlpha = 塗りの濃さ 0〜255）。padding が負なら枠をブロックの内側へ縮める。 */
	private static void box(BlockPos pos, float padding, int stroke, float width, int fillAlpha) {
		GizmoProperties props = Gizmos.cuboid(pos, padding, GizmoStyle.strokeAndFill(stroke, width, (stroke & 0xFFFFFF) | (fillAlpha << 24)));
		if (BOX_ON_TOP) {
			props.setAlwaysOnTop();
		}
	}

	/** 黒い影（右下へ 1 ドット）を先に出してから、明るくした色の文字を出す。文字は常にカメラを向く。 */
	private static void text(String text, Vec3 pos, int color, float scale, Vector3fc left, Vector3fc up) {
		text(text, pos, color, scale, left, up, true);
	}

	private static void text(String text, Vec3 pos, int color, float scale, Vector3fc left, Vector3fc up, boolean lightened) {
		float dot = scale / 16.0f * OUTLINE_DOTS;
		// 影は右下へ。画面の右 = -left、下 = -up
		emit(text, pos.add(-(left.x() + up.x()) * dot, -(left.y() + up.y()) * dot, -(left.z() + up.z()) * dot), COLOR_SHADOW, scale);
		emit(text, pos, lightened ? lighten(color) : color, scale);
	}

	/**
	 * 文字の色は、モードの色を白に近づけたもの。枠の塗り（同じ色）の上に同じ色の文字を重ねると、橙の枠の上の「BUD」などが
	 * 縁取りの黒だけに見えて読めなかったため。どのモードの文字かは色合いで分かる程度に残す。
	 */
	static int lighten(int argb) {
		int r = (argb >> 16) & 0xFF;
		int g = (argb >> 8) & 0xFF;
		int b = argb & 0xFF;
		r += (int) ((255 - r) * TEXT_LIGHTEN);
		g += (int) ((255 - g) * TEXT_LIGHTEN);
		b += (int) ((255 - b) * TEXT_LIGHTEN);
		return 0xFF000000 | (r << 16) | (g << 8) | b;
	}

	/**
	 * vanilla は不透明なもの（アルファ 255）を先に、半透明のものを後に、それぞれ 四角形 → 扇形 → 線 → 文字 の順で描く。
	 * 255 のままだと、後から描かれる板や枠の塗りの色が乗って濁るので、見た目の変わらない 254 にして半透明の側へ入れる。
	 */
	static int onTopOfFills(int argb) {
		return (argb >>> 24) == 0xFF ? (argb & 0xFFFFFF) | 0xFE000000 : argb;
	}

	private static void emit(String text, Vec3 pos, int color, float scale) {
		GizmoProperties props = Gizmos.billboardText(text, pos, TextGizmo.Style.forColorAndCentered(onTopOfFills(color)).withScale(scale));
		if (TEXT_ON_TOP) {
			props.setAlwaysOnTop();
		}
	}
}
