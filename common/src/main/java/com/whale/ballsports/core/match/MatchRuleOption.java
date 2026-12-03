package com.whale.ballsports.core.match;

import net.minecraft.nbt.NbtCompound;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;

import java.util.function.BiConsumer;
import java.util.function.Function;

/**
 * 声明式比赛规则与设置项描述符（供 {@link MatchRuleRegistry} 统一管理）。
 *
 * <p>收敛字段 ID、本地化键、默认值、边界步长、NBT 持久化、网络收发与文本格式化，
 * 避免新增比赛机制时在 UI / 实体 / 指令 / 网络多处重复硬编码。</p>
 */
public final class MatchRuleOption {

	public enum ValueKind {
		INT_SECONDS,
		INT_PERCENT,
		BOOLEAN
	}

	public final String id;
	public final String nbtKey;
	public final String translationKey;
	public final ValueKind kind;
	public final int defaultInt;
	public final int minInt;
	public final int maxInt;
	public final int stepInt;
	public final boolean defaultBool;

	private final Function<MatchRuleSettings, Integer> intGetter;
	private final BiConsumer<MatchRuleSettings, Integer> intSetter;
	private final Function<MatchRuleSettings, Boolean> boolGetter;
	private final BiConsumer<MatchRuleSettings, Boolean> boolSetter;

	private MatchRuleOption(String id, String nbtKey, String translationKey, ValueKind kind,
							int defaultInt, int minInt, int maxInt, int stepInt, boolean defaultBool,
							Function<MatchRuleSettings, Integer> intGetter,
							BiConsumer<MatchRuleSettings, Integer> intSetter,
							Function<MatchRuleSettings, Boolean> boolGetter,
							BiConsumer<MatchRuleSettings, Boolean> boolSetter) {
		this.id = id;
		this.nbtKey = nbtKey;
		this.translationKey = translationKey;
		this.kind = kind;
		this.defaultInt = defaultInt;
		this.minInt = minInt;
		this.maxInt = maxInt;
		this.stepInt = Math.max(1, stepInt);
		this.defaultBool = defaultBool;
		this.intGetter = intGetter;
		this.intSetter = intSetter;
		this.boolGetter = boolGetter;
		this.boolSetter = boolSetter;
	}

	public static MatchRuleOption intSeconds(String id, String nbtKey, String translationKey,
											   int defaultVal, int minVal, int maxVal, int step,
											   Function<MatchRuleSettings, Integer> getter,
											   BiConsumer<MatchRuleSettings, Integer> setter) {
		return new MatchRuleOption(id, nbtKey, translationKey, ValueKind.INT_SECONDS,
				defaultVal, minVal, maxVal, step, false, getter, setter, null, null);
	}

	public static MatchRuleOption intPercent(String id, String nbtKey, String translationKey,
											   int defaultVal, int minVal, int maxVal, int step,
											   Function<MatchRuleSettings, Integer> getter,
											   BiConsumer<MatchRuleSettings, Integer> setter) {
		return new MatchRuleOption(id, nbtKey, translationKey, ValueKind.INT_PERCENT,
				defaultVal, minVal, maxVal, step, false, getter, setter, null, null);
	}

	public static MatchRuleOption boolToggle(String id, String nbtKey, String translationKey,
											   boolean defaultVal,
											   Function<MatchRuleSettings, Boolean> getter,
											   BiConsumer<MatchRuleSettings, Boolean> setter) {
		return new MatchRuleOption(id, nbtKey, translationKey, ValueKind.BOOLEAN,
				0, 0, 1, 1, defaultVal, null, null, getter, setter);
	}

	public boolean isIntKind() {
		return this.kind != ValueKind.BOOLEAN;
	}

	public int clampInt(int raw) {
		return Math.max(this.minInt, Math.min(this.maxInt, raw));
	}

	/** 纯计算步进后的值（无副作用），供客户端发起幂等设定请求时使用。 */
	public int stepValue(int current, int direction) {
		if (!isIntKind()) {
			return current == 0 ? 1 : 0;
		}
		int delta = direction >= 0 ? this.stepInt : -this.stepInt;
		return clampInt(current + delta);
	}

	public int getInt(MatchRuleSettings settings) {
		if (!isIntKind()) {
			return getBoolean(settings) ? 1 : 0;
		}
		Integer v = this.intGetter.apply(settings);
		return clampInt(v != null ? v.intValue() : this.defaultInt);
	}

	public void setInt(MatchRuleSettings settings, int raw) {
		if (!isIntKind()) {
			setBoolean(settings, raw != 0);
			return;
		}
		this.intSetter.accept(settings, Integer.valueOf(clampInt(raw)));
	}

	public boolean getBoolean(MatchRuleSettings settings) {
		if (isIntKind()) {
			return getInt(settings) > 0;
		}
		Boolean b = this.boolGetter.apply(settings);
		return b != null ? b.booleanValue() : this.defaultBool;
	}

	public void setBoolean(MatchRuleSettings settings, boolean value) {
		if (isIntKind()) {
			setInt(settings, value ? this.defaultInt : this.minInt);
			return;
		}
		this.boolSetter.accept(settings, Boolean.valueOf(value));
	}

	public void writeNbt(NbtCompound nbt, MatchRuleSettings settings) {
		if (isIntKind()) {
			nbt.putInt(this.nbtKey, getInt(settings));
		} else {
			nbt.putBoolean(this.nbtKey, getBoolean(settings));
		}
	}

	/** 读取 NBT 时若缺失对应键（如旧版本存档），自动回落到全局默认配置 {@code fallbackDefaults}。 */
	public void readNbt(NbtCompound nbt, MatchRuleSettings settings, MatchRuleSettings fallbackDefaults) {
		if (isIntKind()) {
			int fallback = fallbackDefaults != null ? getInt(fallbackDefaults) : this.defaultInt;
			int raw = nbt.contains(this.nbtKey) ? nbt.getInt(this.nbtKey) : fallback;
			setInt(settings, raw);
		} else {
			boolean fallback = fallbackDefaults != null ? getBoolean(fallbackDefaults) : this.defaultBool;
			boolean raw = nbt.contains(this.nbtKey) ? nbt.getBoolean(this.nbtKey) : fallback;
			setBoolean(settings, raw);
		}
	}

	public void writeBuf(PacketByteBuf buf, MatchRuleSettings settings) {
		if (isIntKind()) {
			buf.writeVarInt(getInt(settings));
		} else {
			buf.writeBoolean(getBoolean(settings));
		}
	}

	public void readBuf(PacketByteBuf buf, MatchRuleSettings settings) {
		if (isIntKind()) {
			setInt(settings, buf.readVarInt());
		} else {
			setBoolean(settings, buf.readBoolean());
		}
	}

	public Text formatValueText(MatchRuleSettings settings) {
		if (this.kind == ValueKind.INT_SECONDS) {
			int sec = getInt(settings);
			if (sec <= 0) {
				return Text.translatable("gui.ballsports.rule.seconds_off").formatted(Formatting.GRAY);
			}
			return Text.translatable("gui.ballsports.rule.seconds_val", sec).formatted(Formatting.AQUA);
		}
		if (this.kind == ValueKind.INT_PERCENT) {
			int pct = getInt(settings);
			Formatting color = pct < 100 ? Formatting.GREEN : (pct > 100 ? Formatting.GOLD : Formatting.AQUA);
			return Text.translatable("gui.ballsports.rule.percent_val", pct).formatted(color);
		}
		boolean on = getBoolean(settings);
		return Text.translatable(on ? "hud.ballsports.short.on" : "hud.ballsports.short.off")
				.formatted(on ? Formatting.GREEN : Formatting.RED);
	}

	public Text formatRowLabel(MatchRuleSettings settings) {
		return Text.translatable(this.translationKey, formatValueText(settings));
	}
}
