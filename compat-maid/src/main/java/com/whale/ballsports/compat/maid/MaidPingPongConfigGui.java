package com.whale.ballsports.compat.maid;

import com.github.tartaricacid.touhoulittlemaid.TouhouLittleMaid;
import com.github.tartaricacid.touhoulittlemaid.client.gui.entity.maid.task.MaidTaskConfigGui;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.Identifier;

import java.util.ArrayList;
import java.util.List;

/**
 * 女仆乒乓球模式的任务配置界面：点击难度按钮即时同步给女仆。
 */
public class MaidPingPongConfigGui extends MaidTaskConfigGui<MaidPingPongConfigContainer> {

	private static final Identifier BG = new Identifier(TouhouLittleMaid.MOD_ID, "textures/gui/default_task_config.png");

	private MaidPingPongDifficulty currentDifficulty;
	private MaidPingPongDrillMode currentDrillMode;
	private ButtonWidget drillBtn;
	private final List<ButtonWidget> diffButtons = new ArrayList<ButtonWidget>();

	public MaidPingPongConfigGui(MaidPingPongConfigContainer container, PlayerInventory inv, Text title) {
		super(container, inv, title);
		MaidPingPongData data = this.getMaid().getOrCreateData(MaidPingPongExtension.PINGPONG_DATA, MaidPingPongData.DEFAULT);
		this.currentDifficulty = data.difficulty();
		this.currentDrillMode = data.drillMode();
	}

	@Override
	protected void initAdditionWidgets() {
		this.diffButtons.clear();
		int startLeft = this.x + 92;
		int row1Y = this.y + 49;
		int row2Y = this.y + 70;
		MaidPingPongDifficulty[] all = MaidPingPongDifficulty.values();
		for (int i = 0; i < all.length; i++) {
			final MaidPingPongDifficulty diff = all[i];
			int bx;
			int by;
			int bw;
			if (i < 3) {
				bx = startLeft + i * 52;
				by = row1Y;
				bw = 49;
			} else {
				bx = startLeft + (i - 3) * 79;
				by = row2Y;
				bw = 75;
			}
			Text label = diff == MaidPingPongDifficulty.GODLIKE
					? diff.label().copy().formatted(Formatting.DARK_RED, Formatting.BOLD)
					: diff.label();
			ButtonWidget btn = ButtonWidget.builder(label, b -> this.selectDifficulty(diff))
					.dimensions(bx, by, bw, 18)
					.build();
			btn.active = (diff != this.currentDifficulty);
			this.diffButtons.add(btn);
			this.addDrawableChild(btn);
		}
		this.drillBtn = this.addDrawableChild(ButtonWidget.builder(Text.empty(), b -> {
			this.currentDrillMode = this.currentDrillMode.next();
			this.syncConfig();
			this.refreshDrillLabel();
		}).dimensions(startLeft, this.y + 140, 154, 18).build());
		this.refreshDrillLabel();
	}

	private void selectDifficulty(MaidPingPongDifficulty difficulty) {
		this.currentDifficulty = difficulty;
		this.syncConfig();
		MaidPingPongDifficulty[] all = MaidPingPongDifficulty.values();
		for (int i = 0; i < all.length && i < this.diffButtons.size(); i++) {
			this.diffButtons.get(i).active = (all[i] != this.currentDifficulty);
		}
	}

	private void syncConfig() {
		if (this.maid != null) {
			this.maid.setData(MaidPingPongExtension.PINGPONG_DATA,
					new MaidPingPongData(this.currentDifficulty, this.currentDrillMode));
			MaidPingPongCompat.sendConfig(this.maid.getId(), this.currentDifficulty, this.currentDrillMode);
		}
	}

	private void refreshDrillLabel() {
		if (this.drillBtn != null) {
			this.drillBtn.setMessage(Text.translatable("gui.ballsports.maid.drill.button",
					this.currentDrillMode.label().copy().formatted(Formatting.DARK_AQUA)));
		}
	}

	@Override
	protected void drawBackground(DrawContext context, float delta, int mouseX, int mouseY) {
		super.drawBackground(context, delta, mouseX, mouseY);
		context.drawTexture(BG, this.x + 80, this.y + 28, 0, 0, this.backgroundWidth, 137);
	}

	@Override
	protected void renderAddition(DrawContext context, int mouseX, int mouseY, float delta) {
		Text titleText = Text.translatable("gui.ballsports.maid.difficulty.title");
		context.drawText(this.textRenderer, titleText, this.x + 92, this.y + 36, 0x3F3F3F, false);

		Formatting activeColor = this.currentDifficulty == MaidPingPongDifficulty.GODLIKE
				? Formatting.DARK_RED
				: Formatting.DARK_PURPLE;
		Text activeLine = Text.translatable("gui.ballsports.maid.difficulty.current",
				this.currentDifficulty.label().copy().formatted(activeColor, Formatting.BOLD));
		context.drawText(this.textRenderer, activeLine, this.x + 92, this.y + 93, 0x222222, false);
		context.drawTextWrapped(this.textRenderer, this.currentDifficulty.description(),
				this.x + 92, this.y + 104, 152, 0x555555);
	}
}
