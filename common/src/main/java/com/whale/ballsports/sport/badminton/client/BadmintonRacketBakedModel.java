package com.whale.ballsports.sport.badminton.client;

import net.minecraft.block.BlockState;
import net.minecraft.client.render.model.BakedModel;
import net.minecraft.client.render.model.BakedQuad;
import net.minecraft.client.render.model.json.ModelOverrideList;
import net.minecraft.client.render.model.json.ModelTransformation;
import net.minecraft.client.texture.Sprite;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.random.Random;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 羽毛球拍的自定义 3D 烘焙模型（纯原版 32-int {@link BakedQuad}，兼容光影与 Sodium/Embeddium）：
 * - 手柄 + 锥套 + 细中杆 + T 形三通；
 * - 20 段等距椭圆形镂空拍框（支持自定义染色）+ 横纵交织细拍网线细节。
 */
public final class BadmintonRacketBakedModel implements BakedModel {

	private static final float PX = 1.0F / 16.0F;
	private static final int SEGMENTS = 24;
	private static final float CX = 8.0F;
	private static final float CY = 22.8F;
	private static final float CZ = 8.0F;
	private static final float OUTER_RX = 5.40F;
	private static final float OUTER_RY = 6.80F;
	private static final float INNER_RX = 4.70F;
	private static final float INNER_RY = 6.10F;
	private static final float RIM_HALF_Z = 0.30F;

	/**
	 * 贴图 UV（32×32 四象限布局，复用干净单色与纹理象限）：
	 * [0,0,8,8] 可染色拍框/手胶；[8,0,16,8] 黑色碳素中杆/锥套；[0,8,8,16] 木底手柄/装饰；[8,8,16,16] 白色拍线
	 */
	private static final float[] UV_FRAME = {0.0F, 0.0F, 8.0F, 8.0F};
	private static final float[] UV_CARBON = {8.0F, 0.0F, 16.0F, 8.0F};
	private static final float[] UV_GRIP = {0.0F, 8.0F, 8.0F, 16.0F};
	private static final float[] UV_STRING = {8.0F, 8.0F, 16.0F, 16.0F};

	private final BakedModel original;
	private final Sprite sprite;
	private final boolean tintable;
	private volatile List<BakedQuad> cachedQuads;

	public BadmintonRacketBakedModel(BakedModel original, boolean tintable) {
		this.original = original;
		this.sprite = original.getParticleSprite();
		this.tintable = tintable;
	}

	@Override
	public List<BakedQuad> getQuads(BlockState state, Direction face, Random random) {
		if (face != null) {
			return Collections.emptyList();
		}
		List<BakedQuad> quads = this.cachedQuads;
		if (quads == null) {
			quads = buildAll();
			this.cachedQuads = quads;
		}
		return quads;
	}

	private List<BakedQuad> buildAll() {
		List<BakedQuad> out = new ArrayList<BakedQuad>(220);
		int tint = this.tintable ? 0 : -1;
		buildHandleAndShaft(out, tint);
		buildOvalRim(out, tint);
		buildStringNet(out);
		return Collections.unmodifiableList(out);
	}

	private void buildHandleAndShaft(List<BakedQuad> out, int tint) {
		// 底端尾盖与加长防滑手胶握把（握持中心落在 y ≈ 2.6 像素）
		box(out, 7.05F, 0.0F, 7.18F, 8.95F, 0.42F, 8.82F, UV_CARBON, -1);
		box(out, 7.18F, 0.42F, 7.28F, 8.82F, 5.40F, 8.72F, UV_GRIP, -1);
		box(out, 7.14F, 0.85F, 7.24F, 8.86F, 5.15F, 8.76F, UV_FRAME, tint);
		// 前套锥体（握把 -> 细中杆过渡）
		box(out, 7.38F, 5.40F, 7.45F, 8.62F, 6.60F, 8.55F, UV_CARBON, -1);
		// 修长纤细碳素中杆
		box(out, 7.74F, 6.60F, 7.74F, 8.26F, 15.70F, 8.26F, UV_CARBON, -1);
		// T 形三通接头
		box(out, 7.36F, 15.50F, 7.66F, 8.64F, 16.30F, 8.34F, UV_FRAME, tint);
	}

	private void buildOvalRim(List<BakedQuad> out, int tint) {
		double step = (Math.PI * 2.0) / SEGMENTS;
		float zFront = CZ + RIM_HALF_Z;
		float zBack = CZ - RIM_HALF_Z;

		for (int i = 0; i < SEGMENTS; i++) {
			double a0 = i * step;
			double a1 = (i + 1) * step;
			float c0 = (float) Math.cos(a0);
			float s0 = (float) Math.sin(a0);
			float c1 = (float) Math.cos(a1);
			float s1 = (float) Math.sin(a1);

			float ox0 = CX + OUTER_RX * c0;
			float oy0 = CY + OUTER_RY * s0;
			float ox1 = CX + OUTER_RX * c1;
			float oy1 = CY + OUTER_RY * s1;

			float ix0 = CX + INNER_RX * c0;
			float iy0 = CY + INNER_RY * s0;
			float ix1 = CX + INNER_RX * c1;
			float iy1 = CY + INNER_RY * s1;

			// 正反框面
			emitQuad(out, UV_FRAME, Direction.SOUTH,
					ix0, iy0, zFront, ox0, oy0, zFront, ox1, oy1, zFront, ix1, iy1, zFront, tint);
			emitQuad(out, UV_FRAME, Direction.NORTH,
					ix0, iy0, zBack, ix1, iy1, zBack, ox1, oy1, zBack, ox0, oy0, zBack, tint);

			// 外环侧壁与内环侧壁
			float nxOut = (s0 + s1) * 0.5F;
			float nyOut = -(c0 + c1) * 0.5F;
			Direction outDir = Direction.getFacing(nxOut, nyOut, 0.0F);
			emitQuad(out, UV_FRAME, outDir,
					ox0, oy0, zBack, ox0, oy0, zFront, ox1, oy1, zFront, ox1, oy1, zBack, tint);

			Direction inDir = outDir.getOpposite();
			emitQuad(out, UV_CARBON, inDir,
					ix0, iy0, zFront, ix0, iy0, zBack, ix1, iy1, zBack, ix1, iy1, zFront, -1);
		}
	}

	private void buildStringNet(List<BakedQuad> out) {
		float z0 = CZ - 0.055F;
		float z1 = CZ + 0.055F;
		float wire = 0.065F;

		// 竖向拍网线（9 根）
		for (int i = -4; i <= 4; i++) {
			float x = CX + i * 0.96F;
			float norm = (x - CX) / INNER_RX;
			if (Math.abs(norm) >= 0.98F) {
				continue;
			}
			float halfSpanY = INNER_RY * (float) Math.sqrt(1.0F - norm * norm);
			float y0 = CY - halfSpanY;
			float y1 = CY + halfSpanY;
			emitQuad(out, UV_STRING, Direction.SOUTH,
					x - wire, y0, z1, x + wire, y0, z1, x + wire, y1, z1, x - wire, y1, z1, -1);
			emitQuad(out, UV_STRING, Direction.NORTH,
					x - wire, y0, z0, x - wire, y1, z0, x + wire, y1, z0, x + wire, y0, z0, -1);
		}

		// 横向拍网线（11 根）
		for (int j = -5; j <= 5; j++) {
			float y = CY + j * 1.00F;
			float norm = (y - CY) / INNER_RY;
			if (Math.abs(norm) >= 0.98F) {
				continue;
			}
			float halfSpanX = INNER_RX * (float) Math.sqrt(1.0F - norm * norm);
			float x0 = CX - halfSpanX;
			float x1 = CX + halfSpanX;
			emitQuad(out, UV_STRING, Direction.SOUTH,
					x0, y - wire, z1, x1, y - wire, z1, x1, y + wire, z1, x0, y + wire, z1, -1);
			emitQuad(out, UV_STRING, Direction.NORTH,
					x0, y - wire, z0, x0, y + wire, z0, x1, y + wire, z0, x1, y - wire, z0, -1);
		}
	}

	private void box(List<BakedQuad> out, float x0, float y0, float z0,
					 float x1, float y1, float z1, float[] uv, int tintIndex) {
		emitQuad(out, uv, Direction.UP, x0, y1, z0, x0, y1, z1, x1, y1, z1, x1, y1, z0, tintIndex);
		emitQuad(out, uv, Direction.DOWN, x0, y0, z0, x1, y0, z0, x1, y0, z1, x0, y0, z1, tintIndex);
		emitQuad(out, uv, Direction.NORTH, x0, y0, z0, x0, y1, z0, x1, y1, z0, x1, y0, z0, tintIndex);
		emitQuad(out, uv, Direction.SOUTH, x0, y0, z1, x1, y0, z1, x1, y1, z1, x0, y1, z1, tintIndex);
		emitQuad(out, uv, Direction.WEST, x0, y0, z0, x0, y0, z1, x0, y1, z1, x0, y1, z0, tintIndex);
		emitQuad(out, uv, Direction.EAST, x1, y0, z0, x1, y1, z0, x1, y1, z1, x1, y0, z1, tintIndex);
	}

	private void emitQuad(List<BakedQuad> out, float[] uv, Direction dir,
						  float x0, float y0, float z0,
						  float x1, float y1, float z1,
						  float x2, float y2, float z2,
						  float x3, float y3, float z3,
						  int tintIndex) {
		float vx0 = x0 * PX, vy0 = y0 * PX, vz0 = z0 * PX;
		float vx1 = x1 * PX, vy1 = y1 * PX, vz1 = z1 * PX;
		float vx2 = x2 * PX, vy2 = y2 * PX, vz2 = z2 * PX;
		float vx3 = x3 * PX, vy3 = y3 * PX, vz3 = z3 * PX;

		float ax = vx1 - vx0, ay = vy1 - vy0, az = vz1 - vz0;
		float bx = vx3 - vx0, by = vy3 - vy0, bz = vz3 - vz0;
		float nx = ay * bz - az * by;
		float ny = az * bx - ax * bz;
		float nz = ax * by - ay * bx;
		float len = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
		int packedNormal = 0;
		if (len > 1.0e-6F) {
			nx /= len;
			ny /= len;
			nz /= len;
			int nbx = ((byte) Math.round(nx * 127.0F)) & 0xFF;
			int nby = ((byte) Math.round(ny * 127.0F)) & 0xFF;
			int nbz = ((byte) Math.round(nz * 127.0F)) & 0xFF;
			packedNormal = nbx | (nby << 8) | (nbz << 16);
		}

		float u0 = this.sprite.getFrameU((uv[0] + 0.1F) / 16.0F);
		float v0 = this.sprite.getFrameV((uv[1] + 0.1F) / 16.0F);
		float u1 = this.sprite.getFrameU((uv[2] - 0.1F) / 16.0F);
		float v1 = this.sprite.getFrameV((uv[3] - 0.1F) / 16.0F);

		int[] data = new int[32];
		packVertex(data, 0, vx0, vy0, vz0, u0, v0, packedNormal);
		packVertex(data, 1, vx1, vy1, vz1, u1, v0, packedNormal);
		packVertex(data, 2, vx2, vy2, vz2, u1, v1, packedNormal);
		packVertex(data, 3, vx3, vy3, vz3, u0, v1, packedNormal);

		out.add(new BakedQuad(data, tintIndex, dir, this.sprite, true));
	}

	private static void packVertex(int[] data, int vertexIndex,
								   float x, float y, float z, float u, float v, int packedNormal) {
		int base = vertexIndex * 8;
		data[base] = Float.floatToRawIntBits(x);
		data[base + 1] = Float.floatToRawIntBits(y);
		data[base + 2] = Float.floatToRawIntBits(z);
		data[base + 3] = -1;
		data[base + 4] = Float.floatToRawIntBits(u);
		data[base + 5] = Float.floatToRawIntBits(v);
		data[base + 6] = 0;
		data[base + 7] = packedNormal;
	}

	@Override
	public boolean useAmbientOcclusion() {
		return false;
	}

	@Override
	public boolean hasDepth() {
		return true;
	}

	@Override
	public boolean isSideLit() {
		return true;
	}

	@Override
	public boolean isBuiltin() {
		return false;
	}

	@Override
	public Sprite getParticleSprite() {
		return this.sprite;
	}

	@Override
	public ModelTransformation getTransformation() {
		return this.original.getTransformation();
	}

	@Override
	public ModelOverrideList getOverrides() {
		return this.original.getOverrides();
	}
}
