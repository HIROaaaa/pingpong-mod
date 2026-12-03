package com.whale.ballsports.core.match;

/**
 * 通用比赛间歇原因枚举（{@link ScoreboardBlockEntity#PHASE_INTERMISSION}）。
 *
 * <p>后续扩展（如技术暂停、赛前热身、局间休息等）：仅需在此枚举新增常量并补充对应语言键，
 * 记分牌状态机与 HUD 会自动按 {@link #byId(int)} 与 {@link #hudBannerKey} 分发展示与计时行为。</p>
 */
public enum MatchIntermissionReason {

	NONE(0, "gui.ballsports.scoreboard.intermission.none"),
	BETWEEN_GAMES_SIDE_SWITCH(1, "hud.ballsports.scoreboard.intermission.game_break"),
	MID_GAME_SIDE_SWITCH(2, "hud.ballsports.scoreboard.intermission.mid_game"),
	MATCH_START_PREP(3, "hud.ballsports.scoreboard.intermission.start_prep");

	public final int id;
	public final String hudBannerKey;

	MatchIntermissionReason(int id, String hudBannerKey) {
		this.id = id;
		this.hudBannerKey = hudBannerKey;
	}

	public static MatchIntermissionReason byId(int id) {
		MatchIntermissionReason[] values = values();
		for (int i = 0; i < values.length; i++) {
			if (values[i].id == id) {
				return values[i];
			}
		}
		return NONE;
	}
}
