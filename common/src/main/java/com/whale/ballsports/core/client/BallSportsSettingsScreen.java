package com.whale.ballsports.core.client;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.item.ItemStack;
import net.minecraft.text.OrderedText;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;

import java.util.ArrayList;
import java.util.List;

/**
 * 球类运动 Mod 主设置菜单（Ctrl+] 或 Forge 模组列表「配置」入口）：
 * <ul>
 *   <li>「运动设置」：从 {@link SportSettingsRegistry} 动态加载各运动的二级专属菜单入口；</li>
 *   <li>「通用设置」：仅保留跨运动全局 HUD 与模组级通用选项；</li>
 *   <li>自适配屏幕缩放（GUI Scale 2/3/4），保证底部「完成」按钮始终完整居于面板内且不贴边裁切。</li>
 * </ul>
 */
public class BallSportsSettingsScreen extends Screen {

	private static final int TAB_SPORTS = 0;
	private static final int TAB_GENERAL = 1;
	private static final int SPORT_ROW_H = 34;

	private final Screen parent;
	private int activeTab = TAB_SPORTS;
	private int scrollOffset = 0;
	private int maxScroll = 0;

	private int panelW;
	private int panelH;
	private int panelLeft;
	private int panelTop;
	private int cardTop;
	private int cardBottom;
	private int visibleSportRows;

	private ButtonWidget tabSportsBtn;
	private ButtonWidget tabGeneralBtn;
	private ButtonWidget scrollUpBtn;
	private ButtonWidget scrollDownBtn;
	private ButtonWidget staminaHudToggleBtn;

	private final List<SportRowButton> sportRows = new ArrayList<SportRowButton>();

	private static final class SportRowButton {
		final SportSettingsEntry entry;
		final ButtonWidget openBtn;
		int rowY;
		boolean visible;

		SportRowButton(SportSettingsEntry entry, ButtonWidget openBtn) {
			this.entry = entry;
			this.openBtn = openBtn;
		}
	}

	public BallSportsSettingsScreen(Screen parent) {
		super(Text.translatable("gui.ballsports.settings.title"));
		this.parent = parent;
	}

	@Override
	protected void init() {
		this.sportRows.clear();

		this.panelW = Math.min(316, Math.max(252, this.width - 16));
		this.panelH = Math.min(216, Math.max(152, this.height - 14));
		this.panelLeft = (this.width - this.panelW) / 2;
		this.panelTop = Math.max(6, (this.height - this.panelH) / 2);

		this.cardTop = this.panelTop + 46;
		this.cardBottom = this.panelTop + this.panelH - 30;
		this.visibleSportRows = Math.max(2, (this.cardBottom - this.cardTop - 8) / SPORT_ROW_H);

		int tabW = (this.panelW - 30) / 2;
		this.tabSportsBtn = this.addDrawableChild(ButtonWidget.builder(
						Text.translatable("gui.ballsports.settings.tab.sports"), b -> {
							this.activeTab = TAB_SPORTS;
							refreshLabels();
						})
				.dimensions(this.panelLeft + 12, this.panelTop + 23, tabW, 18).build());
		this.tabGeneralBtn = this.addDrawableChild(ButtonWidget.builder(
						Text.translatable("gui.ballsports.settings.tab.general"), b -> {
							this.activeTab = TAB_GENERAL;
							refreshLabels();
						})
				.dimensions(this.panelLeft + 18 + tabW, this.panelTop + 23, tabW, 18).build());

		List<SportSettingsEntry> entries = SportSettingsRegistry.allEntries();
		for (int i = 0; i < entries.size(); i++) {
			final SportSettingsEntry entry = entries.get(i);
			ButtonWidget openBtn = this.addDrawableChild(ButtonWidget.builder(
							Text.translatable("gui.ballsports.settings.open_sport_menu"), b -> {
								if (this.client != null) {
									this.client.setScreen(new SportSettingsScreen(this, entry));
								}
							})
					.dimensions(this.panelLeft + this.panelW - 96, this.cardTop + 8, 76, 20).build());
			this.sportRows.add(new SportRowButton(entry, openBtn));
		}

		this.staminaHudToggleBtn = this.addDrawableChild(ButtonWidget.builder(Text.empty(), b -> {
			BallSportsClientSettings.toggleShowStaminaHud();
			refreshLabels();
		}).dimensions(this.panelLeft + this.panelW - 122, this.cardTop + 10, 102, 20).build());

		this.scrollUpBtn = this.addDrawableChild(ButtonWidget.builder(Text.literal("▲"), b -> {
			this.scrollOffset = Math.max(0, this.scrollOffset - 1);
			refreshLabels();
		}).dimensions(this.panelLeft + this.panelW - 44, this.panelTop + this.panelH - 24, 18, 18).build());
		this.scrollDownBtn = this.addDrawableChild(ButtonWidget.builder(Text.literal("▼"), b -> {
			this.scrollOffset = Math.min(this.maxScroll, this.scrollOffset + 1);
			refreshLabels();
		}).dimensions(this.panelLeft + this.panelW - 24, this.panelTop + this.panelH - 24, 18, 18).build());

		this.addDrawableChild(ButtonWidget.builder(Text.translatable("gui.done"), b -> close())
				.dimensions(this.panelLeft + this.panelW / 2 - 55, this.panelTop + this.panelH - 24, 110, 18).build());

		refreshLabels();
	}

	private void refreshLabels() {
		this.tabSportsBtn.active = this.activeTab != TAB_SPORTS;
		this.tabGeneralBtn.active = this.activeTab != TAB_GENERAL;

		boolean showSports = this.activeTab == TAB_SPORTS;
		this.maxScroll = showSports ? Math.max(0, this.sportRows.size() - this.visibleSportRows) : 0;
		if (this.scrollOffset > this.maxScroll) {
			this.scrollOffset = this.maxScroll;
		}
		this.scrollUpBtn.visible = showSports && this.maxScroll > 0;
		this.scrollDownBtn.visible = showSports && this.maxScroll > 0;
		this.scrollUpBtn.active = this.scrollOffset > 0;
		this.scrollDownBtn.active = this.scrollOffset < this.maxScroll;

		int startY = this.cardTop + 6;
		for (int i = 0; i < this.sportRows.size(); i++) {
			SportRowButton row = this.sportRows.get(i);
			int relIdx = i - this.scrollOffset;
			boolean vis = showSports && relIdx >= 0 && relIdx < this.visibleSportRows;
			row.visible = vis;
			row.rowY = startY + relIdx * SPORT_ROW_H;
			row.openBtn.visible = vis;
			if (vis) {
				row.openBtn.setY(row.rowY + 5);
			}
		}

		this.staminaHudToggleBtn.visible = !showSports;
		this.staminaHudToggleBtn.setMessage(onOffBadge(BallSportsClientSettings.isShowStaminaHud()));
	}

	private static Text onOffBadge(boolean on) {
		return Text.translatable(on ? "hud.ballsports.short.on" : "hud.ballsports.short.off")
				.formatted(on ? Formatting.GREEN : Formatting.RED);
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
		if (this.activeTab == TAB_SPORTS && this.maxScroll > 0) {
			if (verticalAmount < 0) {
				this.scrollOffset = Math.min(this.maxScroll, this.scrollOffset + 1);
				refreshLabels();
				return true;
			}
			if (verticalAmount > 0) {
				this.scrollOffset = Math.max(0, this.scrollOffset - 1);
				refreshLabels();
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

		context.fill(left + 12, this.cardTop, left + this.panelW - 12, this.cardBottom, 0xCC11151E);
		context.drawBorder(left + 12, this.cardTop, this.panelW - 24, this.cardBottom - this.cardTop, 0xFF394254);

		if (this.activeTab == TAB_SPORTS) {
			for (int i = 0; i < this.sportRows.size(); i++) {
				SportRowButton row = this.sportRows.get(i);
				if (!row.visible) {
					continue;
				}
				boolean hover = mouseX >= left + 16 && mouseX <= left + this.panelW - 16
						&& mouseY >= row.rowY && mouseY <= row.rowY + 30;
				int bg = hover ? 0x552B3548 : 0x331D2432;
				context.fill(left + 16, row.rowY, left + this.panelW - 16, row.rowY + 30, bg);
				context.fill(left + 16, row.rowY, left + 19, row.rowY + 30, row.entry.accentColor);
				context.drawBorder(left + 16, row.rowY, this.panelW - 32, 30, 0x664A5568);
			}
		} else {
			int ry = this.cardTop + 10;
			boolean hover = mouseX >= left + 16 && mouseX <= left + this.panelW - 16
					&& mouseY >= ry - 2 && mouseY <= ry + 22;
			context.fill(left + 16, ry - 2, left + this.panelW - 16, ry + 22, hover ? 0x552B3548 : 0x331D2432);
		}
	}

	@Override
	public void render(DrawContext context, int mouseX, int mouseY, float delta) {
		super.render(context, mouseX, mouseY, delta);
		int left = this.panelLeft;
		int top = this.panelTop;
		context.drawCenteredTextWithShadow(this.textRenderer, this.title, left + this.panelW / 2, top + 8, 0xFFFFFF);

		if (this.activeTab == TAB_SPORTS) {
			for (int i = 0; i < this.sportRows.size(); i++) {
				SportRowButton row = this.sportRows.get(i);
				if (!row.visible) {
					continue;
				}
				ItemStack icon = row.entry.iconSupplier.get();
				if (icon != null && !icon.isEmpty()) {
					context.drawItem(icon, left + 24, row.rowY + 7);
				}
				context.drawTextWithShadow(this.textRenderer,
						Text.translatable(row.entry.entryButtonKey).formatted(Formatting.BOLD),
						left + 44, row.rowY + 5, 0xFFFFFF);
				context.drawTextWithShadow(this.textRenderer,
						Text.translatable(row.entry.summaryKey).formatted(Formatting.GRAY),
						left + 44, row.rowY + 17, 0xFFFFFF);
			}
		} else {
			int ry = this.cardTop + 10;
			context.drawTextWithShadow(this.textRenderer,
					Text.translatable("gui.ballsports.settings.label.stamina_hud"), left + 22, ry + 6, 0xFFE6ECF5);
			int noteY = Math.min(this.cardBottom - 26, ry + 36);
			List<OrderedText> note1 = this.textRenderer.wrapLines(
					Text.translatable("gui.ballsports.settings.note.general_isolation").formatted(Formatting.GRAY),
					this.panelW - 38);
			for (int i = 0; i < note1.size(); i++) {
				context.drawTextWithShadow(this.textRenderer, note1.get(i), left + 20, noteY + i * 11, 0xFFFFFF);
			}
		}

		drawRowTooltip(context, mouseX, mouseY);
	}

	private void drawRowTooltip(DrawContext context, int mouseX, int mouseY) {
		if (mouseX < this.panelLeft + 16 || mouseX > this.panelLeft + this.panelW - 16
				|| mouseY < this.cardTop || mouseY > this.cardBottom) {
			return;
		}
		if (this.activeTab == TAB_GENERAL) {
			int ry = this.cardTop + 10;
			if (mouseY >= ry - 2 && mouseY <= ry + 22) {
				List<OrderedText> lines = this.textRenderer.wrapLines(
						Text.translatable("gui.ballsports.settings.tip.stamina_hud"), 195);
				context.drawOrderedTooltip(this.textRenderer, lines, mouseX, mouseY);
			}
		}
	}
}
