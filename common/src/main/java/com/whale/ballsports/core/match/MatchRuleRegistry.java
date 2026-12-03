package com.whale.ballsports.core.match;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 比赛机制与可调规则统一注册表（长期复用模板）。
 *
 * <h3>如何新增一项同类比赛机制 / 设置项（严禁在多处零散硬编码）：</h3>
 * <ol>
 *   <li>在 {@link MatchRuleSettings} 增加对应字段及 getter / setter；</li>
 *   <li>在本类中声明并调用 {@link #register(MatchRuleOption)}，指定 {@link MatchRuleOption.SportScope}、标签键与提示键；</li>
 *   <li>在 {@code zh_cn.json} / {@code en_us.json} 添加对应键，即可自动获得：
 *       <ul>
 *         <li>按运动隔离的 {@link BallSportsMatchConfig}（{@code config/ballsports-match.json}）读写；</li>
 *         <li>记分牌 NBT 持久化与旧存档缺失字段安全回落；</li>
 *         <li>通用网络包 {@code SCOREBOARD_RULE_CHANNEL} / {@code MATCH_CONFIG_SYNC_CHANNEL} 实时同步；</li>
 *         <li>二级运动设置页 {@code SportSettingsScreen} 自动列表渲染、边界校验与文本格式化。</li>
 *       </ul>
 *   </li>
 * </ol>
 */
public final class MatchRuleRegistry {

	private static final List<MatchRuleOption> OPTIONS = new ArrayList<MatchRuleOption>();
	private static final Map<String, MatchRuleOption> BY_ID = new LinkedHashMap<String, MatchRuleOption>();

	public static final MatchRuleOption DEFAULT_BEST_OF = register(
			MatchRuleOption.intBestOf(
					"default_best_of",
					"DefaultBestOf",
					"gui.ballsports.scoreboard.format",
					"gui.ballsports.rules.label.default_best_of",
					"gui.ballsports.rules.tip.default_best_of",
					MatchRuleOption.SportScope.SHARED,
					MatchRuleSettings::getDefaultBestOf,
					MatchRuleSettings::setDefaultBestOf));

	public static final MatchRuleOption DEFAULT_TARGET_POINTS = register(
			MatchRuleOption.intPoints(
					"default_target_points",
					"DefaultTargetPts",
					"gui.ballsports.scoreboard.target_points",
					"gui.ballsports.rules.label.default_target_points",
					"gui.ballsports.rules.tip.default_target_points",
					MatchRuleOption.SportScope.SHARED,
					11,
					MatchRuleSettings.MIN_TARGET_POINTS,
					MatchRuleSettings.MAX_TARGET_POINTS,
					1,
					MatchRuleSettings::getDefaultTargetPoints,
					MatchRuleSettings::setDefaultTargetPoints));

	public static final MatchRuleOption MATCH_START_PREP_SECONDS = register(
			MatchRuleOption.intSeconds(
					"match_start_prep_seconds",
					"MatchStartPrepSec",
					"gui.ballsports.scoreboard.rule.match_start_prep",
					"gui.ballsports.rules.label.match_start_prep",
					"gui.ballsports.rules.tip.match_start_prep",
					MatchRuleOption.SportScope.SHARED,
					MatchRuleSettings.DEFAULT_START_PREP_SECONDS,
					MatchRuleSettings.MIN_SIDE_SWITCH_SECONDS,
					MatchRuleSettings.MAX_SIDE_SWITCH_SECONDS,
					MatchRuleSettings.SIDE_SWITCH_STEP_SECONDS,
					MatchRuleSettings::getMatchStartPrepSeconds,
					MatchRuleSettings::setMatchStartPrepSeconds));

	public static final MatchRuleOption GAME_BREAK_SWITCH_SECONDS = register(
			MatchRuleOption.intSeconds(
					"game_break_switch_seconds",
					"GameBreakSwitchSec",
					"gui.ballsports.scoreboard.rule.game_break_switch",
					"gui.ballsports.rules.label.game_break_switch",
					"gui.ballsports.rules.tip.game_break_switch",
					MatchRuleOption.SportScope.SHARED,
					MatchRuleSettings.DEFAULT_SIDE_SWITCH_SECONDS,
					MatchRuleSettings.MIN_SIDE_SWITCH_SECONDS,
					MatchRuleSettings.MAX_SIDE_SWITCH_SECONDS,
					MatchRuleSettings.SIDE_SWITCH_STEP_SECONDS,
					MatchRuleSettings::getGameBreakSwitchSeconds,
					MatchRuleSettings::setGameBreakSwitchSeconds));

	public static final MatchRuleOption MID_GAME_SWITCH_SECONDS = register(
			MatchRuleOption.intSeconds(
					"mid_game_switch_seconds",
					"MidGameSwitchSec",
					"gui.ballsports.scoreboard.rule.mid_game_switch",
					"gui.ballsports.rules.label.mid_game_switch",
					"gui.ballsports.rules.tip.mid_game_switch",
					MatchRuleOption.SportScope.SHARED,
					MatchRuleSettings.DEFAULT_SIDE_SWITCH_SECONDS,
					MatchRuleSettings.MIN_SIDE_SWITCH_SECONDS,
					MatchRuleSettings.MAX_SIDE_SWITCH_SECONDS,
					MatchRuleSettings.SIDE_SWITCH_STEP_SECONDS,
					MatchRuleSettings::getMidGameSwitchSeconds,
					MatchRuleSettings::setMidGameSwitchSeconds));

	public static final MatchRuleOption STAMINA_ENABLED = register(
			MatchRuleOption.boolToggle(
					"stamina_enabled",
					"StaminaEnabled",
					"gui.ballsports.scoreboard.stamina_rule",
					"gui.ballsports.rules.label.stamina_enabled",
					"gui.ballsports.rules.tip.stamina_enabled",
					MatchRuleOption.SportScope.SHARED,
					true,
					MatchRuleSettings::isStaminaEnabled,
					MatchRuleSettings::setStaminaEnabled));

	public static final MatchRuleOption STAMINA_DRAIN_PERCENT = register(
			MatchRuleOption.intPercent(
					"stamina_drain_percent",
					"StaminaDrainPct",
					"gui.ballsports.scoreboard.rule.stamina_drain_percent",
					"gui.ballsports.rules.label.stamina_drain_percent",
					"gui.ballsports.rules.tip.stamina_drain_percent",
					MatchRuleOption.SportScope.SHARED,
					MatchRuleSettings.DEFAULT_STAMINA_DRAIN_PERCENT,
					MatchRuleSettings.MIN_STAMINA_DRAIN_PERCENT,
					MatchRuleSettings.MAX_STAMINA_DRAIN_PERCENT,
					MatchRuleSettings.STAMINA_DRAIN_STEP_PERCENT,
					MatchRuleSettings::getStaminaDrainPercent,
					MatchRuleSettings::setStaminaDrainPercent));

	public static final MatchRuleOption REFILL_STAMINA_BETWEEN_GAMES = register(
			MatchRuleOption.boolToggle(
					"refill_stamina_between_games",
					"RefillStaminaGames",
					"gui.ballsports.scoreboard.rule.refill_stamina_games",
					"gui.ballsports.rules.label.refill_stamina_games",
					"gui.ballsports.rules.tip.refill_stamina_games",
					MatchRuleOption.SportScope.SHARED,
					false,
					MatchRuleSettings::isRefillStaminaBetweenGames,
					MatchRuleSettings::setRefillStaminaBetweenGames));

	public static final MatchRuleOption ALLOW_AUTO_HAND = register(
			MatchRuleOption.boolToggle(
					"allow_auto_hand",
					"AllowAutoHand",
					"gui.ballsports.scoreboard.auto_hand",
					"gui.ballsports.rules.label.auto_hand",
					"gui.ballsports.rules.tip.auto_hand",
					MatchRuleOption.SportScope.PINGPONG_ONLY,
					true,
					MatchRuleSettings::isAllowAutoHand,
					MatchRuleSettings::setAllowAutoHand));

	public static final MatchRuleOption ALLOW_AUTO_TILT = register(
			MatchRuleOption.boolToggle(
					"allow_auto_tilt",
					"AllowAutoTilt",
					"gui.ballsports.scoreboard.auto_tilt",
					"gui.ballsports.rules.label.auto_tilt",
					"gui.ballsports.rules.tip.auto_tilt",
					MatchRuleOption.SportScope.PINGPONG_ONLY,
					true,
					MatchRuleSettings::isAllowAutoTilt,
					MatchRuleSettings::setAllowAutoTilt));

	public static final MatchRuleOption ALLOW_AUTO_SIDE = register(
			MatchRuleOption.boolToggle(
					"allow_auto_side",
					"AllowAutoSide",
					"gui.ballsports.scoreboard.auto_side",
					"gui.ballsports.rules.label.auto_side",
					"gui.ballsports.rules.tip.auto_side",
					MatchRuleOption.SportScope.PINGPONG_ONLY,
					true,
					MatchRuleSettings::isAllowAutoSide,
					MatchRuleSettings::setAllowAutoSide));

	public static final MatchRuleOption ALLOW_AUTO_POWER = register(
			MatchRuleOption.boolToggle(
					"allow_auto_power",
					"AllowAutoPower",
					"gui.ballsports.scoreboard.auto_power",
					"gui.ballsports.rules.label.auto_power",
					"gui.ballsports.rules.tip.auto_power",
					MatchRuleOption.SportScope.SHARED,
					true,
					MatchRuleSettings::isAllowAutoPower,
					MatchRuleSettings::setAllowAutoPower));

	private MatchRuleRegistry() {
	}

	public static MatchRuleOption register(MatchRuleOption option) {
		if (option == null || option.id == null || BY_ID.containsKey(option.id)) {
			throw new IllegalArgumentException("Duplicate or null MatchRuleOption id: " + (option == null ? "null" : option.id));
		}
		OPTIONS.add(option);
		BY_ID.put(option.id, option);
		return option;
	}

	public static List<MatchRuleOption> allOptions() {
		return Collections.unmodifiableList(OPTIONS);
	}

	public static List<MatchRuleOption> optionsForSport(SportType sport) {
		List<MatchRuleOption> filtered = new ArrayList<MatchRuleOption>();
		for (int i = 0; i < OPTIONS.size(); i++) {
			MatchRuleOption opt = OPTIONS.get(i);
			if (opt.appliesTo(sport)) {
				filtered.add(opt);
			}
		}
		return filtered;
	}

	public static MatchRuleOption byId(String id) {
		return id == null ? null : BY_ID.get(id);
	}
}
