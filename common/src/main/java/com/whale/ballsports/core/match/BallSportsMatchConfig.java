package com.whale.ballsports.core.match;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.whale.ballsports.BallSportsMod;
import com.whale.ballsports.core.platform.BallSportsServices;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * 模组通用比赛机制默认配置与持久化（保存在 {@code config/ballsports-match.json}）。
 *
 * <p>新放置记分牌或缺少对应旧 NBT 字段的记分牌均继承此处全局默认值；
 * 可由客户端设置菜单（Forge ConfigScreen / Ctrl+]）、记分牌或 {@code /ballsports config} 指令修改并立即持久化。</p>
 */
public final class BallSportsMatchConfig {

	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static final Path CONFIG_PATH = BallSportsServices.PLATFORM.configDir().resolve("ballsports-match.json");

	public static final class Data {
		public int configVersion = 2;
		public int defaultGameBreakSwitchSeconds = MatchRuleSettings.DEFAULT_SIDE_SWITCH_SECONDS;
		public int defaultMidGameSwitchSeconds = MatchRuleSettings.DEFAULT_SIDE_SWITCH_SECONDS;
		public int defaultMatchStartPrepSeconds = MatchRuleSettings.DEFAULT_START_PREP_SECONDS;
		public boolean defaultStaminaEnabled = true;
		public int defaultStaminaDrainPercent = MatchRuleSettings.DEFAULT_STAMINA_DRAIN_PERCENT;
	}

	private static final MatchRuleSettings DEFAULTS = new MatchRuleSettings();
	private static boolean loaded = false;

	private BallSportsMatchConfig() {
	}

	public static synchronized void load() {
		if (Files.exists(CONFIG_PATH)) {
			try (BufferedReader reader = Files.newBufferedReader(CONFIG_PATH, StandardCharsets.UTF_8)) {
				Data raw = GSON.fromJson(reader, Data.class);
				if (raw != null) {
					int gb = raw.defaultGameBreakSwitchSeconds;
					int mg = raw.defaultMidGameSwitchSeconds;
					if (raw.configVersion < 2 && gb == 30 && mg == 30) {
						gb = MatchRuleSettings.DEFAULT_SIDE_SWITCH_SECONDS;
						mg = MatchRuleSettings.DEFAULT_SIDE_SWITCH_SECONDS;
					}
					DEFAULTS.setGameBreakSwitchSeconds(gb);
					DEFAULTS.setMidGameSwitchSeconds(mg);
					DEFAULTS.setMatchStartPrepSeconds(raw.defaultMatchStartPrepSeconds);
					DEFAULTS.setStaminaEnabled(raw.defaultStaminaEnabled);
					DEFAULTS.setStaminaDrainPercent(raw.defaultStaminaDrainPercent);
					if (raw.configVersion < 2) {
						save();
					}
				}
			} catch (Exception e) {
				BallSportsMod.LOGGER.warn("[ballsports] 读取比赛全局配置失败，使用默认值", e);
			}
		} else {
			save();
		}
		loaded = true;
	}

	public static synchronized void save() {
		Data out = new Data();
		out.configVersion = 2;
		out.defaultGameBreakSwitchSeconds = DEFAULTS.getGameBreakSwitchSeconds();
		out.defaultMidGameSwitchSeconds = DEFAULTS.getMidGameSwitchSeconds();
		out.defaultMatchStartPrepSeconds = DEFAULTS.getMatchStartPrepSeconds();
		out.defaultStaminaEnabled = DEFAULTS.isStaminaEnabled();
		out.defaultStaminaDrainPercent = DEFAULTS.getStaminaDrainPercent();
		try {
			Files.createDirectories(CONFIG_PATH.getParent());
			try (BufferedWriter writer = Files.newBufferedWriter(CONFIG_PATH, StandardCharsets.UTF_8)) {
				GSON.toJson(out, writer);
			}
		} catch (Exception e) {
			BallSportsMod.LOGGER.warn("[ballsports] 保存比赛全局配置失败", e);
		}
	}

	private static void ensureLoaded() {
		if (!loaded) {
			load();
		}
	}

	public static synchronized MatchRuleSettings defaultsCopy() {
		ensureLoaded();
		return DEFAULTS.copy();
	}

	public static synchronized int getDefaultGameBreakSwitchSeconds() {
		ensureLoaded();
		return DEFAULTS.getGameBreakSwitchSeconds();
	}

	public static synchronized int getDefaultMidGameSwitchSeconds() {
		ensureLoaded();
		return DEFAULTS.getMidGameSwitchSeconds();
	}

	public static synchronized int getDefaultMatchStartPrepSeconds() {
		ensureLoaded();
		return DEFAULTS.getMatchStartPrepSeconds();
	}

	public static synchronized int getDefaultStaminaDrainPercent() {
		ensureLoaded();
		return DEFAULTS.getStaminaDrainPercent();
	}

	public static synchronized int getDefaultRuleInt(String ruleId) {
		ensureLoaded();
		MatchRuleOption opt = MatchRuleRegistry.byId(ruleId);
		return opt != null ? opt.getInt(DEFAULTS) : 0;
	}

	public static synchronized boolean setDefaultRuleInt(String ruleId, int value) {
		ensureLoaded();
		if (!DEFAULTS.applyOptionInt(ruleId, value)) {
			return false;
		}
		save();
		return true;
	}

	public static synchronized int stepDefaultRule(String ruleId, int direction) {
		ensureLoaded();
		MatchRuleOption opt = MatchRuleRegistry.byId(ruleId);
		if (opt == null) {
			return 0;
		}
		DEFAULTS.stepOption(ruleId, direction);
		save();
		return opt.getInt(DEFAULTS);
	}
}
