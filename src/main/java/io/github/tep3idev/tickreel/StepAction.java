package io.github.tep3idev.tickreel;

/** キー（クライアント）からサーバーへ送る操作の種類。ネットワークには id（整数）で載せる。 */
public enum StepAction {
	/** 停止と再開の切り替え */
	TOGGLE_FREEZE(0),
	/** 停止中に n tick 進む（記録の範囲内はなぞり、先端より先は実際に tick を回す）。n は tick 数（相対） */
	STEP_FORWARD(1),
	/** 停止中に n tick 戻る。n は tick 数（相対） */
	STEP_BACK(2),
	/** 分岐: いまの位置より未来の記録を捨てて、ここから計算し直す */
	BRANCH(3),
	/** 再生（前へ。先端を越えたら計算しながら続ける）。停止中だけ */
	PLAY(4),
	/** 逆再生。一番古い記録に着いたら自動で止まる。停止中だけ */
	REVERSE(5),
	/** 再生・逆再生を止める（世界は停止のまま） */
	PAUSE(6),
	/** 再生速度の段階を決める。count = 段階の番号（0〜6 = 0.25 / 0.5 / 1 / 2 / 5 / 10 / 20 tick/秒） */
	SET_SPEED(7),
	/** 目標の tick を指定して動く（絶対）。target = 論理 tick。範囲内はなぞる・戻す、先端より先は先端までなぞってから実際に計算する */
	SEEK(8);

	private final int id;

	StepAction(int id) {
		this.id = id;
	}

	public int id() {
		return id;
	}

	/** 知らない id は null（古い・壊れたパケットを無視するため）。 */
	public static StepAction fromId(int id) {
		for (StepAction action : values()) {
			if (action.id == id) {
				return action;
			}
		}
		return null;
	}
}
