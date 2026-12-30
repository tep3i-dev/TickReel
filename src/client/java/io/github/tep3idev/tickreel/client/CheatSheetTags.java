package io.github.tep3idev.tickreel.client;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.Vec3;

import io.github.tep3idev.tickreel.DisplayMode;
import io.github.tep3idev.tickreel.StepConfig;
import io.github.tep3idev.tickreel.TickEventsPayload;
import io.github.tep3idev.tickreel.history.ScheduledEntry;

/**
 * チートシートの、世界の表示（①②③・あと n）と出来事のログに付ける説明の札の位置を決める。
 * 表示がいま見えていれば、その横に置いて線でつなぐ。見えていなければ、決まった位置の近くに置く。
 * ほかの部品に重なって置けないときは出さない。
 */
final class CheatSheetTags {
	static final int HEIGHT = 17;
	static final int PAD = 8;

	/** 札の 1 つ。box が null なら出さない。target = 線でつなぐ先の画面の位置（無ければ null）。 */
	record Placement(Component text, CheatSheetScreen.Box box, int[] target) {
	}

	record Result(Placement order, Placement schedule, Placement log) {
	}

	private final Minecraft mc;
	private final Font font;
	private final int width;
	private final int height;
	/** 札で隠してはいけない所。置いた札も足していく。 */
	private final List<CheatSheetScreen.Box> blocked;

	private CheatSheetTags(Minecraft mc, Font font, int width, int height, List<CheatSheetScreen.Box> blocked) {
		this.mc = mc;
		this.font = font;
		this.width = width;
		this.height = height;
		this.blocked = blocked;
	}

	/**
	 * @param taken ボタン・バー・説明のある所
	 * @param log 出来事のログの枠（出ていなければ null）
	 * @param barBottom バーが下の隅か（ログも同じ側にある）
	 */
	static Result place(Minecraft mc, Font font, int width, int height, List<CheatSheetScreen.Box> taken,
			CheatSheetScreen.Box log, boolean barBottom) {
		List<CheatSheetScreen.Box> blocked = new ArrayList<>(taken);
		if (log != null) {
			blocked.add(log);
		}
		return new CheatSheetTags(mc, font, width, height, blocked).place(log, barBottom);
	}

	private Result place(CheatSheetScreen.Box log, boolean barBottom) {
		TickEventsPayload events = StepHud.currentEvents(mc);
		// 世界の表示のある範囲は、札で隠さない
		List<int[]> order = seen(DisplayMode.ORDER);
		List<int[]> schedule = seen(DisplayMode.SCHEDULE);
		CheatSheetScreen.Box cluster = null;
		for (List<int[]> points : List.of(order, schedule)) {
			for (int[] p : points) {
				cluster = CheatSheetScreen.Box.union(cluster, new CheatSheetScreen.Box(p[0] - 14, p[1] - 14, 28, 28));
			}
		}
		if (cluster != null) {
			blocked.add(cluster);
		}

		// 線が短くなるように、順番はいちばん左上、残り tick はいちばん右上のブロックを指す
		int[] orderTarget = order.stream().min((a, b) -> Integer.compare(a[0] + a[1], b[0] + b[1])).orElse(null);
		int[] scheduleTarget = schedule.stream().max((a, b) -> Integer.compare(a[0] - a[1], b[0] - b[1])).orElse(null);
		int remaining = 3;
		if (scheduleTarget != null && events != null) {
			for (ScheduledEntry entry : events.schedules()) {
				if (entry.pos() == BlockPos.asLong(scheduleTarget[2], scheduleTarget[3], scheduleTarget[4])) {
					remaining = entry.remaining();
				}
			}
		}
		Placement orderTag = beside(CheatSheetContent.text("order.note"), orderTarget, cluster, true,
				width * 15 / 100, height * 22 / 100);
		Placement scheduleTag = beside(CheatSheetContent.text("schedule.note",
				Component.translatable("tickreel.overlay.schedule", remaining)), scheduleTarget, cluster, false,
				width * 70 / 100, height * 30 / 100);
		return new Result(orderTag, scheduleTag, logTag(log, barBottom));
	}

	/** ログの説明はログのすぐ上（上の隅ならすぐ下）。ログをたたんでいるときは出さない。 */
	private Placement logTag(CheatSheetScreen.Box log, boolean barBottom) {
		Component text = CheatSheetContent.text("log.note");
		if (log == null || StepConfig.get().logFolded()) {
			return new Placement(text, null, null);
		}
		int w = widthOf(text);
		int y = barBottom ? log.y() - HEIGHT - 4 : log.bottom() + 4;
		// 幅の広い札がログの側の端からはみ出すときは、画面の中に寄せる
		CheatSheetScreen.Box box = fit(Math.max(4, Math.min(log.x(), width - 4 - w)), y, w);
		if (box == null) {
			box = fit(log.right() + 4, barBottom ? log.y() : log.bottom() - HEIGHT, w);
		}
		return new Placement(text, box, null);
	}

	private int widthOf(Component text) {
		return font.width(text) + 2 * PAD;
	}

	/** そのモードの表示が出ていて、画面の見える所にあるブロック（画面の x・y とブロックの座標）。 */
	private List<int[]> seen(DisplayMode mode) {
		List<int[]> result = new ArrayList<>();
		if (!StepConfig.get().modeOn(mode) || StepHud.currentEvents(mc) == null) {
			return result;
		}
		Camera camera = mc.gameRenderer.mainCamera();
		for (long key : WorldOverlay.lastPositions(mode)) {
			BlockPos pos = BlockPos.of(key);
			Vec3 at = new Vec3(pos.getX() + 0.5, pos.getY() + 0.75, pos.getZ() + 0.5);
			Vec3 to = at.subtract(camera.position());
			if (to.x * camera.forwardVector().x() + to.y * camera.forwardVector().y()
					+ to.z * camera.forwardVector().z() <= 0.1) {
				continue;
			}
			Vec3 ndc = mc.gameRenderer.projectPointToScreen(at);
			int x = (int) Math.round((ndc.x + 1) * 0.5 * width);
			int y = (int) Math.round((1 - ndc.y) * 0.5 * height);
			if (x >= 4 && x < width - 4 && y >= 4 && y < height - 4
					&& blocked.stream().noneMatch(box -> box.contains(x, y))) {
				result.add(new int[] {x, y, pos.getX(), pos.getY(), pos.getZ()});
			}
		}
		return result;
	}

	/** 対象が見えていればその横（線でつなぐ）、そうでなければ決まった位置の近くに置く。 */
	private Placement beside(Component text, int[] target, CheatSheetScreen.Box cluster, boolean left, int fallbackX,
			int fallbackY) {
		int w = widthOf(text);
		if (target != null) {
			int leftX = cluster.x() - 24 - w;
			int rightX = cluster.right() + 24;
			int near = left ? leftX : rightX;
			int far = left ? rightX : leftX;
			int[][] candidates = {{near, target[1] - 34}, {near, target[1] + 20}, {far, target[1] - 34},
					{far, target[1] + 20}, {target[0] - w / 2, cluster.y() - 16 - HEIGHT}};
			for (int[] c : candidates) {
				CheatSheetScreen.Box box = fit(c[0], c[1], w);
				if (box != null) {
					return new Placement(text, box, target);
				}
			}
		}
		int x = Math.max(8, Math.min(fallbackX, width - 8 - w));
		for (int step = 0; step < 6; step++) {
			for (int[] c : new int[][] {{x, fallbackY + step * 22}, {x, fallbackY - step * 22}, {8, fallbackY + step * 22}}) {
				CheatSheetScreen.Box box = fit(c[0], c[1], w);
				if (box != null) {
					return new Placement(text, box, null);
				}
			}
		}
		return new Placement(text, null, null);
	}

	/** 画面に収まって何にも重ならなければ、その場所を取る。 */
	private CheatSheetScreen.Box fit(int x, int y, int w) {
		CheatSheetScreen.Box box = new CheatSheetScreen.Box(x, y, w, HEIGHT);
		if (x < 4 || y < 4 || box.right() > width - 4 || box.bottom() > height - 4
				|| blocked.stream().anyMatch(box::overlaps)) {
			return null;
		}
		blocked.add(box);
		return box;
	}
}
