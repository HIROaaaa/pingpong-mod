package com.whale.ballsports.core.client;

import com.whale.ballsports.core.match.MatchRuleOption;
import com.whale.ballsports.core.match.MatchRuleRegistry;
import com.whale.ballsports.core.match.SportType;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.item.ItemStack;
import net.minecraft.text.Text;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * 单个运动项目的二级设置菜单声明式描述符（由 {@link SportSettingsRegistry} 统一管理）。
 */
public final class SportSettingsEntry {

	/** 运动专属「操控与辅助」条目描述符（开关 / 档位循环 / 打开三级子菜单）。 */
	public static final class ControlDescriptor {
		public enum Kind {
			TOGGLE,
			CYCLE,
			SUBSCREEN
		}

		public final Kind kind;
		public final String labelKey;
		public final String tooltipKey;
		public final Supplier<Text> valueTextSupplier;
		public final Runnable onPress;
		public final Function<Screen, Screen> subScreenFactory;

		private ControlDescriptor(Kind kind, String labelKey, String tooltipKey,
								  Supplier<Text> valueTextSupplier, Runnable onPress,
								  Function<Screen, Screen> subScreenFactory) {
			this.kind = kind;
			this.labelKey = labelKey;
			this.tooltipKey = tooltipKey;
			this.valueTextSupplier = valueTextSupplier;
			this.onPress = onPress;
			this.subScreenFactory = subScreenFactory;
		}

		public static ControlDescriptor toggle(String labelKey, String tooltipKey,
											   Supplier<Text> valueTextSupplier, Runnable onToggle) {
			return new ControlDescriptor(Kind.TOGGLE, labelKey, tooltipKey, valueTextSupplier, onToggle, null);
		}

		public static ControlDescriptor cycle(String labelKey, String tooltipKey,
											  Supplier<Text> valueTextSupplier, Runnable onCycle) {
			return new ControlDescriptor(Kind.CYCLE, labelKey, tooltipKey, valueTextSupplier, onCycle, null);
		}

		public static ControlDescriptor subscreen(String labelKey, String tooltipKey,
												  Supplier<Text> buttonTextSupplier,
												  Function<Screen, Screen> subScreenFactory) {
			return new ControlDescriptor(Kind.SUBSCREEN, labelKey, tooltipKey, buttonTextSupplier, null, subScreenFactory);
		}
	}

	public final SportType sportType;
	public final String entryButtonKey;
	public final String titleKey;
	public final String summaryKey;
	public final int accentColor;
	public final Supplier<ItemStack> iconSupplier;
	private final List<ControlDescriptor> controls;

	public SportSettingsEntry(SportType sportType,
							  String entryButtonKey,
							  String titleKey,
							  String summaryKey,
							  int accentColor,
							  Supplier<ItemStack> iconSupplier,
							  List<ControlDescriptor> controls) {
		this.sportType = sportType;
		this.entryButtonKey = entryButtonKey;
		this.titleKey = titleKey;
		this.summaryKey = summaryKey;
		this.accentColor = accentColor;
		this.iconSupplier = iconSupplier;
		this.controls = Collections.unmodifiableList(new ArrayList<ControlDescriptor>(controls));
	}

	public List<ControlDescriptor> controls() {
		return this.controls;
	}

	public List<MatchRuleOption> matchRules() {
		return MatchRuleRegistry.optionsForSport(this.sportType);
	}
}
