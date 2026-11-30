package com.whale.pingpong.client;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.text.Text;

/**
 * 乒乓球 Mod 主设置菜单（可通过 Ctrl+] 或 Mod Menu / Forge 配置打开）。
 */
public class PingPongSettingsScreen extends Screen {

	private final Screen parent;
	private ButtonWidget serveModeBtn;
	private ButtonWidget trailBtn;
	private ButtonWidget speedLevelBtn;

	public PingPongSettingsScreen(Screen parent) {
		super(Text.translatable("gui.pingpong.settings.title"));
		this.parent = parent;
	}

	@Override
	protected void init() {
		int cx = this.width / 2;
		int y = this.height / 2 - 66;

		this.serveModeBtn = this.addDrawableChild(ButtonWidget.builder(Text.empty(), b -> {
			PingPongClientSettings.toggleServeMode();
			refreshLabels();
		}).dimensions(cx - 110, y, 220, 20).build());

		this.trailBtn = this.addDrawableChild(ButtonWidget.builder(Text.empty(), b -> {
			PingPongClientSettings.toggleBallTrailParticles();
			refreshLabels();
		}).dimensions(cx - 110, y + 26, 220, 20).build());

		this.speedLevelBtn = this.addDrawableChild(ButtonWidget.builder(Text.empty(), b -> {
			PingPongClientSettings.cyclePaddleSpeedLevel();
			refreshLabels();
		}).dimensions(cx - 110, y + 52, 220, 20).build());

		this.addDrawableChild(ButtonWidget.builder(Text.translatable("gui.pingpong.settings.auto_menu"), b -> {
			if (this.client != null) {
				this.client.setScreen(new PingPongAutoSettingsScreen(this));
			}
		}).dimensions(cx - 110, y + 78, 220, 20).build());

		this.addDrawableChild(ButtonWidget.builder(Text.translatable("gui.done"), b -> close())
				.dimensions(cx - 60, y + 114, 120, 20).build());

		refreshLabels();
	}

	private void refreshLabels() {
		this.serveModeBtn.setMessage(Text.translatable("gui.pingpong.settings.serve_mode",
				stateText(PingPongClientSettings.isServeMode())));
		this.trailBtn.setMessage(Text.translatable("gui.pingpong.settings.trail_particles",
				stateText(PingPongClientSettings.isBallTrailParticles())));
		int spdLevel = PingPongClientSettings.getPaddleSpeedLevel();
		Text spdText = spdLevel == 0
				? Text.translatable("gui.pingpong.settings.speed_off")
				: Text.translatable("gui.pingpong.settings.speed_lvl", spdLevel);
		this.speedLevelBtn.setMessage(Text.translatable("gui.pingpong.settings.paddle_speed", spdText));
	}

	private static Text stateText(boolean on) {
		return Text.translatable(on ? "hud.pingpong.short.on" : "hud.pingpong.short.off");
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
		int cx = this.width / 2;
		int top = this.height / 2 - 90;
		context.fill(cx - 132, top - 8, cx + 132, top + 170, 0xCC161A22);
		context.drawBorder(cx - 132, top - 8, 264, 178, 0xFF4F5A6E);
	}

	@Override
	public void render(DrawContext context, int mouseX, int mouseY, float delta) {
		super.render(context, mouseX, mouseY, delta);
		int cx = this.width / 2;
		int top = this.height / 2 - 90;
		context.drawCenteredTextWithShadow(this.textRenderer, this.title, cx, top, 0xFFFFFF);
	}
}
