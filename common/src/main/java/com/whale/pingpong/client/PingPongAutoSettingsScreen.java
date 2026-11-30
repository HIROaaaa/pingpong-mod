package com.whale.pingpong.client;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.text.Text;

/**
 * 自动模式子设置菜单：分别控制自动切手、自动角度、自动 A/D 变线与自动调力度开关。
 */
public class PingPongAutoSettingsScreen extends Screen {

	private final Screen parent;
	private ButtonWidget autoHandBtn;
	private ButtonWidget autoTiltBtn;
	private ButtonWidget autoSideBtn;
	private ButtonWidget autoPowerBtn;

	public PingPongAutoSettingsScreen(Screen parent) {
		super(Text.translatable("gui.pingpong.settings.auto.title"));
		this.parent = parent;
	}

	@Override
	protected void init() {
		int cx = this.width / 2;
		int y = this.height / 2 - 64;

		this.autoHandBtn = this.addDrawableChild(ButtonWidget.builder(Text.empty(), b -> {
			PingPongClientSettings.toggleAutoHandSwitch();
			refreshLabels();
		}).dimensions(cx - 115, y, 230, 20).build());

		this.autoTiltBtn = this.addDrawableChild(ButtonWidget.builder(Text.empty(), b -> {
			PingPongClientSettings.toggleAutoTilt();
			refreshLabels();
		}).dimensions(cx - 115, y + 25, 230, 20).build());

		this.autoSideBtn = this.addDrawableChild(ButtonWidget.builder(Text.empty(), b -> {
			PingPongClientSettings.toggleAutoSideStrafe();
			refreshLabels();
		}).dimensions(cx - 115, y + 50, 230, 20).build());

		this.autoPowerBtn = this.addDrawableChild(ButtonWidget.builder(Text.empty(), b -> {
			PingPongClientSettings.toggleAutoPower();
			refreshLabels();
		}).dimensions(cx - 115, y + 75, 230, 20).build());

		this.addDrawableChild(ButtonWidget.builder(Text.translatable("gui.pingpong.settings.back"), b -> close())
				.dimensions(cx - 60, y + 106, 120, 20).build());

		refreshLabels();
	}

	private void refreshLabels() {
		this.autoHandBtn.setMessage(Text.translatable("gui.pingpong.settings.auto.hand",
				stateText(PingPongClientSettings.isAutoHandSwitch())));
		this.autoTiltBtn.setMessage(Text.translatable("gui.pingpong.settings.auto.tilt",
				stateText(PingPongClientSettings.isAutoTilt())));
		this.autoSideBtn.setMessage(Text.translatable("gui.pingpong.settings.auto.side",
				stateText(PingPongClientSettings.isAutoSideStrafe())));
		this.autoPowerBtn.setMessage(Text.translatable("gui.pingpong.settings.auto.power",
				stateText(PingPongClientSettings.isAutoPower())));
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
		int top = this.height / 2 - 86;
		context.fill(cx - 135, top - 8, cx + 135, top + 162, 0xCC161A22);
		context.drawBorder(cx - 135, top - 8, 270, 170, 0xFF4F5A6E);
	}

	@Override
	public void render(DrawContext context, int mouseX, int mouseY, float delta) {
		super.render(context, mouseX, mouseY, delta);
		int cx = this.width / 2;
		int top = this.height / 2 - 86;
		context.drawCenteredTextWithShadow(this.textRenderer, this.title, cx, top, 0xFFFFFF);
	}
}
