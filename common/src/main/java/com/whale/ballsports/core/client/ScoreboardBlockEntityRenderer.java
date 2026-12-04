package com.whale.ballsports.core.client;

import com.whale.ballsports.core.registry.ModBlocks;
import com.whale.ballsports.sport.pingpong.block.PingPongTableBlock;
import com.whale.ballsports.core.match.ScoreboardBlock;
import com.whale.ballsports.core.match.ScoreboardBlockEntity;
import com.whale.ballsports.sport.badminton.physics.BadmintonCourtGeometry;
import com.whale.ballsports.sport.pingpong.physics.TableGeometry;
import net.minecraft.block.BlockState;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.block.entity.BlockEntityRenderer;
import net.minecraft.client.render.block.entity.BlockEntityRendererFactory;
import net.minecraft.client.resource.language.I18n;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.RotationAxis;
import net.minecraft.util.math.Vec3d;

/**
 * 记分牌 3D 世界内实时数字渲染：直接在牌面正反两侧绘制当前局比分、大比分与发球标记。
 */
public class ScoreboardBlockEntityRenderer implements BlockEntityRenderer<ScoreboardBlockEntity> {

	private final TextRenderer textRenderer;

	public ScoreboardBlockEntityRenderer(BlockEntityRendererFactory.Context ctx) {
		this.textRenderer = ctx.getTextRenderer();
	}

	@Override
	public void render(ScoreboardBlockEntity entity, float tickDelta, MatrixStack matrices,
					   VertexConsumerProvider vertexConsumers, int light, int overlay) {
		Direction facing = entity.getCachedState().contains(ScoreboardBlock.FACING)
				? entity.getCachedState().get(ScoreboardBlock.FACING)
				: Direction.NORTH;

		float baseYaw = switchFacingYaw(facing);
		renderFace(entity, matrices, vertexConsumers, light, baseYaw);
		renderFace(entity, matrices, vertexConsumers, light, baseYaw + 180.0F);
	}

	private void renderFace(ScoreboardBlockEntity entity, MatrixStack matrices,
							VertexConsumerProvider vertexConsumers, int light, float yawDeg) {
		matrices.push();
		matrices.translate(0.5F, 0.50F, 0.5F);
		matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(yawDeg));
		// 牌面厚度 z ∈ [5/16, 11/16]，向外偏 0.20F 保证贴在板前不 Z-fighting
		matrices.translate(0.0F, 0.0F, -0.20F);
		float scale = 0.0155F;
		matrices.scale(-scale, -scale, scale);

		// #2 按物理站位对齐记分牌左右两侧：换边（sideSignA 翻转）或从记分牌背面观看时，得分与发球箭头自动对应实际左右侧球台
		boolean aOnRight = isParticipantAOnRight(entity, yawDeg);
		int leftScore = aOnRight ? entity.getScoreB() : entity.getScoreA();
		int rightScore = aOnRight ? entity.getScoreA() : entity.getScoreB();
		int leftGames = aOnRight ? entity.getGamesB() : entity.getGamesA();
		int rightGames = aOnRight ? entity.getGamesA() : entity.getGamesB();

		String titleStr = I18n.translate(entity.isBadmintonMode()
				? "block.ballsports.scoreboard.badminton"
				: "block.ballsports.scoreboard.pingpong");
		matrices.push();
		matrices.translate(0.0F, -19.5F, 0.0F);
		matrices.scale(0.58F, 0.58F, 1.0F);
		int xTitle = -this.textRenderer.getWidth(titleStr) / 2;
		this.textRenderer.draw(titleStr, xTitle, 0, entity.isBadmintonMode() ? 0xFF7DD3FC : 0xFFFDE68A, false,
				matrices.peek().getPositionMatrix(), vertexConsumers,
				TextRenderer.TextLayerType.NORMAL, 0, light);
		matrices.pop();

		String mainScore = leftScore + " : " + rightScore;
		if (entity.isNoRulesMode() && (entity.getTeamACount() > 2 || entity.getTeamBCount() > 2)) {
			int leftCount = aOnRight ? entity.getTeamBCount() : entity.getTeamACount();
			int rightCount = aOnRight ? entity.getTeamACount() : entity.getTeamBCount();
			String rosterLine = I18n.translate("gui.ballsports.scoreboard.roster_line", leftCount, rightCount);
			matrices.push();
			matrices.translate(0.0F, -13.5F, 0.0F);
			matrices.scale(0.74F, 0.74F, 1.0F);
			int xRoster = -this.textRenderer.getWidth(rosterLine) / 2;
			this.textRenderer.draw(rosterLine, xRoster, 0, 0xFFCCCCCC, false,
					matrices.peek().getPositionMatrix(), vertexConsumers,
					TextRenderer.TextLayerType.NORMAL, 0, light);
			matrices.pop();
		}
		int xMain = -this.textRenderer.getWidth(mainScore) / 2;
		this.textRenderer.draw(mainScore, xMain, -5, 0xFFFFFF, false,
				matrices.peek().getPositionMatrix(), vertexConsumers,
				TextRenderer.TextLayerType.NORMAL, 0, light);

		String gameLine = "(" + leftGames + " - " + rightGames + ")";
		int xGame = -this.textRenderer.getWidth(gameLine) / 2;
		this.textRenderer.draw(gameLine, xGame, 5, 0xFFD700, false,
				matrices.peek().getPositionMatrix(), vertexConsumers,
				TextRenderer.TextLayerType.NORMAL, 0, light);

		if (entity.getPhase() == ScoreboardBlockEntity.PHASE_INTERMISSION) {
			String sw = I18n.translate("gui.ballsports.scoreboard.intermission_short",
					entity.getIntermissionSecondsRemaining());
			int xSw = -this.textRenderer.getWidth(sw) / 2;
			this.textRenderer.draw(sw, xSw, 14, 0x38BDF8, false,
					matrices.peek().getPositionMatrix(), vertexConsumers,
					TextRenderer.TextLayerType.NORMAL, 0, light);
		} else if (entity.getPhase() == ScoreboardBlockEntity.PHASE_PLAYING) {
			boolean serverIsA = (entity.getCurrentServerIndex() == 0);
			boolean serverIsRight = (serverIsA == aOnRight);
			String srv = I18n.translate(serverIsRight
					? "gui.ballsports.scoreboard.serve_right"
					: "gui.ballsports.scoreboard.serve_left");
			int xSrv = -this.textRenderer.getWidth(srv) / 2;
			this.textRenderer.draw(srv, xSrv, 14, 0x55FF55, false,
					matrices.peek().getPositionMatrix(), vertexConsumers,
					TextRenderer.TextLayerType.NORMAL, 0, light);
		}
		matrices.pop();
	}

	private static boolean isParticipantAOnRight(ScoreboardBlockEntity entity, float yawDeg) {
		if (entity.getWorld() == null) {
			return false;
		}
		Vec3d uAxis = null;
		if (entity.isBadmintonMode()) {
			BadmintonCourtGeometry.CourtSpec court = BadmintonCourtGeometry.findCourtSpec(
					entity.getWorld(), Vec3d.ofCenter(entity.getPos()));
			if (court != null) {
				uAxis = court.uAxis();
			}
		}
		if (uAxis == null) {
			TableGeometry.TableSpec spec = TableGeometry.findTableSpec(entity.getWorld(), Vec3d.ofCenter(entity.getPos()));
			if (spec != null) {
				uAxis = spec.alongX ? new Vec3d(1.0, 0.0, 0.0) : new Vec3d(0.0, 0.0, 1.0);
			}
		}
		if (uAxis == null) {
			BadmintonCourtGeometry.CourtSpec court = BadmintonCourtGeometry.findCourtSpec(
					entity.getWorld(), Vec3d.ofCenter(entity.getPos()));
			if (court != null) {
				uAxis = court.uAxis();
			}
		}
		if (uAxis == null) {
			return false;
		}
		Vec3d sideA = uAxis.multiply(entity.getSideSignA());
		double rad = Math.toRadians(yawDeg);
		Vec3d faceRight = new Vec3d(-Math.cos(rad), 0.0, Math.sin(rad));
		double dot = sideA.dotProduct(faceRight);
		if (Math.abs(dot) > 0.25) {
			return dot > 0.0;
		}
		// 若记分牌垂直于长轴摆放，默认 A 在红方左侧
		return false;
	}

	private static float switchFacingYaw(Direction facing) {
		switch (facing) {
			case SOUTH:
				return 180.0F;
			case WEST:
				return 90.0F;
			case EAST:
				return 270.0F;
			case NORTH:
			default:
				return 0.0F;
		}
	}
}
