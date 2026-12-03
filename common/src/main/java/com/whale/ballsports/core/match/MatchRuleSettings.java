package com.whale.ballsports.core.match;

import net.minecraft.nbt.NbtCompound;
import net.minecraft.network.PacketByteBuf;

import java.util.List;

/**
 * 单场比赛 / 全局默认的规则与机制参数集合。
 *
 * <p>配合 {@link MatchRuleRegistry} 与 {@link MatchRuleOption} 使用：所有注册项统一读写 NBT、同步网络包与步进调节。</p>
 */
public final class MatchRuleSettings {

	public static final int DEFAULT_SIDE_SWITCH_SECONDS = 10;
	public static final int DEFAULT_START_PREP_SECONDS = 10;
	public static final int MIN_SIDE_SWITCH_SECONDS = 0;
	public static final int MAX_SIDE_SWITCH_SECONDS = 60;
	public static final int SIDE_SWITCH_STEP_SECONDS = 5;

	public static final int DEFAULT_STAMINA_DRAIN_PERCENT = 100;
	public static final int MIN_STAMINA_DRAIN_PERCENT = 25;
	public static final int MAX_STAMINA_DRAIN_PERCENT = 200;
	public static final int STAMINA_DRAIN_STEP_PERCENT = 25;

	private int gameBreakSwitchSeconds = DEFAULT_SIDE_SWITCH_SECONDS;
	private int midGameSwitchSeconds = DEFAULT_SIDE_SWITCH_SECONDS;
	private int matchStartPrepSeconds = DEFAULT_START_PREP_SECONDS;
	private boolean staminaEnabled = true;
	private int staminaDrainPercent = DEFAULT_STAMINA_DRAIN_PERCENT;
	private boolean allowAutoHand = true;
	private boolean allowAutoTilt = true;
	private boolean allowAutoSide = true;
	private boolean allowAutoPower = true;

	public MatchRuleSettings() {
	}

	public static MatchRuleSettings fromGlobalDefaults() {
		return BallSportsMatchConfig.defaultsCopy();
	}

	public MatchRuleSettings copy() {
		MatchRuleSettings out = new MatchRuleSettings();
		out.copyFrom(this);
		return out;
	}

	public void copyFrom(MatchRuleSettings other) {
		if (other == null) {
			return;
		}
		this.gameBreakSwitchSeconds = other.gameBreakSwitchSeconds;
		this.midGameSwitchSeconds = other.midGameSwitchSeconds;
		this.matchStartPrepSeconds = other.matchStartPrepSeconds;
		this.staminaEnabled = other.staminaEnabled;
		this.staminaDrainPercent = other.staminaDrainPercent;
		this.allowAutoHand = other.allowAutoHand;
		this.allowAutoTilt = other.allowAutoTilt;
		this.allowAutoSide = other.allowAutoSide;
		this.allowAutoPower = other.allowAutoPower;
	}

	public int getGameBreakSwitchSeconds() {
		return this.gameBreakSwitchSeconds;
	}

	public void setGameBreakSwitchSeconds(int seconds) {
		this.gameBreakSwitchSeconds = Math.max(MIN_SIDE_SWITCH_SECONDS, Math.min(MAX_SIDE_SWITCH_SECONDS, seconds));
	}

	public int getMidGameSwitchSeconds() {
		return this.midGameSwitchSeconds;
	}

	public void setMidGameSwitchSeconds(int seconds) {
		this.midGameSwitchSeconds = Math.max(MIN_SIDE_SWITCH_SECONDS, Math.min(MAX_SIDE_SWITCH_SECONDS, seconds));
	}

	public int getMatchStartPrepSeconds() {
		return this.matchStartPrepSeconds;
	}

	public void setMatchStartPrepSeconds(int seconds) {
		this.matchStartPrepSeconds = Math.max(MIN_SIDE_SWITCH_SECONDS, Math.min(MAX_SIDE_SWITCH_SECONDS, seconds));
	}

	public boolean isStaminaEnabled() {
		return this.staminaEnabled;
	}

	public void setStaminaEnabled(boolean staminaEnabled) {
		this.staminaEnabled = staminaEnabled;
	}

	public int getStaminaDrainPercent() {
		return this.staminaDrainPercent;
	}

	public void setStaminaDrainPercent(int percent) {
		this.staminaDrainPercent = Math.max(MIN_STAMINA_DRAIN_PERCENT, Math.min(MAX_STAMINA_DRAIN_PERCENT, percent));
	}

	public boolean isAllowAutoHand() {
		return this.allowAutoHand;
	}

	public void setAllowAutoHand(boolean allowAutoHand) {
		this.allowAutoHand = allowAutoHand;
	}

	public boolean isAllowAutoTilt() {
		return this.allowAutoTilt;
	}

	public void setAllowAutoTilt(boolean allowAutoTilt) {
		this.allowAutoTilt = allowAutoTilt;
	}

	public boolean isAllowAutoSide() {
		return this.allowAutoSide;
	}

	public void setAllowAutoSide(boolean allowAutoSide) {
		this.allowAutoSide = allowAutoSide;
	}

	public boolean isAllowAutoPower() {
		return this.allowAutoPower;
	}

	public void setAllowAutoPower(boolean allowAutoPower) {
		this.allowAutoPower = allowAutoPower;
	}

	public boolean applyOptionInt(String ruleId, int rawValue) {
		MatchRuleOption opt = MatchRuleRegistry.byId(ruleId);
		if (opt == null) {
			return false;
		}
		opt.setInt(this, rawValue);
		return true;
	}

	public boolean stepOption(String ruleId, int direction) {
		MatchRuleOption opt = MatchRuleRegistry.byId(ruleId);
		if (opt == null) {
			return false;
		}
		if (opt.kind == MatchRuleOption.ValueKind.BOOLEAN) {
			opt.setBoolean(this, !opt.getBoolean(this));
		} else {
			int cur = opt.getInt(this);
			int delta = direction >= 0 ? opt.stepInt : -opt.stepInt;
			opt.setInt(this, cur + delta);
		}
		return true;
	}

	public void writeToNbt(NbtCompound nbt) {
		List<MatchRuleOption> all = MatchRuleRegistry.allOptions();
		for (int i = 0; i < all.size(); i++) {
			all.get(i).writeNbt(nbt, this);
		}
	}

	public void readFromNbt(NbtCompound nbt, MatchRuleSettings fallbackDefaults) {
		List<MatchRuleOption> all = MatchRuleRegistry.allOptions();
		for (int i = 0; i < all.size(); i++) {
			all.get(i).readNbt(nbt, this, fallbackDefaults);
		}
	}

	public void writeToBuf(PacketByteBuf buf) {
		List<MatchRuleOption> all = MatchRuleRegistry.allOptions();
		for (int i = 0; i < all.size(); i++) {
			all.get(i).writeBuf(buf, this);
		}
	}

	public void readFromBuf(PacketByteBuf buf) {
		List<MatchRuleOption> all = MatchRuleRegistry.allOptions();
		for (int i = 0; i < all.size(); i++) {
			all.get(i).readBuf(buf, this);
		}
	}
}
