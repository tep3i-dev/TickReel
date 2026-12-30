package io.github.tep3idev.tickreel.client;

import net.minecraft.gizmos.Gizmo;
import net.minecraft.gizmos.GizmoPrimitives;
import net.minecraft.util.ARGB;
import net.minecraft.world.phys.Vec3;

/**
 * 「方向」「更新」「向き」の矢印。色に頼らず輪郭で見分けられるよう、{@link Kind} ごとに別の形を塗りつぶしで描く。
 * vanilla の {@link net.minecraft.gizmos.ArrowGizmo} は線だけで矢じりが小さく、赤い板や番号の上で向きが読みにくかった。
 * 面は、矢印の向きを軸にして常にカメラ（eye）を向く。寸法はブロック単位で、scale は太さと矢じりにだけ掛かる
 * （全体の長さは start → end のまま）。outline = 暗い縁の色（0 なら縁なし）。
 * 形の座標は {先端から後ろへの距離, 中心線からの幅}。
 */
record ArrowShape(Kind kind, Vec3 start, Vec3 end, Vec3 eye, int color, int outline, float scale) implements Gizmo {
	enum Kind {
		/** 方向: 軸のない山形を 3 つ並べた「›››」。後ろほど小さく、わずかに薄い。 */
		CHEVRONS,
		/** 更新: 出所の丸 + 点線 + 小さな矢じり。 */
		DOTTED,
		/** 向き: 太い軸と大きな矢じりのブロック矢印。 */
		BLOCK
	}

	/** 縁の幅。 */
	private static final double OUTLINE = 0.018;
	/** 山形: 幅の半分・進む向きの太さ。後ろから順の大きさと濃さ（通電の赤い板の上でも後ろが読める濃さ。流れの向きは大きさで示す）。 */
	private static final double CHEVRON_HALF = 0.10;
	private static final double CHEVRON_THICK = 0.085;
	private static final double[] CHEVRON_SIZE = {0.7, 0.85, 1.0};
	private static final double[] CHEVRON_ALPHA = {0.88, 0.94, 1.0};
	/** 点線: 出所の丸の半径・矢じりの長さと幅の半分・点線の太さの半分と本数。 */
	private static final double DOT_RADIUS = 0.06;
	private static final double DOT_HEAD_LENGTH = 0.17;
	private static final double DOT_HEAD_HALF = 0.095;
	private static final double DASH_HALF = 0.022;
	private static final int DASHES = 3;
	/** ブロック矢印: 矢じりの長さ・幅の半分（軸の幅はその半分）。 */
	private static final double BLOCK_HEAD_LENGTH = 0.22;
	private static final double BLOCK_HEAD_HALF = 0.16;

	@Override
	public void emit(GizmoPrimitives primitives, float alphaMultiplier) {
		Vec3 span = end.subtract(start);
		double length = span.length();
		if (length < 1.0e-6) {
			return;
		}
		Vec3 forward = span.scale(1 / length);
		Vec3 side = forward.cross(eye.subtract(start.add(end).scale(0.5)));
		if (side.lengthSqr() < 1.0e-6) {
			// 真正面から見ている。どちら向きの面でも同じに見える
			side = forward.cross(Math.abs(forward.y) < 0.9 ? new Vec3(0, 1, 0) : new Vec3(1, 0, 0));
		}
		Face face = new Face(primitives, forward, side.normalize());
		switch (kind) {
			case CHEVRONS -> chevrons(face, length, alphaMultiplier);
			case DOTTED -> dotted(face, length, alphaMultiplier);
			case BLOCK -> block(face, length, alphaMultiplier);
		}
	}

	private void chevrons(Face face, double length, float alphaMultiplier) {
		int count = CHEVRON_SIZE.length;
		double pitch = length / count;
		double thick = Math.min(CHEVRON_THICK * scale, pitch * 0.45);
		// 縁を足しても山形どうしの間が空くように
		double g = Math.min(OUTLINE * scale, (pitch - thick) * 0.2);
		for (int i = 0; i < count; i++) {
			double size = CHEVRON_SIZE[i];
			double tip = pitch * (count - 1 - i);
			double depth = Math.min(CHEVRON_HALF * scale * 1.1, pitch - thick) * size;
			double half = CHEVRON_HALF * scale * size;
			double notch = tip + thick * size;
			double[][] shape = {{tip, 0}, {tip + depth, half}, {notch + depth, half}, {notch, 0}, {notch + depth, -half},
					{tip + depth, -half}};
			face.draw(new double[] {notch, 0}, shape, g, alphaMultiplier * (float) CHEVRON_ALPHA[i]);
		}
	}

	private void dotted(Face face, double length, float alphaMultiplier) {
		double radius = Math.min(DOT_RADIUS * scale, length * 0.14);
		double head = Math.min(DOT_HEAD_LENGTH * scale, length * 0.3);
		double headHalf = DOT_HEAD_HALF * scale;
		// 丸と矢じりの間を、点線 DASHES 本とすき間（本数 + 1）で分ける。棒はすき間の 1.3 倍
		double gap = (length - radius * 2 - head) / (DASHES * 2.3 + 1);
		double dash = gap * 1.3;
		double g = Math.min(OUTLINE * scale, gap * 0.4);
		double[][] tip = {{0, 0}, {head, headHalf}, {head, -headHalf}};
		face.draw(new double[] {head, 0}, tip, g, alphaMultiplier);
		double half = DASH_HALF * scale;
		for (int i = 0; i < DASHES; i++) {
			double from = head + gap + i * (dash + gap);
			double[][] bar = {{from, half}, {from + dash, half}, {from + dash, -half}, {from, -half}};
			face.draw(new double[] {from, half}, bar, g, alphaMultiplier);
		}
		double center = length - radius;
		double[][] dot = new double[10][];
		for (int i = 0; i < dot.length; i++) {
			double angle = Math.PI * 2 * i / dot.length;
			dot[i] = new double[] {center - Math.cos(angle) * radius, Math.sin(angle) * radius};
		}
		face.draw(new double[] {center, 0}, dot, g, alphaMultiplier);
	}

	private void block(Face face, double length, float alphaMultiplier) {
		double head = Math.min(BLOCK_HEAD_LENGTH * scale, length * 0.55);
		double half = BLOCK_HEAD_HALF * scale;
		double shaft = half * 0.5;
		double[][] shape = {{0, 0}, {head, half}, {head, shaft}, {length, shaft}, {length, -shaft}, {head, -shaft}, {head, -half}};
		face.draw(new double[] {head, 0}, shape, OUTLINE * scale, alphaMultiplier);
	}

	private final class Face {
		private final GizmoPrimitives primitives;
		private final Vec3 forward;
		private final Vec3 side;

		Face(GizmoPrimitives primitives, Vec3 forward, Vec3 side) {
			this.primitives = primitives;
			this.forward = forward;
			this.side = side;
		}

		/**
		 * 多角形 1 つ（先端 → 幅が + の側 → 後ろ → − の側の順）を、中の全部の点を見通せる center からの扇形で塗り、
		 * 外側に幅 g の縁を付ける。縁は外周の帯だけにする。四角形どうしの描かれる順は決まっていない（遠近で並べ替わる）ので、
		 * 塗りや隣の形と重ならない形にしておく。
		 */
		void draw(double[] center, double[][] points, double g, float alphaMultiplier) {
			int n = points.length;
			Vec3[] fan = new Vec3[n + 2];
			fan[0] = at(center);
			for (int i = 0; i <= n; i++) {
				fan[i + 1] = at(points[i % n]);
			}
			primitives.addTriangleFan(fan, WorldOverlay.onTopOfFills(ARGB.multiplyAlpha(color, alphaMultiplier)));

			if (outline == 0) {
				return;
			}
			int edge = ARGB.multiplyAlpha(outline, alphaMultiplier);
			Vec3[] inner = new Vec3[n];
			Vec3[] outer = new Vec3[n];
			for (int i = 0; i < n; i++) {
				inner[i] = at(points[i]);
				outer[i] = at(grown(points[(i + n - 1) % n], points[i], points[(i + 1) % n], g));
			}
			for (int i = 0; i < n; i++) {
				int next = (i + 1) % n;
				primitives.addQuad(inner[next], outer[next], outer[i], inner[i], edge);
			}
		}

		private Vec3 at(double[] point) {
			return end.subtract(forward.scale(point[0])).add(side.scale(point[1]));
		}
	}

	/** 角 point を、両側の辺が外へ g だけ広がる位置へ動かす。鋭い角は伸びすぎないように抑える。 */
	private static double[] grown(double[] prev, double[] point, double[] next, double g) {
		double[] a = normal(prev, point);
		double[] b = normal(point, next);
		double k = g / Math.max(1 + a[0] * b[0] + a[1] * b[1], 0.4);
		return new double[] {point[0] + (a[0] + b[0]) * k, point[1] + (a[1] + b[1]) * k};
	}

	/** 辺 from → to の、多角形の外を向く長さ 1 の法線（点の順が {@link Face#draw} のとおりのとき）。 */
	private static double[] normal(double[] from, double[] to) {
		double dx = to[0] - from[0];
		double dy = to[1] - from[1];
		double length = Math.hypot(dx, dy);
		return new double[] {-dy / length, dx / length};
	}
}
