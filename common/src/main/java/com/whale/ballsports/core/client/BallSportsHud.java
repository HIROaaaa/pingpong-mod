package com.whale.ballsports.core.client;

import com.whale.ballsports.core.match.MatchStamina;
import com.whale.ballsports.core.registry.ModItems;
import com.whale.ballsports.sport.badminton.item.ShuttlecockItem;
import com.whale.ballsports.sport.badminton.physics.BadmintonPhysics;
import com.whale.ballsports.sport.pingpong.item.PingPongBallItem;
import com.whale.ballsports.core.match.ScoreboardBlockEntity;
import com.whale.ballsports.core.match.ScoreboardMatchRegistry;
import com.whale.ballsports.core.platform.BallSportsServices;
import com.whale.ballsports.core.util.PlayerHand;
import com.whale.ballsports.core.util.StrokeType;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;

/**
 * 手持球拍（或正在抛球）时在准星下方显示状态。
 *
 * 显示内容：手型、拍面俯仰、侧偏、跟球视角开关，以及蓄力条
 * —— 光看手里的模型不够直观，「角度改了 / 力度攒了多少 / 现在是正手还是反手」必须一眼可见。
 */
public final class BallSportsHud {

	private static final int BAR_WIDTH = 62;
	private static final int BAR_HEIGHT = 5;
	/** 力度条与必杀条宽度 */
	private static final int POWER_BAR_WIDTH = 112;
	private static final int SMASH_BAR_HEIGHT = 6;

	private BallSportsHud() {
	}

	public static void register() {
		BallSportsServices.client().registerHudRender(BallSportsHud::onHudRender);
	}

	private static void onHudRender(DrawContext context, float tickDelta) {
		MinecraftClient client = MinecraftClient.getInstance();
		if (client.player == null || client.options.hudHidden) {
			return;
		}

		int centerX = client.getWindow().getScaledWidth() / 2;
		drawScoreboardBanner(context, client, centerX);
		drawMatchStaminaBar(context, client, centerX);

		boolean holdingPaddle = client.player.getMainHandStack().isOf(ModItems.PINGPONG_PADDLE);
		boolean holdingBadminton = client.player.getMainHandStack().isOf(ModItems.BADMINTON_RACKET);
		// 抛球蓄力时也要显示力度条
		boolean chargingPingPongToss = client.player.isUsingItem()
				&& client.player.getActiveItem().isOf(ModItems.PINGPONG_BALL);
		boolean chargingShuttleToss = client.player.isUsingItem()
				&& client.player.getActiveItem().isOf(ModItems.SHUTTLECOCK);
		boolean chargingToss = chargingPingPongToss || chargingShuttleToss;
		if (!holdingPaddle && !holdingBadminton && !chargingToss) {
			return;
		}

		// 下沉停靠在血条/护甲条正上方区域，不遮挡中央球台与落点视野
		boolean hasArmor = client.player.getArmor() > 0;
		int bottomAnchor = client.getWindow().getScaledHeight() - (hasArmor ? 54 : 44);
		if (BallSportsClientSettings.isShowStaminaHud() && BallSportsClientState.isMatchStaminaActive()) {
			bottomAnchor -= 13;
		}

		if (chargingToss) {
			drawTossCharge(context, client, centerX, bottomAnchor - 18, chargingShuttleToss);
			return;
		}
		if (holdingBadminton) {
			drawBadmintonHud(context, client, centerX, bottomAnchor);
			return;
		}

		int barY = bottomAnchor - 16;
		int smashLabelY = barY - 22;
		drawSmashBar(context, client, centerX, smashLabelY);

		double tilt = BallSportsClientState.tilt();
		double side = BallSportsClientState.sideTilt();

		// 立体框格双轴指示条（俯仰 / 侧偏），含档位刻度与高亮滑块游标
		int leftX = centerX - BAR_WIDTH - 6;
		int rightX = centerX + 6;
		drawSlider(context, client, leftX, barY, tilt, "hud.ballsports.slider.tilt", 0xFF38D6FF, 0xFFFF8E42);
		drawSlider(context, client, rightX, barY, side, "hud.ballsports.slider.side", 0xFF45E6A6, 0xFFDA6BFF);

		// 紧凑状态栈（自必杀条上方按需依次向上堆叠，绝不互相遮挡）
		int topHintY = smashLabelY - 13;
		drawModeCapsule(context, client, centerX, topHintY);
		topHintY -= 12;

		if (BallSportsClientState.isCharging()) {
			drawPowerBar(context, client, centerX, topHintY + 3, BallSportsClientState.chargeRatio());
			topHintY -= 10;
		}

		com.whale.ballsports.sport.pingpong.physics.TableGeometry.SpatialContext ctx = BallSportsClientState.latestContext();
		if (ctx != null && ctx.hasBall && ctx.isServe && BallSportsClientSettings.isServeMode()) {
			context.drawCenteredTextWithShadow(client.textRenderer,
					Text.translatable("hud.ballsports.serve_mode.on").formatted(Formatting.AQUA),
					centerX, topHintY, 0xFFFFFF);
			topHintY -= 11;
		}

		ScoreboardBlockEntity activeBoard = ScoreboardMatchRegistry.findActiveMatchNear(client.world, client.player.getPos());
		if (activeBoard != null && activeBoard.isDoublesMode()
				&& client.player.getUuid().equals(activeBoard.getCurrentServerUuid())
				&& (client.player.getOffHandStack().isOf(ModItems.PINGPONG_BALL)
				|| (ctx != null && ctx.hasBall && ctx.isServe))) {
			context.drawCenteredTextWithShadow(client.textRenderer,
					Text.translatable("hud.ballsports.doubles.serve_right_hint").formatted(Formatting.YELLOW),
					centerX, topHintY, 0xFFFFFF);
		}
	}

	/** 屏幕上方紧凑赛事播报风悬浮记分条（红/蓝阵营条 + 中央局分/小分徽章 + 精简发球与多拍副条）。 */
	private static void drawScoreboardBanner(DrawContext context, MinecraftClient client, int centerX) {
		if (client.world == null || client.player == null) {
			return;
		}
		ScoreboardBlockEntity board = ScoreboardMatchRegistry.findBoardNear(client.world, client.player.getPos());
		if (board == null || board.getPhase() == ScoreboardBlockEntity.PHASE_WAITING) {
			return;
		}
		String rawNameA = board.getNameA().isEmpty()
				? Text.translatable("gui.ballsports.scoreboard.team_red").getString()
				: board.getTeamLabelA();
		String rawNameB = board.getNameB().isEmpty()
				? Text.translatable("gui.ballsports.scoreboard.team_blue").getString()
				: board.getTeamLabelB();

		int sideMaxPx = 68;
		String nameA = ellipsize(client, rawNameA, sideMaxPx);
		String nameB = ellipsize(client, rawNameB, sideMaxPx);
		int nameSlotW = Math.max(46, Math.min(76, Math.max(
				client.textRenderer.getWidth(nameA),
				client.textRenderer.getWidth(nameB)) + 16));

		boolean playing = board.getPhase() == ScoreboardBlockEntity.PHASE_PLAYING;
		boolean intermission = board.isIntermission();
		boolean activeScoreView = playing || intermission;
		int serverSide = activeScoreView ? board.getCurrentServerIndex() : -1;

		String centerScore = activeScoreView
				? (board.getScoreA() + " : " + board.getScoreB())
				: (board.getGamesA() + " - " + board.getGamesB());
		Text centerText = Text.literal(centerScore).formatted(Formatting.BOLD);
		int scoreNumW = client.textRenderer.getWidth(centerText);
		int badgeW = activeScoreView ? (scoreNumW + 34) : (scoreNumW + 22);

		int topY = 5;
		int mainH = 16;
		int totalW = nameSlotW * 2 + badgeW;
		int leftX = centerX - totalW / 2;
		int badgeX = leftX + nameSlotW;
		int rightX = badgeX + badgeW;

		// 外框 + 顶部细微高光
		context.fill(leftX - 1, topY - 1, leftX + totalW + 1, topY + mainH + 1, 0xE60B0E15);
		// 红方区块 + 左侧红条标记
		context.fill(leftX, topY, badgeX, topY + mainH, 0xD835131B);
		context.fill(leftX, topY, leftX + 2, topY + mainH, 0xFFE5484D);
		// 蓝方区块 + 右侧蓝条标记
		context.fill(rightX, topY, rightX + nameSlotW, topY + mainH, 0xD812243E);
		context.fill(rightX + nameSlotW - 2, topY, rightX + nameSlotW, topY + mainH, 0xFF38BDF8);
		// 中央记分徽章底板 + 顶部微亮线
		context.fill(badgeX, topY, rightX, topY + mainH, 0xEC161B26);
		context.fill(leftX, topY, leftX + totalW, topY + 1, 0x28FFFFFF);
		context.fill(badgeX, topY, badgeX + 1, topY + mainH, 0x66FFFFFF);
		context.fill(rightX - 1, topY, rightX, topY + mainH, 0x66FFFFFF);

		// 队名（发球方带绿色发光圆点）
		int textY = topY + 4;
		if (serverSide == 0) {
			context.fill(leftX + 5, topY + 6, leftX + 8, topY + 9, 0xFF4ADE80);
		}
		int nameAX = badgeX - 5 - client.textRenderer.getWidth(nameA);
		context.drawTextWithShadow(client.textRenderer, Text.literal(nameA), nameAX, textY, 0xFFFFD6DC);

		if (serverSide == 1) {
			context.fill(rightX + nameSlotW - 8, topY + 6, rightX + nameSlotW - 5, topY + 9, 0xFF4ADE80);
		}
		context.drawTextWithShadow(client.textRenderer, Text.literal(nameB), rightX + 5, textY, 0xFFD6EDFF);

		// 中央局分 + 比分
		if (activeScoreView) {
			context.drawTextWithShadow(client.textRenderer,
					Text.literal(String.valueOf(board.getGamesA())).formatted(Formatting.GOLD),
					badgeX + 5, textY, 0xFFFFFF);
			String gB = String.valueOf(board.getGamesB());
			context.drawTextWithShadow(client.textRenderer,
					Text.literal(gB).formatted(Formatting.GOLD),
					rightX - 5 - client.textRenderer.getWidth(gB), textY, 0xFFFFFF);
			context.drawCenteredTextWithShadow(client.textRenderer, centerText, centerX, textY, 0xFFFFFF);
		} else {
			context.drawCenteredTextWithShadow(client.textRenderer, centerText, centerX, textY, 0xFFFFD700);
		}

		// 第二行紧凑副标签：间歇期显示醒目换边倒计时，其余显示发球人或冠军播报
		Text subLine;
		int subTextColor = 0xFFE2E8F0;
		if (intermission) {
			int sec = board.getIntermissionSecondsRemaining();
			Formatting fmtColor = sec <= 3 ? Formatting.YELLOW : Formatting.AQUA;
			subLine = Text.translatable(board.getIntermissionReason().hudBannerKey, sec)
					.formatted(fmtColor, Formatting.BOLD);
			subTextColor = sec <= 3 ? 0xFFFDE047 : 0xFF38BDF8;
		} else if (playing) {
			String srvShort = ellipsize(client, board.getCurrentServerName(), 58);
			Text serveInfo = board.isDeuce()
					? Text.translatable(board.isBadmintonMode()
					? "hud.ballsports.banner.compact_deuce_badminton" : "hud.ballsports.banner.compact_deuce", srvShort)
					: Text.translatable(board.isBadmintonMode()
					? "hud.ballsports.banner.compact_serve_badminton" : "hud.ballsports.banner.compact_serve",
					srvShort, board.getRemainingServes());
			if (board.getRallyHits() > 0) {
				subLine = Text.translatable("hud.ballsports.banner.compact_with_rally",
						serveInfo, board.getRallyHits(), String.format("%.1f", board.getLastShotSpeedBps()));
			} else {
				subLine = serveInfo;
			}
		} else {
			String winShort = ellipsize(client, board.getWinnerName(), 84);
			subLine = Text.translatable("hud.ballsports.banner.compact_winner", winShort).formatted(Formatting.GOLD);
		}

		int subW = Math.min(Math.max(totalW + 44, client.textRenderer.getWidth(subLine) + 14),
				Math.max(120, client.getWindow().getScaledWidth() - 16));
		int subY = topY + mainH + 1;
		context.fill(centerX - subW / 2, subY, centerX + subW / 2, subY + 10, intermission ? 0xE6142838 : 0xBA10141D);
		context.fill(centerX - subW / 2, subY + 9, centerX + subW / 2, subY + 10, intermission ? 0xFF38BDF8 : 0x4488A0C0);
		context.drawCenteredTextWithShadow(client.textRenderer, subLine, centerX, subY + 1, subTextColor);
	}

	private static String ellipsize(MinecraftClient client, String text, int maxPx) {
		if (text == null || text.isEmpty() || client.textRenderer.getWidth(text) <= maxPx) {
			return text == null ? "" : text;
		}
		String ellipsis = "…";
		int limit = Math.max(8, maxPx - client.textRenderer.getWidth(ellipsis));
		String trimmed = client.textRenderer.trimToWidth(text, limit);
		return trimmed + ellipsis;
	}

	/** 紧凑常驻状态胶囊：辅助/手动模式 · 正/反手 | 下一拍类型。 */
	private static void drawModeCapsule(DrawContext context, MinecraftClient client, int centerX, int y) {
		PlayerHand hand = BallSportsClientState.hand();
		boolean autoMode = BallSportsClientState.isAutoHandMode();
		StrokeType preview = BallSportsClient.previewStroke(client);
		StrokeType stroke = preview != null ? preview : BallSportsClientState.lastStroke();

		Text handText = Text.translatable(hand.translationKey())
				.formatted(hand == PlayerHand.FOREHAND ? Formatting.AQUA : Formatting.LIGHT_PURPLE);
		Text modeText = Text.translatable(autoMode ? "hud.ballsports.mode.auto" : "hud.ballsports.mode.manual", handText)
				.formatted(autoMode ? Formatting.GREEN : Formatting.GOLD);
		Text strokeName = Text.translatable(stroke.translationKey)
				.formatted(preview != null ? Formatting.YELLOW : Formatting.WHITE);
		Text line = Text.translatable("hud.ballsports.compact_status", modeText, strokeName);

		int w = Math.max(88, client.textRenderer.getWidth(line) + 12);
		context.fill(centerX - w / 2, y - 1, centerX + w / 2, y + 10, 0x9E10141D);
		context.drawBorder(centerX - w / 2, y - 1, w, 11, autoMode ? 0x8838D6FF : 0x88F59E0B);
		context.drawCenteredTextWithShadow(client.textRenderer, line, centerX, y + 1, 0xFFFFFF);
	}

	/** 抛球蓄力条（乒乓球与羽毛球共用）。 */
	private static void drawTossCharge(DrawContext context, MinecraftClient client, int centerX, int baseY, boolean shuttlecock) {
		PlayerEntity player = client.player;
		int usedTicks = player.getItemUseTime();
		double ratio = shuttlecock
				? ShuttlecockItem.chargeRatio(usedTicks)
				: PingPongBallItem.chargeRatio(usedTicks);

		context.drawCenteredTextWithShadow(client.textRenderer,
				Text.translatable("hud.ballsports.toss_charge", (int) Math.round(ratio * 100.0))
						.formatted(Formatting.YELLOW),
				centerX, baseY, 0xFFFFFF);
		drawPowerBar(context, client, centerX, baseY + 14, ratio);
	}

	/** 比赛模式专属底部体力条（非正式体力开启状态或设置关闭时自动隐藏）。 */
	private static void drawMatchStaminaBar(DrawContext context, MinecraftClient client, int centerX) {
		if (!BallSportsClientSettings.isShowStaminaHud() || !BallSportsClientState.isMatchStaminaActive()) {
			return;
		}
		boolean hasArmor = client.player.getArmor() > 0;
		int y = client.getWindow().getScaledHeight() - (hasArmor ? 55 : 45);
		float stam = BallSportsClientState.matchStamina();
		float frac = Math.max(0.0F, Math.min(1.0F, stam / MatchStamina.MAX_STAMINA));
		int barW = POWER_BAR_WIDTH;
		int left = centerX - barW / 2;

		boolean low = stam <= MatchStamina.EXHAUSTED_THRESHOLD;
		boolean pulse = (System.currentTimeMillis() / 220L) % 2L == 0L;
		int border = low ? (pulse ? 0xFFFF4D4D : 0xFF991B1B) : 0xD80A0E16;
		drawFramedTrack(context, left, y, barW, 5, border, 0xC4151B26);

		int filled = Math.round(barW * frac);
		if (filled > 0) {
			int body = low ? 0xFFEF4444 : (stam <= 45.0F ? 0xFFF59E0B : 0xFF22D3EE);
			int sheen = low ? 0x60FCA5A5 : 0x55FFFFFF;
			drawGlossFill(context, left, y, filled, 5, body, sheen);
		}
		Text label = Text.translatable(
				low ? "hud.ballsports.stamina.low" : "hud.ballsports.stamina.bar",
				Math.round(stam))
				.formatted(low ? Formatting.RED : Formatting.AQUA);
		context.drawCenteredTextWithShadow(client.textRenderer, label, centerX, y - 9, 0xFFFFFF);
	}

	/** 羽毛球拍专属底部 HUD：1~9 档位分段卡槽 + 长按蓄力叠加条 + 必杀条 + 跳杀状态胶囊。 */
	private static void drawBadmintonHud(DrawContext context, MinecraftClient client, int centerX, int bottomAnchor) {
		int tier = BallSportsClientState.badmintonTier();
		boolean holdingCharge = BallSportsClientState.isBadmintonHoldActive();
		double activePower = holdingCharge
				? BallSportsClientState.badmintonHoldChargePower()
				: BadmintonPhysics.powerForTier(tier);

		int segW = 12;
		int gap = 2;
		int totalW = 9 * segW + 8 * gap;
		int barY = bottomAnchor - 14;
		int startX = centerX - totalW / 2;

		for (int i = 0; i < 9; i++) {
			int sx = startX + i * (segW + gap);
			boolean selected = (i + 1) == tier && !holdingCharge;
			boolean filled = holdingCharge
					? ((i + 1) / 9.0 <= activePower + 0.04)
					: ((i + 1) <= tier);
			int border = selected ? 0xFF38BDF8 : 0xAA0F172A;
			int bg = filled
					? (i >= 7 ? 0xFFEF4444 : (i >= 4 ? 0xFFF59E0B : 0xFF10B981))
					: 0xB0151B26;
			drawFramedTrack(context, sx, barY, segW, 8, border, bg);
			context.drawCenteredTextWithShadow(client.textRenderer, Text.literal(String.valueOf(i + 1)),
					sx + segW / 2, barY, selected ? 0xFFFFFF : (filled ? 0xFFE2E8F0 : 0xFF64748B));
		}

		int smashLabelY = barY - 22;
		drawSmashBar(context, client, centerX, smashLabelY);

		int topHintY = smashLabelY - 13;
		boolean holdingShuttleOffhand = client.player != null && client.player.getOffHandStack().isOf(ModItems.SHUTTLECOCK);
		boolean servePressed = BallSportsClientState.isBadmintonServePressed();
		float serveVisual = servePressed ? BallSportsClientState.badmintonServeVisualChargeRatio() : 0.0F;
		BallSportsClientState.BadmintonServeStyle serveStyle = BallSportsClientState.badmintonServeStyle();
		String styleKey = serveStyle == BallSportsClientState.BadmintonServeStyle.BACKHAND
				? "hud.ballsports.badminton.serve_backhand"
				: "hud.ballsports.badminton.serve_forehand";
		String shortStyleKey = serveStyle == BallSportsClientState.BadmintonServeStyle.BACKHAND
				? "hud.ballsports.badminton.serve_switched_backhand"
				: "hud.ballsports.badminton.serve_switched_forehand";

		boolean airborne = client.player != null && !client.player.isOnGround();
		Text infoLine;
		if (servePressed) {
			infoLine = Text.translatable("hud.ballsports.badminton.serve_charge",
					Text.translatable(shortStyleKey), Math.round(serveVisual * 100.0F)).formatted(Formatting.GOLD);
		} else if (holdingCharge) {
			infoLine = Text.translatable("hud.ballsports.badminton.hold_power",
					Math.round(activePower * 100.0)).formatted(Formatting.GOLD);
		} else if (airborne && activePower >= 0.55) {
			infoLine = Text.translatable("hud.ballsports.badminton.jump_smash_ready", tier)
					.formatted(Formatting.RED, Formatting.BOLD);
		} else {
			infoLine = Text.translatable("hud.ballsports.badminton.tier_label", tier,
					String.format("%.2f", activePower)).formatted(Formatting.AQUA);
		}
		int w = Math.max(96, client.textRenderer.getWidth(infoLine) + 12);
		context.fill(centerX - w / 2, topHintY - 1, centerX + w / 2, topHintY + 10, 0x9E10141D);
		context.drawBorder(centerX - w / 2, topHintY - 1, w, 11, 0x8838BDF8);
		context.drawCenteredTextWithShadow(client.textRenderer, infoLine, centerX, topHintY + 1, 0xFFFFFF);

		if (servePressed) {
			drawPowerBar(context, client, centerX, topHintY - 9, serveVisual);
		} else if (holdingCharge) {
			drawPowerBar(context, client, centerX, topHintY - 9, activePower);
		} else if (holdingShuttleOffhand) {
			context.drawCenteredTextWithShadow(client.textRenderer,
					Text.translatable(styleKey).formatted(Formatting.YELLOW),
					centerX, topHintY - 11, 0xFFFFFF);
		}
	}

	/** 绘制带外框与内凹槽底的胶囊槽位。 */
	private static void drawFramedTrack(DrawContext context, int x, int y, int width, int height, int borderColor, int bgColor) {
		context.fill(x - 1, y - 1, x + width + 1, y + height + 1, borderColor);
		context.fill(x, y, x + width, y + height, bgColor);
		context.fill(x, y, x + width, y + 1, 0x24FFFFFF);
	}

	/** 带高光层的双色渐变填充。 */
	private static void drawGlossFill(DrawContext context, int x, int y, int width, int height, int bodyColor, int sheenColor) {
		if (width <= 0 || height <= 0) {
			return;
		}
		context.fill(x, y, x + width, y + height, bodyColor);
		context.fill(x, y, x + width, y + Math.max(1, height / 3), sheenColor);
	}

	/** 以中点为 0 的带边框刻度滑块，正数向右，附紧凑轴名称。 */
	private static void drawSlider(DrawContext context, MinecraftClient client, int x, int y, double value,
								   String labelKey, int posColor, int negColor) {
		drawFramedTrack(context, x, y, BAR_WIDTH, BAR_HEIGHT, 0xD80A0E16, 0xC4151B26);

		int mid = x + BAR_WIDTH / 2;
		int quarter = BAR_WIDTH / 4;
		context.fill(x + quarter, y + 1, x + quarter + 1, y + BAR_HEIGHT - 1, 0x559AA8BC);
		context.fill(x + BAR_WIDTH - quarter, y + 1, x + BAR_WIDTH - quarter + 1, y + BAR_HEIGHT - 1, 0x559AA8BC);
		context.fill(mid, y, mid + 1, y + BAR_HEIGHT, 0xFFDCE4F0);

		double clamped = Math.max(-1.0, Math.min(1.0, value));
		int offset = (int) Math.round(clamped * (BAR_WIDTH / 2.0 - 2));
		int fillColor = clamped >= 0.0 ? posColor : negColor;
		int sheenColor = (fillColor & 0x00FFFFFF) | 0x60000000;
		if (offset > 0) {
			drawGlossFill(context, mid + 1, y + 1, offset, BAR_HEIGHT - 2, fillColor, 0x45FFFFFF);
		} else if (offset < 0) {
			drawGlossFill(context, mid + offset, y + 1, -offset, BAR_HEIGHT - 2, fillColor, 0x45FFFFFF);
		} else {
			context.fill(mid - 1, y + 1, mid + 2, y + BAR_HEIGHT - 1, sheenColor);
		}

		// 游标指针（高 7px 的亮白游标 + 阴影，方便一眼看出当前滚轮档位）
		int knobX = mid + offset;
		context.fill(knobX - 1, y - 1, knobX + 2, y + BAR_HEIGHT + 1, 0xFF0A0D14);
		context.fill(knobX, y - 1, knobX + 1, y + BAR_HEIGHT + 1, 0xFFF8FAFC);

		context.drawCenteredTextWithShadow(client.textRenderer,
				Text.translatable(labelKey), mid, y + BAR_HEIGHT + 3, 0xFFAAB6C8);
	}

	/** 从左往右填充的带框力度条，颜色随力度由青转金转红。 */
	private static void drawPowerBar(DrawContext context, MinecraftClient client, int centerX, int y, double ratio) {
		int left = centerX - POWER_BAR_WIDTH / 2;
		drawFramedTrack(context, left, y, POWER_BAR_WIDTH, BAR_HEIGHT, 0xD80A0E16, 0xC4151B26);
		int filled = (int) Math.round(POWER_BAR_WIDTH * Math.max(0.0, Math.min(1.0, ratio)));
		if (filled > 0) {
			int color = ratio < 0.5 ? 0xFF38D6FF : (ratio < 0.85 ? 0xFFFFCA3A : 0xFFFF4D4D);
			drawGlossFill(context, left, y, filled, BAR_HEIGHT, color, 0x55FFFFFF);
		}
	}

	/** 必杀模式蓄力进度条与状态提示（分段刻度 + 外框发光渐变）。 */
	private static void drawSmashBar(DrawContext context, MinecraftClient client, int centerX, int y) {
		float meter = BallSportsClientState.smashMeter();
		boolean active = BallSportsClientState.isSmashActive();
		Text label;
		if (active) {
			label = Text.translatable("hud.ballsports.smash.active").formatted(Formatting.RED, Formatting.BOLD);
		} else if (meter >= 0.999F) {
			Text keyText = BallSportsClient.keySmashMode != null
					? BallSportsClient.keySmashMode.getBoundKeyLocalizedText()
					: Text.literal("R");
			label = Text.translatable("hud.ballsports.smash.ready", keyText).formatted(Formatting.GOLD, Formatting.BOLD);
		} else {
			label = Text.translatable("hud.ballsports.smash.charge", Math.round(meter * 100.0F))
					.formatted(Formatting.GRAY);
		}
		context.drawCenteredTextWithShadow(client.textRenderer, label, centerX, y, 0xFFFFFF);

		int left = centerX - POWER_BAR_WIDTH / 2;
		int barY = y + 10;
		boolean pulse = (System.currentTimeMillis() / 220L) % 2L == 0L;
		int borderColor = active
				? (pulse ? 0xFFFF6E3A : 0xFFFF3322)
				: (meter >= 0.999F ? (pulse ? 0xFFFFD84D : 0xFFE6A219) : 0xD80A0E16);
		drawFramedTrack(context, left, barY, POWER_BAR_WIDTH, SMASH_BAR_HEIGHT, borderColor, 0xC8121620);

		int filled = (int) Math.round(POWER_BAR_WIDTH * Math.max(0.0, Math.min(1.0, meter)));
		if (filled > 0) {
			int bodyColor = active
					? 0xFFFF3B24
					: (meter >= 0.999F ? 0xFFFFA812 : 0xFFB84DFF);
			int sheenColor = active
					? 0x80FF9E44
					: (meter >= 0.999F ? 0x88FFE678 : 0x70E68CFF);
			drawGlossFill(context, left, barY, filled, SMASH_BAR_HEIGHT, bodyColor, sheenColor);
			// 进度前沿高光竖线
			if (filled < POWER_BAR_WIDTH) {
				context.fill(left + filled - 1, barY, left + filled, barY + SMASH_BAR_HEIGHT, 0xE0FFFFFF);
			}
		}

		// 4 等分刻度分隔线，让每拍涨条更加直观
		for (int seg = 1; seg <= 3; seg++) {
			int sx = left + (POWER_BAR_WIDTH * seg) / 4;
			context.fill(sx, barY, sx + 1, barY + SMASH_BAR_HEIGHT, 0x600A0D14);
		}
	}
}
