package com.whale.pingpong.client;

import com.whale.pingpong.PingPongMod;
import com.whale.pingpong.entity.PingPongBallEntity;
import net.minecraft.client.render.OverlayTexture;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.entity.EntityRenderer;
import net.minecraft.client.render.entity.EntityRendererFactory;
import net.minecraft.client.render.entity.state.EntityRenderState;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.RotationAxis;
import net.minecraft.util.math.Vec3d;

/**
 * 乒乓球 3D 球体渲染（MC 1.21.4 EntityRenderState 版本）。
 */
public class PingPongBallRenderer extends EntityRenderer<PingPongBallEntity, PingPongBallRenderer.BallRenderState> {

	public static final class BallRenderState extends EntityRenderState {
		public double spinX;
		public double spinY;
		public double spinZ;
		public float spinPhase;
	}

	private static final Identifier TEXTURE = PingPongMod.id("textures/entity/pingpong_ball.png");
	private static final float VISUAL_RADIUS = 0.095F;
	private static final int LAT_RINGS = 8;
	private static final int LON_SEGMENTS = 16;

	public PingPongBallRenderer(EntityRendererFactory.Context context) {
		super(context);
		this.shadowRadius = 0.09F;
		this.shadowOpacity = 0.30F;
	}

	@Override
	public BallRenderState createRenderState() {
		return new BallRenderState();
	}

	@Override
	public void updateRenderState(PingPongBallEntity entity, BallRenderState state, float tickDelta) {
		super.updateRenderState(entity, state, tickDelta);
		Vec3d spin = entity.getSpin();
		state.spinX = spin.x;
		state.spinY = spin.y;
		state.spinZ = spin.z;
		state.spinPhase = entity.age + tickDelta;
	}

	@Override
	public void render(BallRenderState state, MatrixStack matrices,
					   VertexConsumerProvider vertexConsumers, int light) {
		matrices.push();

		matrices.translate(0.0, 0.10, 0.0);

		float spinPhase = state.spinPhase;
		matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees((float) (state.spinZ * spinPhase * 6.0)));
		matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees((float) (state.spinX * spinPhase * 6.0)));
		matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees((float) (state.spinY * spinPhase * 6.0)));

		MatrixStack.Entry entry = matrices.peek();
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

				emitSphereVertex(vc, entry, nx00, ny00, nz00, u0, v0, light);
				emitSphereVertex(vc, entry, nx10, ny10, nz10, u0, v1, light);
				emitSphereVertex(vc, entry, nx11, ny11, nz11, u1, v1, light);
				emitSphereVertex(vc, entry, nx01, ny01, nz01, u1, v0, light);
			}
		}

		matrices.pop();
		super.render(state, matrices, vertexConsumers, light);
	}

	private static void emitSphereVertex(VertexConsumer vc, MatrixStack.Entry entry,
										 float nx, float ny, float nz, float u, float v, int light) {
		vc.vertex(entry, nx * VISUAL_RADIUS, ny * VISUAL_RADIUS, nz * VISUAL_RADIUS)
				.color(255, 255, 255, 255)
				.texture(u, v)
				.overlay(OverlayTexture.DEFAULT_UV)
				.light(light)
				.normal(entry, nx, ny, nz);
	}
}
