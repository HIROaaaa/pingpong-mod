package com.whale.ballsports.core.client;

import com.whale.ballsports.core.match.BallSportsMatchConfig;
import com.whale.ballsports.core.match.MatchRuleOption;
import com.whale.ballsports.core.match.MatchRuleSettings;
import com.whale.ballsports.core.net.ModNetworking;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.text.OrderedText;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;

import java.util.ArrayList;
import java.util.List;

/**
 * 数据驱动的运动专属二级设置界面：
 * 按 {@link SportSettingsEntry} 展示该运动的「操控与辅助」与「比赛规则默认值（独立配置）」。
 * 自适应屏幕高度并支持内容区滚动，确保 GUI Scale 2/3/4 下底部「返回」按钮绝不裁切越界。
 */
public class SportSettingsScreen extends Screen {

	private static final int TAB_CONTROLS = 0;
	private static final int TAB_RULES = 1;
	private static final int ROW_H = 26;

	private final Screen parent;
	private final SportSettingsEntry entry;

	private int activeTab = TAB_CONTROLS;
	private int scrollOffset = 0;
	private int maxScroll = 0;

	private int panelW;
	private int panelH;
	private int panelLeft;
	private int panelTop;
	private int cardTop;
	private int cardBottom;
	private int visibleRows;

	private ButtonWidget tabControlsBtn;
	private ButtonWidget tabRulesBtn;
	private ButtonWidget scrollUpBtn;
	private ButtonWidget scrollDownBtn;
	private ButtonWidget backBtn;

	private final List<ControlRowWidget> controlRows = new ArrayList<ControlRowWidget>();
	private final List<RuleRowWidget> ruleRows = new ArrayList<RuleRowWidget>();

	private static final class ControlRowWidget {
		final SportSettingsEntry.ControlDescriptor desc;
		final ButtonWidget actionBtn;

		ControlRowWidget(SportSettingsEntry.ControlDescriptor desc, ButtonWidget actionBtn) {
			this.desc = desc;
			this.actionBtn = actionBtn;
		}
	}

	private static final class RuleRowWidget {
		final MatchRuleOption option;
		final ButtonWidget toggleBtn;
		final ButtonWidget minusBtn;
		final ButtonWidget plusBtn;
		int rowY;
		boolean visible;

		RuleRowWidget(MatchRuleOption option, ButtonWidget toggleBtn, ButtonWidget minusBtn, ButtonWidget plusBtn) {
			this.option = option;
			this.toggleBtn = toggleBtn;
			this.minusBtn = minusBtn;
			this.plusBtn = plusBtn;
		}
	}

	public SportSettingsScreen(Screen parent, SportSettingsEntry entry) {
		super(Text.translatable(entry.titleKey));
		this.parent = parent;
		this.entry = entry;
	}

	@Override
	protected void init() {
		this.controlRows.clear();
		this.ruleRows.clear();

		this.panelW = Math.min(316, Math.max(252, this.width - 16));
		this.panelH = Math.min(224, Math.max(152, this.height - 14));
		this.panelLeft = (this.width - this.panelW) / 2;
		this.panelTop = Math.max(6, (this.height - this.panelH) / 2);

		this.cardTop = this.panelTop + 44;
		this.cardBottom = this.panelTop + this.panelH - 30;
		this.visibleRows = Math.max(2, (this.cardBottom - this.cardTop - 8) / ROW_H);

		int tabW = (this.panelW - 30) / 2;
		this.tabControlsBtn = this.addDrawableChild(ButtonWidget.builder(
						Text.translatable("gui.ballsports.settings.sport_tab.controls"), b -> {
							this.activeTab = TAB_CONTROLS;
							this.scrollOffset = 0;
							refreshLayout();
						})
				.dimensions(this.panelLeft + 12, this.panelTop + 22, tabW, 18).build());
		this.tabRulesBtn = this.addDrawableChild(ButtonWidget.builder(
						Text.translatable("gui.ballsports.settings.sport_tab.rules"), b -> {
							this.activeTab = TAB_RULES;
							this.scrollOffset = 0;
							refreshLayout();
						})
				.dimensions(this.panelLeft + 18 + tabW, this.panelTop + 22, tabW, 18).build());

		List<SportSettingsEntry.ControlDescriptor> controls = this.entry.controls();
		for (int i = 0; i < controls.size(); i++) {
			final SportSettingsEntry.ControlDescriptor desc = controls.get(i);
			ButtonWidget btn = this.addDrawableChild(ButtonWidget.builder(Text.empty(), b -> {
				if (desc.kind == SportSettingsEntry.ControlDescriptor.Kind.SUBSCREEN && desc.subScreenFactory != null) {
					if (this.client != null) {
						this.client.setScreen(desc.subScreenFactory.apply(this));
					}
				} else if (desc.onPress != null) {
					desc.onPress.run();
					refreshLayout();
				}
			}).dimensions(this.panelLeft + this.panelW - 122, this.cardTop + 6, 102, 20).build());
			this.controlRows.add(new ControlRowWidget(desc, btn));
		}

		List<MatchRuleOption> rules = this.entry.matchRules();
		for (int i = 0; i < rules.size(); i++) {
			final MatchRuleOption opt = rules.get(i);
			if (!opt.isIntKind()) {
				ButtonWidget toggle = this.addDrawableChild(ButtonWidget.builder(Text.empty(), b -> {
					toggleSportRule(opt);
				}).dimensions(this.panelLeft + this.panelW - 122, this.cardTop + 6, 102, 20).build());
				this.ruleRows.add(new RuleRowWidget(opt, toggle, null, null));
			} else {
				ButtonWidget minus = this.addDrawableChild(ButtonWidget.builder(Text.literal(opt.stepDeltaLabel(-1)), b -> {
					int stepDir = (opt.kind == MatchRuleOption.ValueKind.INT_POINTS && Screen.hasShiftDown()) ? -5 : -1;
					stepSportRule(opt, stepDir);
				}).dimensions(this.panelLeft + this.panelW - 134, this.cardTop + 6, 30, 20).build());
				ButtonWidget plus = this.addDrawableChild(ButtonWidget.builder(Text.literal(opt.stepDeltaLabel(1)), b -> {
					int stepDir = (opt.kind == MatchRuleOption.ValueKind.INT_POINTS && Screen.hasShiftDown()) ? 5 : 1;
					stepSportRule(opt, stepDir);
				}).dimensions(this.panelLeft + this.panelW - 48, this.cardTop + 6, 30, 20).build());
				this.ruleRows.add(new RuleRowWidget(opt, null, minus, plus));
			}
		}

		this.scrollUpBtn = this.addDrawableChild(ButtonWidget.builder(Text.literal("▲"), b -> {
			this.scrollOffset = Math.max(0, this.scrollOffset - 1);
			refreshLayout();
		}).dimensions(this.panelLeft + this.panelW - 44, this.panelTop + this.panelH - 24, 18, 18).build());
		this.scrollDownBtn = this.addDrawableChild(ButtonWidget.builder(Text.literal("▼"), b -> {
			this.scrollOffset = Math.min(this.maxScroll, this.scrollOffset + 1);
			refreshLayout();
		}).dimensions(this.panelLeft + this.panelW - 24, this.panelTop + this.panelH - 24, 18, 18).build());

		this.backBtn = this.addDrawableChild(ButtonWidget.builder(Text.translatable("gui.ballsports.settings.back"), b -> close())
				.dimensions(this.panelLeft + this.panelW / 2 - 55, this.panelTop + this.panelH - 24, 110, 18).build());

		refreshLayout();
	}

	public void refreshFromSync() {
		refreshLayout();
	}

	private void stepSportRule(MatchRuleOption opt, int direction) {
		int cur = BallSportsMatchConfig.getDefaultRuleInt(this.entry.sportType, opt.id);
		int nextVal = opt.stepValue(cur, direction);
		BallSportsMatchConfig.setDefaultRuleInt(this.entry.sportType, opt.id, nextVal);
		if (this.client != null && this.client.getNetworkHandler() != null) {
			ModNetworking.sendGlobalMatchRule(this.entry.sportType, opt.id, false, nextVal);
		}
		refreshLayout();
	}

	private void toggleSportRule(MatchRuleOption opt) {
		int cur = BallSportsMatchConfig.getDefaultRuleInt(this.entry.sportType, opt.id);
		int nextVal = cur == 0 ? 1 : 0;
		BallSportsMatchConfig.setDefaultRuleInt(this.entry.sportType, opt.id, nextVal);
		if (this.client != null && this.client.getNetworkHandler() != null) {
			ModNetworking.sendGlobalMatchRule(this.entry.sportType, opt.id, false, nextVal);
		}
		refreshLayout();
	}

	private void refreshLayout() {
		this.tabControlsBtn.active = this.activeTab != TAB_CONTROLS;
		this.tabRulesBtn.active = this.activeTab != TAB_RULES;

		boolean showControls = this.activeTab == TAB_CONTROLS;
		int totalRows = showControls ? this.controlRows.size() : this.ruleRows.size();
		this.maxScroll = Math.max(0, totalRows - this.visibleRows);
		if (this.scrollOffset > this.maxScroll) {
			this.scrollOffset = this.maxScroll;
		}
		this.scrollUpBtn.visible = this.maxScroll > 0;
		this.scrollDownBtn.visible = this.maxScroll > 0;
		this.scrollUpBtn.active = this.scrollOffset > 0;
		this.scrollDownBtn.active = this.scrollOffset < this.maxScroll;

		int startY = this.cardTop + 6;
		for (int i = 0; i < this.controlRows.size(); i++) {
			ControlRowWidget row = this.controlRows.get(i);
			int relIdx = i - this.scrollOffset;
			boolean vis = showControls && relIdx >= 0 && relIdx < this.visibleRows;
			row.actionBtn.visible = vis;
			if (vis) {
				row.actionBtn.setY(startY + relIdx * ROW_H);
				row.actionBtn.setMessage(row.desc.valueTextSupplier.get());
			}
		}

		MatchRuleSettings defaults = BallSportsMatchConfig.defaultsCopy(this.entry.sportType);
		for (int i = 0; i < this.ruleRows.size(); i++) {
			RuleRowWidget row = this.ruleRows.get(i);
			int relIdx = i - this.scrollOffset;
			boolean vis = !showControls && relIdx >= 0 && relIdx < this.visibleRows;
			row.visible = vis;
			int ry = startY + relIdx * ROW_H;
			row.rowY = ry;
			if (row.toggleBtn != null) {
				row.toggleBtn.visible = vis;
				if (vis) {
					row.toggleBtn.setY(ry);
					row.toggleBtn.setMessage(row.option.formatValueText(defaults));
				}
			}
			if (row.minusBtn != null && row.plusBtn != null) {
				row.minusBtn.visible = vis;
				row.plusBtn.visible = vis;
				if (vis) {
					row.minusBtn.setY(ry);
					row.plusBtn.setY(ry);
					int val = row.option.getInt(defaults);
					row.minusBtn.active = val > row.option.minInt;
					row.plusBtn.active = val < row.option.maxInt;
				}
			}
		}
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
		if (this.maxScroll > 0) {
			if (verticalAmount < 0) {
				this.scrollOffset = Math.min(this.maxScroll, this.scrollOffset + 1);
				refreshLayout();
				return true;
			}
			if (verticalAmount > 0) {
				this.scrollOffset = Math.max(0, this.scrollOffset - 1);
				refreshLayout();
				return true;
			}
		}
		return super.mouseScrolled(mouseX, mouseY, horizontalAmount, verticalAmount);
	}

	@Override
	public void close() {
		if (this.client != null) {
			this.client.setScreen(this.parent);
		}
	}

	@Override
	public void renderBackground(DrawContext context, int mouseX, int mouseY, float delta) {
		super.renderBackground(context, mouseX, mouseY, delta);
		int left = this.panelLeft;
		int top = this.panelTop;

		context.fill(left, top, left + this.panelW, top + this.panelH, 0xEE161922);
		context.drawBorder(left, top, this.panelW, this.panelH, 0xFF4F5A6E);
		context.fill(left + 1, top + 1, left + this.panelW - 1, top + 3, this.entry.accentColor);

		// 内容主卡片
		context.fill(left + 12, this.cardTop, left + this.panelW - 12, this.cardBottom, 0xCC11151E);
		context.drawBorder(left + 12, this.cardTop, this.panelW - 24, this.cardBottom - this.cardTop, 0xFF394254);

		boolean showControls = this.activeTab == TAB_CONTROLS;
		int startY = this.cardTop + 6;
		int totalRows = showControls ? this.controlRows.size() : this.ruleRows.size();
		int shown = Math.min(this.visibleRows, Math.max(0, totalRows - this.scrollOffset));
		for (int i = 0; i < shown; i++) {
			int ry = startY + i * ROW_H;
			boolean hover = mouseX >= left + 16 && mouseX <= left + this.panelW - 16
					&& mouseY >= ry - 2 && mouseY <= ry + 22;
			int bg = hover ? 0x552B3548 : ((i & 1) == 0 ? 0x331D2432 : 0x22161C28);
			context.fill(left + 16, ry - 2, left + this.panelW - 16, ry + 22, bg);
		}

		if (!showControls) {
			for (int i = 0; i < this.ruleRows.size(); i++) {
				RuleRowWidget row = this.ruleRows.get(i);
				if (row.visible && row.minusBtn != null) {
					int boxLeft = left + this.panelW - 102;
					int boxRight = left + this.panelW - 50;
					context.fill(boxLeft, row.rowY, boxRight, row.rowY + 20, 0xEE0D1119);
					context.drawBorder(boxLeft, row.rowY, boxRight - boxLeft, 20, 0xFF3C475B);
				}
			}
		}
	}

	@Override
	public void render(DrawContext context, int mouseX, int mouseY, float delta) {
		super.render(context, mouseX, mouseY, delta);
		int left = this.panelLeft;
		int top = this.panelTop;
		context.drawCenteredTextWithShadow(this.textRenderer, this.title, left + this.panelW / 2, top + 8, 0xFFFFFF);

		boolean showControls = this.activeTab == TAB_CONTROLS;
		int startY = this.cardTop + 6;
		int totalRows = showControls ? this.controlRows.size() : this.ruleRows.size();
		int shown = Math.min(this.visibleRows, Math.max(0, totalRows - this.scrollOffset));

		MatchRuleSettings defaults = BallSportsMatchConfig.defaultsCopy(this.entry.sportType);
		if (showControls) {
			for (int i = 0; i < this.controlRows.size(); i++) {
				int relIdx = i - this.scrollOffset;
				if (relIdx < 0 || relIdx >= this.visibleRows) {
					continue;
				}
				int ry = startY + relIdx * ROW_H;
				context.drawTextWithShadow(this.textRenderer,
						Text.translatable(this.controlRows.get(i).desc.labelKey), left + 22, ry + 6, 0xFFE6ECF5);
			}
		} else {
			for (int i = 0; i < this.ruleRows.size(); i++) {
				RuleRowWidget row = this.ruleRows.get(i);
				if (!row.visible) {
					continue;
				}
				context.drawTextWithShadow(this.textRenderer,
						Text.translatable(row.option.labelKey), left + 22, row.rowY + 6, 0xFFE6ECF5);
				if (row.minusBtn != null) {
					int valueCenterX = left + this.panelW - 76;
					context.drawCenteredTextWithShadow(this.textRenderer,
							row.option.formatValueText(defaults), valueCenterX, row.rowY + 6, 0xFFFFFF);
				}
			}
		}

		if (this.maxScroll > 0) {
			String pageHint = (this.scrollOffset + 1) + "-" + (this.scrollOffset + shown) + "/" + totalRows;
			context.drawTextWithShadow(this.textRenderer, Text.literal(pageHint).formatted(Formatting.GRAY),
					left + 14, this.panelTop + this.panelH - 20, 0xFFFFFF);
		}

		drawRowTooltip(context, mouseX, mouseY);
	}

	private void drawRowTooltip(DrawContext context, int mouseX, int mouseY) {
		if (mouseX < this.panelLeft + 16 || mouseX > this.panelLeft + this.panelW - 16
				|| mouseY < this.cardTop || mouseY > this.cardBottom) {
			return;
		}
		String tipKey = null;
		int startY = this.cardTop + 6;
		if (this.activeTab == TAB_CONTROLS) {
			for (int i = 0; i < this.controlRows.size(); i++) {
				int relIdx = i - this.scrollOffset;
				if (relIdx < 0 || relIdx >= this.visibleRows) {
					continue;
				}
				int ry = startY + relIdx * ROW_H;
				if (mouseY >= ry - 2 && mouseY <= ry + 22) {
					tipKey = this.controlRows.get(i).desc.tooltipKey;
					break;
				}
			}
		} else {
			for (int i = 0; i < this.ruleRows.size(); i++) {
				RuleRowWidget row = this.ruleRows.get(i);
				if (row.visible && mouseY >= row.rowY - 2 && mouseY <= row.rowY + 22) {
					tipKey = row.option.tooltipKey;
					break;
				}
			}
		}
		if (tipKey != null) {
			List<OrderedText> lines = this.textRenderer.wrapLines(Text.translatable(tipKey), 195);
			context.drawOrderedTooltip(this.textRenderer, lines, mouseX, mouseY);
		}
	}
}
