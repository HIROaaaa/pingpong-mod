package com.whale.ballsports.core.client;

import com.whale.ballsports.core.registry.ModBlocks;
import com.whale.ballsports.compat.maid.MaidPingPongDifficulty;
import com.whale.ballsports.core.registry.ModItems;
import com.whale.ballsports.sport.pingpong.item.PingPongPaddleItem;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.OrderedText;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;

import java.util.ArrayList;
import java.util.List;

/**
 * 匠魂风格的双页教程手册界面：《球类运动图鉴》（操作与快捷键、乒乓球/羽毛球规则、配方、场馆与女仆 AI）。
 */
public class BallSportsGuidebookScreen extends Screen {

	private static final int BOOK_W = 308;
	private static final int BOOK_H = 204;
	private static final int TOTAL_SPREADS = 8;

	private static final int COL_INK = 0xFF2B2118;
	private static final int COL_SUB_INK = 0xFF5A4837;
	private static final int COL_HEADING_BLUE = 0xFF1A4E8A;
	private static final int COL_HEADING_RED = 0xFF9E2A2B;
	private static final int COL_RULE = 0xFFC5B18B;

	private int spread;
	private int x0;
	private int y0;

	private ButtonWidget prevBtn;
	private ButtonWidget nextBtn;
	private ButtonWidget indexBtn;

	private final List<TocRegion> tocRegions = new ArrayList<>();
	private ItemStack hoveredRecipeStack = ItemStack.EMPTY;

	private static final class TocRegion {
		final int targetSpread;
		final int x;
		final int y;
		final int w;
		final int h;

		TocRegion(int targetSpread, int x, int y, int w, int h) {
			this.targetSpread = targetSpread;
			this.x = x;
			this.y = y;
			this.w = w;
			this.h = h;
		}

		boolean contains(double mx, double my) {
			return mx >= this.x && mx <= this.x + this.w && my >= this.y && my <= this.y + this.h;
		}
	}

	public BallSportsGuidebookScreen() {
		super(Text.translatable("item.ballsports.pingpong_guidebook"));
	}

	@Override
	protected void init() {
		this.x0 = (this.width - BOOK_W) / 2;
		this.y0 = (this.height - BOOK_H) / 2;

		this.prevBtn = this.addDrawableChild(ButtonWidget.builder(Text.literal("<"), b -> setSpread(this.spread - 1))
				.dimensions(this.x0 + 18, this.y0 + BOOK_H - 25, 22, 16)
				.build());
		this.nextBtn = this.addDrawableChild(ButtonWidget.builder(Text.literal(">"), b -> setSpread(this.spread + 1))
				.dimensions(this.x0 + BOOK_W - 40, this.y0 + BOOK_H - 25, 22, 16)
				.build());
		this.indexBtn = this.addDrawableChild(ButtonWidget.builder(
						Text.translatable("guide.ballsports.btn.index"), b -> setSpread(0))
				.dimensions(this.x0 + (BOOK_W / 2) - 24, this.y0 + BOOK_H - 25, 48, 16)
				.build());

		updateNavButtons();
	}

	private void setSpread(int next) {
		int clamped = Math.max(0, Math.min(TOTAL_SPREADS - 1, next));
		if (clamped != this.spread) {
			this.spread = clamped;
			if (this.client != null && this.client.player != null) {
				this.client.player.playSound(SoundEvents.ITEM_BOOK_PAGE_TURN, 0.7F, 1.0F);
			}
			updateNavButtons();
		}
	}

	private void updateNavButtons() {
		this.prevBtn.active = this.spread > 0;
		this.nextBtn.active = this.spread < TOTAL_SPREADS - 1;
		this.indexBtn.visible = this.spread > 0;
	}

	@Override
	public boolean shouldPause() {
		return false;
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
		if (verticalAmount < 0) {
			setSpread(this.spread + 1);
			return true;
		} else if (verticalAmount > 0) {
			setSpread(this.spread - 1);
			return true;
		}
		return super.mouseScrolled(mouseX, mouseY, horizontalAmount, verticalAmount);
	}

	@Override
	public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
		if (keyCode == 262 || keyCode == 68) {
			setSpread(this.spread + 1);
			return true;
		}
		if (keyCode == 263 || keyCode == 65) {
			setSpread(this.spread - 1);
			return true;
		}
		if (keyCode == 268 || keyCode == 259) {
			setSpread(0);
			return true;
		}
		return super.keyPressed(keyCode, scanCode, modifiers);
	}

	@Override
	public boolean mouseClicked(double mouseX, double mouseY, int button) {
		if (button == 0 && this.spread == 0) {
			for (int i = 0; i < this.tocRegions.size(); i++) {
				TocRegion r = this.tocRegions.get(i);
				if (r.contains(mouseX, mouseY)) {
					setSpread(r.targetSpread);
					return true;
				}
			}
		}
		return super.mouseClicked(mouseX, mouseY, button);
	}

	@Override
	public void renderBackground(DrawContext context, int mouseX, int mouseY, float delta) {
		super.renderBackground(context, mouseX, mouseY, delta);
		drawBookFrame(context);
	}

	@Override
	public void render(DrawContext context, int mouseX, int mouseY, float delta) {
		super.render(context, mouseX, mouseY, delta);
		this.hoveredRecipeStack = ItemStack.EMPTY;
		this.tocRegions.clear();

		int leftX = this.x0 + 20;
		int rightX = this.x0 + 164;
		int topY = this.y0 + 18;
		int pageW = 124;

		switch (this.spread) {
			case 0:
				renderCoverAndIndex(context, leftX, rightX, topY, pageW, mouseX, mouseY);
				break;
			case 1:
				renderControlsAndKeys(context, leftX, rightX, topY, pageW);
				break;
			case 2:
				renderRules(context, leftX, rightX, topY, pageW);
				break;
			case 3:
				renderItemsOne(context, leftX, rightX, topY, pageW, mouseX, mouseY);
				break;
			case 4:
				renderItemsTwo(context, leftX, rightX, topY, pageW, mouseX, mouseY);
				break;
			case 5:
				renderBadmintonAndStamina(context, leftX, rightX, topY, pageW, mouseX, mouseY);
				break;
			case 6:
				renderBadmintonHallAndCourt(context, leftX, rightX, topY, pageW, mouseX, mouseY);
				break;
			case 7:
				renderMaidAndDifficulties(context, leftX, rightX, topY, pageW);
				break;
			default:
				break;
		}

		String leftNum = String.valueOf(this.spread * 2 + 1);
		String rightNum = String.valueOf(this.spread * 2 + 2);
		context.drawText(this.textRenderer, leftNum, this.x0 + 78, this.y0 + BOOK_H - 21, COL_SUB_INK, false);
		context.drawText(this.textRenderer, rightNum, this.x0 + BOOK_W - 84, this.y0 + BOOK_H - 21, COL_SUB_INK, false);

		if (!this.hoveredRecipeStack.isEmpty()) {
			context.drawItemTooltip(this.textRenderer, this.hoveredRecipeStack, mouseX, mouseY);
		}
	}

	private void drawBookFrame(DrawContext context) {
		int x = this.x0;
		int y = this.y0;

		// 顶部红色书签丝带
		context.fill(x + 252, y - 8, x + 266, y + 6, 0xFFB8292E);
		context.fill(x + 254, y - 6, x + 264, y + 4, 0xFFD93B40);

		// 皮革封皮与阴影轮廓
		context.fill(x - 3, y + 3, x + BOOK_W + 3, y + BOOK_H + 5, 0x66000000);
		context.fill(x, y, x + BOOK_W, y + BOOK_H, 0xFF1B2B4B);
		context.fill(x + 2, y + 2, x + BOOK_W - 2, y + BOOK_H - 2, 0xFF284170);

		// 四角金箔护角
		context.fill(x, y, x + 10, y + 10, 0xFFE3B23C);
		context.fill(x + BOOK_W - 10, y, x + BOOK_W, y + 10, 0xFFE3B23C);
		context.fill(x, y + BOOK_H - 10, x + 10, y + BOOK_H, 0xFFE3B23C);
		context.fill(x + BOOK_W - 10, y + BOOK_H - 10, x + BOOK_W, y + BOOK_H, 0xFFE3B23C);

		// 纸张边缘层叠
		context.fill(x + 9, y + 7, x + BOOK_W - 9, y + BOOK_H - 7, 0xFFCDB992);
		context.fill(x + 11, y + 9, x + BOOK_W - 11, y + BOOK_H - 9, 0xFFE2D3B1);

		// 左右羊皮纸页
		int spineX = x + BOOK_W / 2;
		context.fill(x + 13, y + 11, spineX, y + BOOK_H - 11, 0xFFF5ECD6);
		context.fill(spineX, y + 11, x + BOOK_W - 13, y + BOOK_H - 11, 0xFFF5ECD6);

		// 淡淡的横格装饰
		for (int ly = y + 44; ly < y + BOOK_H - 28; ly += 14) {
			context.fill(x + 20, ly, spineX - 10, ly + 1, 0x33CBB994);
			context.fill(spineX + 10, ly, x + BOOK_W - 20, ly + 1, 0x33CBB994);
		}

		// 中央书脊阴影
		context.fill(spineX - 8, y + 11, spineX + 8, y + BOOK_H - 11, 0x229C845B);
		context.fill(spineX - 4, y + 11, spineX + 4, y + BOOK_H - 11, 0x44856E48);
		context.fill(spineX - 1, y + 11, spineX + 1, y + BOOK_H - 11, 0x88624F32);
		context.drawBorder(x + 13, y + 11, BOOK_W - 26, BOOK_H - 22, 0xFFD0BE98);
	}

	private int drawPageHeader(DrawContext context, int x, int y, int w, String titleKey, int color, ItemStack icon) {
		if (!icon.isEmpty()) {
			context.drawItem(icon, x, y - 2);
			context.drawText(this.textRenderer, Text.translatable(titleKey).formatted(Formatting.BOLD), x + 20, y + 2, color, false);
		} else {
			context.drawCenteredTextWithShadow(this.textRenderer,
					Text.translatable(titleKey).formatted(Formatting.BOLD), x + w / 2, y + 1, color);
		}
		context.fill(x, y + 15, x + w, y + 16, COL_RULE);
		return y + 21;
	}

	private int drawSection(DrawContext context, int x, int y, int w, String headingKey, String bodyKey, int headingColor) {
		y = drawScaledLine(context, x, y, Text.translatable(headingKey).formatted(Formatting.BOLD), 0.88F, headingColor);
		y += 2;
		y = drawWrappedScaled(context, x, y, w, Text.translatable(bodyKey), 0.80F, COL_INK);
		return y + 4;
	}

	private int drawScaledLine(DrawContext context, int x, int y, Text text, float scale, int color) {
		MatrixStack matrices = context.getMatrices();
		matrices.push();
		matrices.translate(x, y, 0.0F);
		matrices.scale(scale, scale, 1.0F);
		context.drawText(this.textRenderer, text, 0, 0, color, false);
		matrices.pop();
		return y + Math.round(this.textRenderer.fontHeight * scale);
	}

	private int drawWrappedScaled(DrawContext context, int x, int y, int maxW, Text text, float scale, int color) {
		int unscaledW = Math.max(20, Math.round(maxW / scale));
		List<OrderedText> lines = this.textRenderer.wrapLines(text, unscaledW);
		int step = Math.max(7, Math.round((this.textRenderer.fontHeight + 1.5F) * scale));
		MatrixStack matrices = context.getMatrices();
		for (int i = 0; i < lines.size(); i++) {
			matrices.push();
			matrices.translate(x, y + i * step, 0.0F);
			matrices.scale(scale, scale, 1.0F);
			context.drawText(this.textRenderer, lines.get(i), 0, 0, color, false);
			matrices.pop();
		}
		return y + lines.size() * step;
	}

	/** 首页：简介与快速上手 + 7 章可点击目录 */
	private void renderCoverAndIndex(DrawContext context, int lx, int rx, int y, int w, int mouseX, int mouseY) {
		context.fill(lx, y, lx + w, y + 26, 0x221B4E8A);
		context.drawBorder(lx, y, w, 26, 0xFF8FA6C8);
		context.drawItem(PingPongPaddleItem.dyedStack(0xD93B40), lx + 4, y + 5);
		context.drawItem(new ItemStack(ModItems.SHUTTLECOCK), lx + w - 20, y + 5);
		context.drawCenteredTextWithShadow(this.textRenderer,
				Text.translatable("guide.ballsports.cover.title").formatted(Formatting.BOLD),
				lx + w / 2, y + 5, 0xFFFFFFFF);
		drawScaledLine(context, lx + 23, y + 16,
				Text.translatable("guide.ballsports.cover.subtitle"), 0.75F, COL_HEADING_BLUE);

		int cy = y + 31;
		cy = drawSection(context, lx, cy, w, "guide.ballsports.preface.h1", "guide.ballsports.preface.b1", COL_HEADING_RED);
		cy = drawSection(context, lx, cy, w, "guide.ballsports.preface.h2", "guide.ballsports.preface.b2", COL_HEADING_BLUE);
		drawWrappedScaled(context, lx, cy + 1, w, Text.translatable("guide.ballsports.preface.tip"), 0.78F, COL_SUB_INK);

		int ry = drawPageHeader(context, rx, y, w, "guide.ballsports.toc.title", COL_HEADING_BLUE,
				new ItemStack(ModItems.PINGPONG_GUIDEBOOK));
		String[] keys = {
				"guide.ballsports.toc.ch1",
				"guide.ballsports.toc.ch2",
				"guide.ballsports.toc.ch3",
				"guide.ballsports.toc.ch4",
				"guide.ballsports.toc.ch5",
				"guide.ballsports.toc.ch6",
				"guide.ballsports.toc.ch7"
		};
		ItemStack[] icons = {
				new ItemStack(ModItems.PINGPONG_PADDLE),
				new ItemStack(ModBlocks.SCOREBOARD_ITEM),
				new ItemStack(ModItems.PINGPONG_BALL),
				new ItemStack(ModItems.PINGPONG_HALL_BUILDER),
				new ItemStack(ModItems.BADMINTON_RACKET),
				new ItemStack(ModItems.BADMINTON_HALL_BUILDER),
				new ItemStack(ModItems.MAID_BADMINTON_RACKET)
		};
		for (int i = 0; i < keys.length; i++) {
			int rowY = ry + i * 19;
			TocRegion region = new TocRegion(i + 1, rx, rowY, w, 17);
			this.tocRegions.add(region);
			boolean hover = region.contains(mouseX, mouseY);
			context.fill(rx, rowY, rx + w, rowY + 17, hover ? 0x44E3B23C : 0x189C845B);
			if (hover) {
				context.drawBorder(rx, rowY, w, 17, 0xFFC88A1E);
			}
			context.drawItem(icons[i], rx + 2, rowY);
			drawScaledLine(context, rx + 20, rowY + 5,
					Text.translatable(keys[i]), 0.80F, hover ? COL_HEADING_RED : COL_INK);
			context.drawText(this.textRenderer, ">", rx + w - 9, rowY + 5,
					hover ? COL_HEADING_RED : COL_SUB_INK, false);
		}
	}

	/** 第1章：基本操作与快捷键 */
	private void renderControlsAndKeys(DrawContext context, int lx, int rx, int y, int w) {
		int ly = drawPageHeader(context, lx, y, w, "guide.ballsports.ch1.left.title", COL_HEADING_BLUE,
				new ItemStack(ModItems.PINGPONG_PADDLE));
		ly = drawSection(context, lx, ly, w, "guide.ballsports.ch1.h1", "guide.ballsports.ch1.b1", COL_HEADING_RED);
		drawSection(context, lx, ly, w, "guide.ballsports.ch1.h2", "guide.ballsports.ch1.b2", COL_HEADING_BLUE);

		int ry = drawPageHeader(context, rx, y, w, "guide.ballsports.ch1.right.title", COL_HEADING_RED,
				new ItemStack(Items.COMPASS));
		ry = drawSection(context, rx, ry, w, "guide.ballsports.ch1.h3", "guide.ballsports.ch1.b3", COL_HEADING_BLUE);
		drawSection(context, rx, ry, w, "guide.ballsports.ch1.h4", "guide.ballsports.ch1.b4", COL_HEADING_RED);
	}

	/** 第2章：乒乓球核心规则（发球/对拉/记分牌 11 分/双打） */
	private void renderRules(DrawContext context, int lx, int rx, int y, int w) {
		int ly = drawPageHeader(context, lx, y, w, "guide.ballsports.ch2.left.title", COL_HEADING_BLUE,
				new ItemStack(ModItems.PINGPONG_BALL));
		ly = drawSection(context, lx, ly, w, "guide.ballsports.ch2.h1", "guide.ballsports.ch2.b1", COL_HEADING_RED);
		drawSection(context, lx, ly, w, "guide.ballsports.ch2.h2", "guide.ballsports.ch2.b2", COL_HEADING_BLUE);

		int ry = drawPageHeader(context, rx, y, w, "guide.ballsports.ch2.right.title", COL_HEADING_RED,
				new ItemStack(ModBlocks.SCOREBOARD_ITEM));
		ry = drawSection(context, rx, ry, w, "guide.ballsports.ch2.h3", "guide.ballsports.ch2.b3", COL_HEADING_BLUE);
		drawSection(context, rx, ry, w, "guide.ballsports.ch2.h4", "guide.ballsports.ch2.b4", COL_HEADING_RED);
	}

	/** 第3章：物品功能与配方（乒乓球、基础球拍与染色、女仆拍、球台） */
	private void renderItemsOne(DrawContext context, int lx, int rx, int y, int w, int mx, int my) {
		int ly = drawPageHeader(context, lx, y, w, "guide.ballsports.ch3.left.title", COL_HEADING_BLUE,
				new ItemStack(ModItems.PINGPONG_PADDLE));
		ly = drawRecipeBox(context, lx, ly, w, "guide.ballsports.recipe.ball", mx, my,
				new ItemStack(Items.SLIME_BALL), new ItemStack(Items.WHITE_DYE), ItemStack.EMPTY,
				ItemStack.EMPTY, ItemStack.EMPTY, ItemStack.EMPTY,
				ItemStack.EMPTY, ItemStack.EMPTY, ItemStack.EMPTY,
				new ItemStack(ModItems.PINGPONG_BALL, 2));
		ly += 4;
		ly = drawRecipeBox(context, lx, ly, w, "guide.ballsports.recipe.paddle", mx, my,
				new ItemStack(Items.RED_WOOL), new ItemStack(Items.OAK_PLANKS), new ItemStack(Items.BLACK_WOOL),
				ItemStack.EMPTY, new ItemStack(Items.STICK), ItemStack.EMPTY,
				ItemStack.EMPTY, new ItemStack(Items.STICK), ItemStack.EMPTY,
				new ItemStack(ModItems.PINGPONG_PADDLE));
		drawWrappedScaled(context, lx, ly + 4, w, Text.translatable("guide.ballsports.ch3.dye_note"), 0.80F, COL_INK);

		int ry = drawPageHeader(context, rx, y, w, "guide.ballsports.ch3.right.title", COL_HEADING_RED,
				new ItemStack(ModBlocks.PINGPONG_TABLE.asItem()));
		ry = drawRecipeBox(context, rx, ry, w, "guide.ballsports.recipe.maid_paddle", mx, my,
				new ItemStack(ModItems.PINGPONG_PADDLE), new ItemStack(Items.PINK_DYE), ItemStack.EMPTY,
				ItemStack.EMPTY, ItemStack.EMPTY, ItemStack.EMPTY,
				ItemStack.EMPTY, ItemStack.EMPTY, ItemStack.EMPTY,
				new ItemStack(ModItems.MAID_PINGPONG_PADDLE));
		ry += 4;
		ry = drawRecipeBox(context, rx, ry, w, "guide.ballsports.recipe.table", mx, my,
				new ItemStack(Items.BLUE_WOOL), new ItemStack(Items.BLUE_WOOL), new ItemStack(Items.BLUE_WOOL),
				new ItemStack(Items.OAK_PLANKS), new ItemStack(Items.OAK_PLANKS), new ItemStack(Items.OAK_PLANKS),
				new ItemStack(Items.STICK), ItemStack.EMPTY, new ItemStack(Items.STICK),
				new ItemStack(ModBlocks.PINGPONG_TABLE.asItem()));
		drawWrappedScaled(context, rx, ry + 4, w, Text.translatable("guide.ballsports.ch3.table_note"), 0.80F, COL_INK);
	}

	/** 第4章：物品功能与配方（记分牌、一键球馆建造核心、发光地胶） */
	private void renderItemsTwo(DrawContext context, int lx, int rx, int y, int w, int mx, int my) {
		int ly = drawPageHeader(context, lx, y, w, "guide.ballsports.ch4.left.title", COL_HEADING_BLUE,
				new ItemStack(ModItems.PINGPONG_HALL_BUILDER));
		ly = drawRecipeBox(context, lx, ly, w, "guide.ballsports.recipe.scoreboard", mx, my,
				new ItemStack(Items.RED_DYE), new ItemStack(Items.PAPER), new ItemStack(Items.BLUE_DYE),
				new ItemStack(Items.IRON_INGOT), new ItemStack(Items.OAK_PLANKS), new ItemStack(Items.IRON_INGOT),
				new ItemStack(Items.STICK), new ItemStack(Items.STICK), new ItemStack(Items.STICK),
				new ItemStack(ModBlocks.SCOREBOARD_ITEM));
		ly += 4;
		ly = drawRecipeBox(context, lx, ly, w, "guide.ballsports.recipe.hall_builder", mx, my,
				new ItemStack(Items.QUARTZ_BLOCK), new ItemStack(Items.SEA_LANTERN), new ItemStack(Items.QUARTZ_BLOCK),
				new ItemStack(Items.BLUE_CONCRETE), new ItemStack(ModBlocks.PINGPONG_TABLE.asItem()), new ItemStack(ModBlocks.SCOREBOARD_ITEM),
				new ItemStack(Items.QUARTZ_BLOCK), new ItemStack(Items.DIAMOND_BLOCK), new ItemStack(Items.QUARTZ_BLOCK),
				new ItemStack(ModItems.PINGPONG_HALL_BUILDER));
		drawWrappedScaled(context, lx, ly + 4, w, Text.translatable("guide.ballsports.ch4.hall_note"), 0.80F, COL_INK);

		int ry = drawPageHeader(context, rx, y, w, "guide.ballsports.ch4.right.title", COL_HEADING_RED,
				new ItemStack(ModBlocks.BLUE_COURT_FLOOR));
		ry = drawRecipeBox(context, rx, ry, w, "guide.ballsports.recipe.court_floor", mx, my,
				new ItemStack(Items.BLUE_CONCRETE), new ItemStack(Items.BLUE_CONCRETE), new ItemStack(Items.BLUE_CONCRETE),
				new ItemStack(Items.BLUE_CONCRETE), new ItemStack(Items.GLOWSTONE_DUST), new ItemStack(Items.BLUE_CONCRETE),
				new ItemStack(Items.BLUE_CONCRETE), new ItemStack(Items.BLUE_CONCRETE), new ItemStack(Items.BLUE_CONCRETE),
				new ItemStack(ModBlocks.BLUE_COURT_FLOOR, 8));
		ry += 4;
		ry = drawSection(context, rx, ry, w, "guide.ballsports.ch4.floor.h", "guide.ballsports.ch4.floor.b", COL_HEADING_BLUE);
		ItemStack[] floors = {
				new ItemStack(ModBlocks.BLUE_COURT_FLOOR),
				new ItemStack(ModBlocks.CYAN_COURT_FLOOR),
				new ItemStack(ModBlocks.WHITE_COURT_FLOOR),
				new ItemStack(ModBlocks.RED_COURT_FLOOR),
				new ItemStack(ModBlocks.GREEN_COURT_FLOOR),
				new ItemStack(ModBlocks.ORANGE_COURT_FLOOR)
		};
		for (int i = 0; i < floors.length; i++) {
			drawTrackableItem(context, floors[i], rx + i * 20, ry, mx, my);
		}
	}

	/** 第5章：羽毛球玩法、双发球、体力系统与配方 */
	private void renderBadmintonAndStamina(DrawContext context, int lx, int rx, int y, int w, int mx, int my) {
		int ly = drawPageHeader(context, lx, y, w, "guide.ballsports.ch_badminton.left.title", COL_HEADING_BLUE,
				new ItemStack(ModItems.BADMINTON_RACKET));
		ly = drawSection(context, lx, ly, w, "guide.ballsports.ch_badminton.h1", "guide.ballsports.ch_badminton.b1", COL_HEADING_RED);
		drawSection(context, lx, ly, w, "guide.ballsports.ch_badminton.h2", "guide.ballsports.ch_badminton.b2", COL_HEADING_BLUE);

		int ry = drawPageHeader(context, rx, y, w, "guide.ballsports.ch_badminton.right.title", COL_HEADING_RED,
				new ItemStack(ModItems.SHUTTLECOCK));
		ry = drawRecipeBox(context, rx, ry, w, "guide.ballsports.recipe.shuttlecock", mx, my,
				ItemStack.EMPTY, new ItemStack(Items.FEATHER), ItemStack.EMPTY,
				new ItemStack(Items.FEATHER), new ItemStack(Items.SLIME_BALL), new ItemStack(Items.FEATHER),
				ItemStack.EMPTY, new ItemStack(Items.WHITE_WOOL), ItemStack.EMPTY,
				new ItemStack(ModItems.SHUTTLECOCK, 2));
		ry += 3;
		ry = drawRecipeBox(context, rx, ry, w, "guide.ballsports.recipe.badminton_racket", mx, my,
				ItemStack.EMPTY, new ItemStack(Items.STRING), new ItemStack(Items.IRON_INGOT),
				ItemStack.EMPTY, new ItemStack(Items.IRON_INGOT), new ItemStack(Items.STRING),
				new ItemStack(Items.LIGHT_BLUE_WOOL), ItemStack.EMPTY, ItemStack.EMPTY,
				new ItemStack(ModItems.BADMINTON_RACKET));
		drawWrappedScaled(context, rx, ry + 3, w, Text.translatable("guide.ballsports.ch_badminton.racket_note"), 0.78F, COL_INK);
	}

	/** 第6章：羽毛球场地线位、21 分制与 35×47×24 专业球馆 */
	private void renderBadmintonHallAndCourt(DrawContext context, int lx, int rx, int y, int w, int mx, int my) {
		int ly = drawPageHeader(context, lx, y, w, "guide.ballsports.ch_hall.left.title", COL_HEADING_BLUE,
				new ItemStack(ModBlocks.BADMINTON_COURT_ITEM));
		ly = drawRecipeBox(context, lx, ly, w, "guide.ballsports.recipe.badminton_court", mx, my,
				new ItemStack(ModBlocks.GREEN_COURT_FLOOR), new ItemStack(ModBlocks.WHITE_COURT_FLOOR), new ItemStack(ModBlocks.GREEN_COURT_FLOOR),
				new ItemStack(Items.STRING), new ItemStack(Items.STRING), new ItemStack(Items.STRING),
				new ItemStack(ModBlocks.GREEN_COURT_FLOOR), new ItemStack(ModBlocks.WHITE_COURT_FLOOR), new ItemStack(ModBlocks.GREEN_COURT_FLOOR),
				new ItemStack(ModBlocks.BADMINTON_COURT_ITEM));
		ly += 3;
		drawRecipeBox(context, lx, ly, w, "guide.ballsports.recipe.badminton_hall", mx, my,
				new ItemStack(Items.GLOWSTONE), new ItemStack(Items.DIAMOND_BLOCK), new ItemStack(Items.GLOWSTONE),
				new ItemStack(ModBlocks.SCOREBOARD_ITEM), new ItemStack(ModBlocks.BADMINTON_COURT_ITEM), new ItemStack(ModBlocks.SCOREBOARD_ITEM),
				new ItemStack(Items.GLOWSTONE), new ItemStack(Items.GLOWSTONE), new ItemStack(Items.GLOWSTONE),
				new ItemStack(ModItems.BADMINTON_HALL_BUILDER));

		int ry = drawPageHeader(context, rx, y, w, "guide.ballsports.ch_hall.right.title", COL_HEADING_RED,
				new ItemStack(ModItems.BADMINTON_HALL_BUILDER));
		ry = drawSection(context, rx, ry, w, "guide.ballsports.ch_hall.h1", "guide.ballsports.ch_hall.b1", COL_HEADING_BLUE);
		drawSection(context, rx, ry, w, "guide.ballsports.ch_hall.h2", "guide.ballsports.ch_hall.b2", COL_HEADING_RED);
	}

	/** 第7章：女仆 AI、双打轮转与 5 档难度说明 */
	private void renderMaidAndDifficulties(DrawContext context, int lx, int rx, int y, int w) {
		int ly = drawPageHeader(context, lx, y, w, "guide.ballsports.ch5.left.title", COL_HEADING_BLUE,
				new ItemStack(ModItems.MAID_BADMINTON_RACKET));
		ly = drawSection(context, lx, ly, w, "guide.ballsports.ch5.h1", "guide.ballsports.ch5.b1", COL_HEADING_RED);
		drawSection(context, lx, ly, w, "guide.ballsports.ch5.h2", "guide.ballsports.ch5.b2", COL_HEADING_BLUE);

		int ry = drawPageHeader(context, rx, y, w, "guide.ballsports.ch5.right.title", COL_HEADING_RED,
				new ItemStack(Items.NETHER_STAR));
		int[] colors = {0xFF3E9C4F, 0xFF2B6CB0, 0xFFD97706, 0xFFDC2626, 0xFF7E22CE};
		MaidPingPongDifficulty[] diffs = MaidPingPongDifficulty.values();
		for (int i = 0; i < diffs.length; i++) {
			ry = drawCompactDifficultyRow(context, rx, ry, w, diffs[i], colors[i]);
		}
	}

	private int drawCompactDifficultyRow(DrawContext context, int x, int y, int w, MaidPingPongDifficulty d, int accent) {
		int h = 28;
		context.fill(x, y, x + w, y + h, 0x168A7350);
		context.fill(x, y, x + 3, y + h, accent);
		context.drawBorder(x, y, w, h, 0x66B7A07A);

		drawScaledLine(context, x + 6, y + 3, d.label().copy().formatted(Formatting.BOLD), 0.85F, accent);
		float ratio = Math.min(1.0F, d.moveSpeed / 1.60F);
		int barX = x + 46;
		int barW = w - 52;
		context.fill(barX, y + 5, barX + barW, y + 8, 0x338A7350);
		context.fill(barX, y + 5, barX + Math.max(4, Math.round(barW * ratio)), y + 8, accent);

		drawWrappedScaled(context, x + 6, y + 12, w - 10, d.description(), 0.72F, COL_INK);
		return y + h + 2;
	}

	private int drawRecipeBox(DrawContext context, int x, int y, int w, String labelKey, int mx, int my,
							  ItemStack s0, ItemStack s1, ItemStack s2,
							  ItemStack s3, ItemStack s4, ItemStack s5,
							  ItemStack s6, ItemStack s7, ItemStack s8,
							  ItemStack output) {
		int boxH = 60;
		context.fill(x, y, x + w, y + boxH, 0x1A9C845B);
		context.drawBorder(x, y, w, boxH, 0x88B7A07A);
		drawScaledLine(context, x + 4, y + 2, Text.translatable(labelKey).formatted(Formatting.BOLD), 0.78F, COL_HEADING_BLUE);

		int gx = x + 6;
		int gy = y + 11;
		ItemStack[] grid = {s0, s1, s2, s3, s4, s5, s6, s7, s8};
		for (int row = 0; row < 3; row++) {
			for (int col = 0; col < 3; col++) {
				int sx = gx + col * 16;
				int sy = gy + row * 16;
				context.fill(sx, sy, sx + 15, sy + 15, 0x66D6C49D);
				context.drawBorder(sx, sy, 15, 15, 0xFF9C8660);
				drawTrackableItem(context, grid[row * 3 + col], sx, sy - 1, mx, my);
			}
		}

		context.drawText(this.textRenderer, "=>", gx + 54, gy + 19, COL_HEADING_RED, false);
		int ox = gx + 74;
		int oy = gy + 15;
		context.fill(ox - 1, oy - 1, ox + 17, oy + 17, 0x88E3C685);
		context.drawBorder(ox - 1, oy - 1, 18, 18, 0xFFB8862D);
		drawTrackableItem(context, output, ox, oy, mx, my);
		return y + boxH;
	}

	private void drawTrackableItem(DrawContext context, ItemStack stack, int x, int y, int mx, int my) {
		if (stack == null || stack.isEmpty()) {
			return;
		}
		context.drawItem(stack, x, y);
		if (stack.getCount() > 1) {
			context.drawItemInSlot(this.textRenderer, stack, x, y);
		}
		if (mx >= x && mx < x + 16 && my >= y && my < y + 16) {
			this.hoveredRecipeStack = stack;
		}
	}
}
