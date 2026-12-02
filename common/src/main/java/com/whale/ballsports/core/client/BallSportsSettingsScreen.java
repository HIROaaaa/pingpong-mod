package com.whale.ballsports.core.client;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.text.Text;

/**
 * 乒乓球 Mod 主设置菜单（可通过 Ctrl+] 或 Mod Menu / Forge 配置打开）。
 */
public class BallSportsSettingsScreen extends Screen {

	private final Screen parent;
	private ButtonWidget serveModeBtn;
	private ButtonWidget speedLevelBtn;
	private ButtonWidget badmintonSpeedBtn;
	private ButtonWidget staminaHudBtn;

	public BallSportsSettingsScreen(Screen parent) {
		super(Text.translatable("gui.ballsports.settings.title"));
		this.parent = parent;
	}

	@Override
	protected void init() {
		int cx = this.width / 2;
		int y = this.height / 2 - 76;

		this.serveModeBtn = this.addDrawableChild(ButtonWidget.builder(Text.empty(), b -> {
			BallSportsClientSettings.toggleServeMode();
			refreshLabels();
		}).dimensions(cx - 110, y, 220, 20).build());

		this.speedLevelBtn = this.addDrawableChild(ButtonWidget.builder(Text.empty(), b -> {
			BallSportsClientSettings.cyclePaddleSpeedLevel();
			refreshLabels();
		}).dimensions(cx - 110, y + 24, 220, 20).build());

		this.badmintonSpeedBtn = this.addDrawableChild(ButtonWidget.builder(Text.empty(), b -> {
			BallSportsClientSettings.cycleBadmintonSpeedLevel();
			refreshLabels();
		}).dimensions(cx - 110, y + 48, 220, 20).build());

		this.addDrawableChild(ButtonWidget.builder(Text.translatable("gui.ballsports.settings.auto_menu"), b -> {
			if (this.client != null) {
				this.client.setScreen(new BallSportsAutoSettingsScreen(this));
			}
		}).dimensions(cx - 110, y + 72, 220, 20).build());

		this.staminaHudBtn = this.addDrawableChild(ButtonWidget.builder(Text.empty(), b -> {
			BallSportsClientSettings.toggleShowStaminaHud();
			refreshLabels();
		}).dimensions(cx - 110, y + 96, 220, 20).build());

		this.addDrawableChild(ButtonWidget.builder(Text.translatable("gui.done"), b -> close())
				.dimensions(cx - 60, y + 126, 120, 20).build());

		refreshLabels();
	}

	private void refreshLabels() {
		this.serveModeBtn.setMessage(Text.translatable("gui.ballsports.settings.serve_mode",
				stateText(BallSportsClientSettings.isServeMode())));
		int spdLevel = BallSportsClientSettings.getPaddleSpeedLevel();
		Text spdText = spdLevel == 0
				? Text.translatable("gui.ballsports.settings.speed_off")
				: Text.translatable("gui.ballsports.settings.speed_lvl", spdLevel);
		this.speedLevelBtn.setMessage(Text.translatable("gui.ballsports.settings.paddle_speed", spdText));
		int badSpd = BallSportsClientSettings.getBadmintonSpeedLevel();
		Text badText = badSpd == 0
				? Text.translatable("gui.ballsports.settings.speed_off")
				: Text.translatable("gui.ballsports.settings.badminton_speed_lvl", badSpd);
		this.badmintonSpeedBtn.setMessage(Text.translatable("gui.ballsports.settings.badminton_speed", badText));
		this.staminaHudBtn.setMessage(Text.translatable("gui.ballsports.settings.stamina_hud",
				stateText(BallSportsClientSettings.isShowStaminaHud())));
	}

	private static Text stateText(boolean on) {
		return Text.translatable(on ? "hud.ballsports.short.on" : "hud.ballsports.short.off");
	}

	@Override
	public void close() {
		if (this.client != null) {
			this.client.setScreen(this.parent);
		}
	}

	@Override
	public void render(DrawContext context, int mouseX, int mouseY, float delta) {
		this.renderBackground(context);
		int cx = this.width / 2;
		int top = this.height / 2 - 96;
		context.fill(cx - 132, top - 8, cx + 132, top + 180, 0xCC161A22);
		context.drawBorder(cx - 132, top - 8, 264, 188, 0xFF4F5A6E);
		context.drawCenteredTextWithShadow(this.textRenderer, this.title, cx, top, 0xFFFFFF);
		super.render(context, mouseX, mouseY, delta);
	}
}
