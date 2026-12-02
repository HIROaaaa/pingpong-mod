package com.whale.ballsports.sport.pingpong.client;

import com.whale.ballsports.BallSportsMod;
import com.whale.ballsports.sport.pingpong.entity.PingPongBallEntity;
import net.minecraft.client.render.OverlayTexture;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.entity.EntityRenderer;
import net.minecraft.client.render.entity.EntityRendererFactory;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.RotationAxis;
import net.minecraft.util.math.Vec3d;
import org.joml.Matrix3f;
import org.joml.Matrix4f;

/**
 * 乒乓球 3D 球体渲染：以真实细分球面（8 纬环 × 16 经段）+ 真实三维自旋滚转绘制乒乓球实体，
 * 从任意视角观看均为立体的光滑小球，并可清晰看出上旋/下旋/侧旋时的表面赤道纹滚动。
 */
public class PingPongBallRenderer extends EntityRenderer<PingPongBallEntity> {

	private static final Identifier TEXTURE = BallSportsMod.id("textures/entity/pingpong_ball.png");
	private static final float VISUAL_RADIUS = 0.095F;
	private static final int LAT_RINGS = 8;
	private static final int LON_SEGMENTS = 16;

	public PingPongBallRenderer(EntityRendererFactory.Context context) {
		super(context);
		this.shadowRadius = 0.09F;
		this.shadowOpacity = 0.30F;
	}

	@Override
	public boolean shouldRender(PingPongBallEntity entity, net.minecraft.client.render.Frustum frustum,
								double x, double y, double z) {
		return entity != null && entity.shouldRender(x, y, z);
	}

	@Override
	public void render(PingPongBallEntity entity, float yaw, float tickDelta, MatrixStack matrices,
					   VertexConsumerProvider vertexConsumers, int light) {
		matrices.push();

		float ballScale = entity.getBallScale();
		boolean highlight = entity.isHighlightGlow();
		this.shadowRadius = 0.09F * ballScale;
		int renderLight = highlight ? 0x00F000F0 : light;
		float visualRadius = VISUAL_RADIUS * ballScale;

		// 实体坐标原点在碰撞箱底部，球心抬高 0.10 * ballScale 格对齐物理包络
		matrices.translate(0.0, 0.10 * ballScale, 0.0);

		Vec3d spin = entity.getSpin();
		float spinPhase = entity.age + tickDelta;
		matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees((float) (spin.z * spinPhase * 6.0)));
		matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees((float) (spin.x * spinPhase * 6.0)));
		matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees((float) (spin.y * spinPhase * 6.0)));

		MatrixStack.Entry entry = matrices.peek();
		Matrix4f posMat = entry.getPositionMatrix();
		Matrix3f normMat = entry.getNormalMatrix();
		VertexConsumer vc = vertexConsumers.getBuffer(RenderLayer.getEntitySolid(TEXTURE));

		for (int lat = 0; lat < LAT_RINGS; lat++) {
			double theta0 = Math.PI * lat / LAT_RINGS;
			double theta1 = Math.PI * (lat + 1) / LAT_RINGS;
			float sin0 = (float) Math.sin(theta0);
			float cos0 = (float) Math.cos(theta0);
			float sin1 = (float) Math.sin(theta1);
			float cos1 = (float) Math.cos(theta1);
			float v0 = (float) lat / LAT_RINGS;
			float v1 = (float) (lat + 1) / LAT_RINGS;

			for (int lon = 0; lon < LON_SEGMENTS; lon++) {
				double phi0 = 2.0 * Math.PI * lon / LON_SEGMENTS;
				double phi1 = 2.0 * Math.PI * (lon + 1) / LON_SEGMENTS;
				float u0 = (float) lon / LON_SEGMENTS;
				float u1 = (float) (lon + 1) / LON_SEGMENTS;

				float nx00 = sin0 * (float) Math.cos(phi0);
				float ny00 = cos0;
				float nz00 = sin0 * (float) Math.sin(phi0);

				float nx10 = sin1 * (float) Math.cos(phi0);
				float ny10 = cos1;
				float nz10 = sin1 * (float) Math.sin(phi0);

				float nx11 = sin1 * (float) Math.cos(phi1);
				float ny11 = cos1;
				float nz11 = sin1 * (float) Math.sin(phi1);

				float nx01 = sin0 * (float) Math.cos(phi1);
				float ny01 = cos0;
				float nz01 = sin0 * (float) Math.sin(phi1);

				emitSphereVertex(vc, posMat, normMat, nx00, ny00, nz00, u0, v0, renderLight, visualRadius);
				emitSphereVertex(vc, posMat, normMat, nx10, ny10, nz10, u0, v1, renderLight, visualRadius);
				emitSphereVertex(vc, posMat, normMat, nx11, ny11, nz11, u1, v1, renderLight, visualRadius);
				emitSphereVertex(vc, posMat, normMat, nx01, ny01, nz01, u1, v0, renderLight, visualRadius);
			}
		}

		matrices.pop();
		super.render(entity, yaw, tickDelta, matrices, vertexConsumers, light);
	}

	private static void emitSphereVertex(VertexConsumer vc, Matrix4f posMat, Matrix3f normMat,
										 float nx, float ny, float nz, float u, float v, int light, float radius) {
		vc.vertex(posMat, nx * radius, ny * radius, nz * radius)
				.color(255, 255, 255, 255)
				.texture(u, v)
				.overlay(OverlayTexture.DEFAULT_UV)
				.light(light)
				.normal(normMat, nx, ny, nz)
				.next();
	}

	@Override
	public Identifier getTexture(PingPongBallEntity entity) {
		return TEXTURE;
	}
}
