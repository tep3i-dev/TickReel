package io.github.tep3idev.tickreel;

/**
 * クライアントの世界のブロックが変わった回数（{@code LevelChunkMixin} とチャンクの読み込みで増やす）。「向き」の表示が、
 * 調べ直すかどうかを決めるのに使う。触るのはクライアントのメインスレッドだけ。
 */
public final class ClientBlockChanges {
	private static long count;

	private ClientBlockChanges() {
	}

	public static void mark() {
		count++;
	}

	public static long count() {
		return count;
	}
}
