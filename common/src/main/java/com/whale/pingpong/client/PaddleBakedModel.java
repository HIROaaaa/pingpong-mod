package com.whale.pingpong.client;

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
 * 球拍的自定义烘焙模型：**用纯原版 {@link BakedQuad} 生成真正的 3D 几何体**（24 边形圆盘拍面 + 三明治结构 + 3 段 FL 喇叭柄）。
 *
 * <p>不依赖 Fabric Rendering API（{@code RendererAccess} / Indigo / Indium），在原版、Sodium（钠）及光影下均稳定保持真 3D 立体模型；
 * 所有面均采用无退化非共线凸四边形与精确单位法线，防止 Sodium / Iris 重新计算切线/法线时出现 2D 化或阴影异常。
 */
public final class PaddleBakedModel implements BakedModel {

	/** 模型像素转归一化方块空间（0~1） */
	private static final float PX = 1.0F / 16.0F;
	/** 拍面分段数：24 段圆润平滑椭圆形拍面（偶数，两两合并为 12 个无退化凸四边形扇叶） */
	private static final int SEGMENTS = 24;
	/** 拍面半宽/半高（模型像素，微微拉长呈标准水滴/椭圆专业拍面） */
	private static final float RADIUS_X = 5.25F;
	private static final float RADIUS_Y = 5.65F;
	/** 拍面中心（模型像素，居中于 x=8, z=8，y 偏上留出手柄空间） */
	private static final float CX = 8.0F;
	private static final float CY = 10.35F;
	private static final float CZ = 8.0F;
	/** 厚度（模型像素）：木质底板中芯（居中外露）、薄海绵内层、胶皮外层斜边 */
	private static final float CORE_HALF = 0.26F;
	private static final float RUBBER_INNER = 0.14F;
	private static final float RUBBER_OUTER = 0.08F;
	/** 外层胶皮收边比例（做出圆润胶皮边缘，让中间木色底板层次分明） */
	private static final float OUTER_SHRINK = 0.91F;

	/**
	 * 贴图 UV（0~16 语义，对应 32×32 四象限图集）：
	 * [0,0,8,8] 红/可染色胶皮 / [8,0,16,8] 黑胶皮 / [0,8,8,16] 木柄 / [8,8,16,16] 木侧
	 */
	private static final float[] UV_RED = {0.0F, 0.0F, 8.0F, 8.0F};
	private static final float[] UV_BLACK = {8.0F, 0.0F, 16.0F, 8.0F};
	private static final float[] UV_WOOD = {0.0F, 8.0F, 8.0F, 16.0F};
	private static final float[] UV_WOOD_SIDE = {8.0F, 8.0F, 16.0F, 16.0F};

	/** FL 喇叭柄主握区缩放锚点（模型像素），确保放大后手掌依然严丝合缝握在手柄上且拍面朝外上延展不插地 */
	private static final float SCALE_ANCHOR_X = 8.0F;
	private static final float SCALE_ANCHOR_Y = 2.8F;
	private static final float SCALE_ANCHOR_Z = 8.0F;

	private final BakedModel original;
	private final Sprite sprite;
	private final boolean tintableRubber;
	private final float modelScale;
	private volatile List<BakedQuad> cachedQuads;

	public PaddleBakedModel(BakedModel original) {
		this(original, true, 1.0F);
	}

	public PaddleBakedModel(BakedModel original, boolean tintableRubber) {
		this(original, tintableRubber, 1.0F);
	}

	public PaddleBakedModel(BakedModel original, boolean tintableRubber, float modelScale) {
		this.original = original;
		this.sprite = original.getParticleSprite();
		this.tintableRubber = tintableRubber;
		this.modelScale = modelScale > 0.01F ? modelScale : 1.0F;
	}

	@Override
	public List<BakedQuad> getQuads(BlockState state, Direction face, Random random) {
		// 物品与非方块面剔除渲染只读 face == null；其余方向返回空列表避免 7 倍重复绘制
		if (face != null) {
			return Collections.emptyList();
		}
		List<BakedQuad> quads = this.cachedQuads;
		if (quads == null) {
			quads = bakeQuads();
			this.cachedQuads = quads;
		}
		return quads;
	}

	private List<BakedQuad> bakeQuads() {
		List<BakedQuad> out = new ArrayList<>(256);
		buildBlade(out);
		buildHandle(out);
		return Collections.unmodifiableList(out);
	}

	/** 拍面：正 24 边形微椭圆底板，木芯+防撞护边+双面海绵胶皮（带斜边倒角）。 */
	private void buildBlade(List<BakedQuad> out) {
		float coreZ0 = CZ - CORE_HALF;
		float coreZ1 = CZ + CORE_HALF;
		float redInnerZ1 = coreZ1 + RUBBER_INNER;
		float redOuterZ1 = redInnerZ1 + RUBBER_OUTER;
		float blackInnerZ0 = coreZ0 - RUBBER_INNER;
		float blackOuterZ0 = blackInnerZ0 - RUBBER_OUTER;
		int frontTint = this.tintableRubber ? 0 : -1;

		float[] rx = new float[SEGMENTS + 1];
		float[] ry = new float[SEGMENTS + 1];
		float[] sx = new float[SEGMENTS + 1];
		float[] sy = new float[SEGMENTS + 1];
		for (int i = 0; i <= SEGMENTS; i++) {
			double a = Math.PI * 2.0 * (i % SEGMENTS) / SEGMENTS;
			float cos = (float) Math.cos(a);
			float sin = (float) Math.sin(a);
			rx[i] = CX + cos * RADIUS_X;
			ry[i] = CY + sin * RADIUS_Y;
			sx[i] = CX + cos * RADIUS_X * OUTER_SHRINK;
			sy[i] = CY + sin * RADIUS_Y * OUTER_SHRINK;
		}

		// 前后面：每两段合并为一个无退化四顶点凸多边形（O -> P0 -> P1 -> P2）
		for (int i = 0; i < SEGMENTS; i += 2) {
			emitDiscCap(out, rx[i], ry[i], rx[i + 1], ry[i + 1], rx[i + 2], ry[i + 2], coreZ1, true, UV_WOOD_SIDE, -1);
			emitDiscCap(out, rx[i], ry[i], rx[i + 1], ry[i + 1], rx[i + 2], ry[i + 2], coreZ0, false, UV_WOOD_SIDE, -1);

			emitDiscCap(out, rx[i], ry[i], rx[i + 1], ry[i + 1], rx[i + 2], ry[i + 2], redInnerZ1, true, UV_RED, frontTint);
			emitDiscCap(out, sx[i], sy[i], sx[i + 1], sy[i + 1], sx[i + 2], sy[i + 2], redOuterZ1, true, UV_RED, frontTint);

			emitDiscCap(out, rx[i], ry[i], rx[i + 1], ry[i + 1], rx[i + 2], ry[i + 2], blackInnerZ0, false, UV_BLACK, -1);
			emitDiscCap(out, sx[i], sy[i], sx[i + 1], sy[i + 1], sx[i + 2], sy[i + 2], blackOuterZ0, false, UV_BLACK, -1);
		}

		// 外缘环带与斜边倒角：逐段保持 24 段光滑圆弧
		for (int i = 0; i < SEGMENTS; i++) {
			float ax = rx[i];
			float ay = ry[i];
			float bx = rx[i + 1];
			float by = ry[i + 1];
			float axOut = sx[i];
			float ayOut = sy[i];
			float bxOut = sx[i + 1];
			float byOut = sy[i + 1];

			emitRimQuad(out, ax, ay, bx, by, ax, ay, bx, by, coreZ0, coreZ1, UV_WOOD_SIDE, -1);
			emitRimQuad(out, ax, ay, bx, by, ax, ay, bx, by, coreZ1, redInnerZ1, UV_RED, frontTint);
			emitRimQuad(out, ax, ay, bx, by, axOut, ayOut, bxOut, byOut, redInnerZ1, redOuterZ1, UV_RED, frontTint);
			emitRimQuad(out, ax, ay, bx, by, ax, ay, bx, by, blackInnerZ0, coreZ0, UV_BLACK, -1);
			emitRimQuad(out, axOut, ayOut, bxOut, byOut, ax, ay, bx, by, blackOuterZ0, blackInnerZ0, UV_BLACK, -1);
		}
	}

	private void emitDiscCap(List<BakedQuad> out,
							 float p0x, float p0y, float p1x, float p1y, float p2x, float p2y,
							 float z, boolean frontZ, float[] uv, int tintIndex) {
		if (frontZ) {
			emitQuad(out, uv, Direction.SOUTH,
					CX, CY, z,
					p0x, p0y, z,
					p1x, p1y, z,
					p2x, p2y, z, tintIndex);
		} else {
			emitQuad(out, uv, Direction.NORTH,
					CX, CY, z,
					p2x, p2y, z,
					p1x, p1y, z,
					p0x, p0y, z, tintIndex);
		}
	}

	private void emitRimQuad(List<BakedQuad> out,
							 float ax0, float ay0, float bx0, float by0,
							 float ax1, float ay1, float bx1, float by1,
							 float z0, float z1, float[] uv, int tintIndex) {
		float nx = (by0 - ay0 + by1 - ay1) * 0.5F;
		float ny = -(bx0 - ax0 + bx1 - ax1) * 0.5F;
		Direction edgeDir = Direction.getFacing(nx, ny, 0.0F);
		emitQuad(out, uv, edgeDir,
				ax0, ay0, z0,
				bx0, by0, z0,
				bx1, by1, z1,
				ax1, ay1, z1, tintIndex);
	}

	/** 纤薄收腰 FL 喇叭柄：颈部过渡 → 修长腰身 → 渐变喇叭掌托 → 尾标（z 向厚度与轻薄底板协调）。 */
	private void buildHandle(List<BakedQuad> out) {
		int accentTint = this.tintableRubber ? 0 : -1;
		// 拍肩颈部连接底板护片
		box(out, 6.60F, 4.45F, 7.52F, 9.40F, 5.55F, 8.48F, UV_WOOD_SIDE, -1);
		box(out, 6.85F, 4.65F, 7.46F, 9.15F, 5.38F, 8.54F, UV_RED, accentTint);
		// 收缩握柄上段（收腰曲线）
		taperedBox(out, 7.08F, 7.50F, 6.94F, 7.48F, 2.75F, 4.45F, UV_WOOD);
		// 握柄中段（微弧防滑主握区 + 中央拼花装饰条）
		taperedBox(out, 6.94F, 7.42F, 6.70F, 7.36F, 1.15F, 2.75F, UV_WOOD);
		box(out, 7.76F, 1.15F, 7.35F, 8.24F, 4.45F, 8.65F, UV_BLACK, -1);
		// 底部喇叭口掌托 + 彩色尾标
		taperedBox(out, 6.70F, 7.36F, 6.56F, 7.32F, 0.22F, 1.15F, UV_WOOD_SIDE);
		box(out, 6.72F, 0.0F, 7.38F, 9.28F, 0.22F, 8.62F, UV_RED, accentTint);
	}

	/** 对称锥台（围绕 CX=8, CZ=8 对称收放），用于塑造真实收腰喇叭柄。 */
	private void taperedBox(List<BakedQuad> out, float x0Bot, float z0Bot, float x0Top, float z0Top,
							float y0, float y1, float[] uv) {
		float x1Bot = 16.0F - x0Bot;
		float z1Bot = 16.0F - z0Bot;
		float x1Top = 16.0F - x0Top;
		float z1Top = 16.0F - z0Top;
		emitQuad(out, uv, Direction.UP, x0Top, y1, z0Top, x0Top, y1, z1Top, x1Top, y1, z1Top, x1Top, y1, z0Top, -1);
		emitQuad(out, uv, Direction.DOWN, x0Bot, y0, z0Bot, x1Bot, y0, z0Bot, x1Bot, y0, z1Bot, x0Bot, y0, z1Bot, -1);
		emitQuad(out, uv, Direction.NORTH, x0Bot, y0, z0Bot, x0Top, y1, z0Top, x1Top, y1, z0Top, x1Bot, y0, z0Bot, -1);
		emitQuad(out, uv, Direction.SOUTH, x0Bot, y0, z1Bot, x1Bot, y0, z1Bot, x1Top, y1, z1Top, x0Top, y1, z1Top, -1);
		emitQuad(out, uv, Direction.WEST, x0Bot, y0, z0Bot, x0Bot, y0, z1Bot, x0Top, y1, z1Top, x0Top, y1, z0Top, -1);
		emitQuad(out, uv, Direction.EAST, x1Bot, y0, z0Bot, x1Top, y1, z0Top, x1Top, y1, z1Top, x1Bot, y0, z1Bot, -1);
	}

	/** 标准长方体：6 个面 */
	private void box(List<BakedQuad> out, float x0, float y0, float z0,
					 float x1, float y1, float z1, float[] uv, int tintIndex) {
		emitQuad(out, uv, Direction.UP, x0, y1, z0, x0, y1, z1, x1, y1, z1, x1, y1, z0, tintIndex);
		emitQuad(out, uv, Direction.DOWN, x0, y0, z0, x1, y0, z0, x1, y0, z1, x0, y0, z1, tintIndex);
		emitQuad(out, uv, Direction.NORTH, x0, y0, z0, x0, y1, z0, x1, y1, z0, x1, y0, z0, tintIndex);
		emitQuad(out, uv, Direction.SOUTH, x0, y0, z1, x1, y0, z1, x1, y1, z1, x0, y1, z1, tintIndex);
		emitQuad(out, uv, Direction.WEST, x0, y0, z0, x0, y0, z1, x0, y1, z1, x0, y1, z0, tintIndex);
		emitQuad(out, uv, Direction.EAST, x1, y0, z0, x1, y1, z0, x1, y1, z1, x1, y0, z1, tintIndex);
	}

	/**
	 * 直接按原版 {@code VertexFormats.POSITION_COLOR_TEXTURE_LIGHT_NORMAL} 打包 32-int {@link BakedQuad}。
	 * 兼容 Vanilla / Sodium / Iris，完全不经过 Indigo MeshBuilder。
	 */
	private void emitQuad(List<BakedQuad> out, float[] uv, Direction dir,
						  float x0, float y0, float z0,
						  float x1, float y1, float z1,
						  float x2, float y2, float z2,
						  float x3, float y3, float z3,
						  int tintIndex) {
		float s = this.modelScale;
		if (Math.abs(s - 1.0F) > 1.0e-4F) {
			x0 = SCALE_ANCHOR_X + (x0 - SCALE_ANCHOR_X) * s;
			y0 = SCALE_ANCHOR_Y + (y0 - SCALE_ANCHOR_Y) * s;
			z0 = SCALE_ANCHOR_Z + (z0 - SCALE_ANCHOR_Z) * s;
			x1 = SCALE_ANCHOR_X + (x1 - SCALE_ANCHOR_X) * s;
			y1 = SCALE_ANCHOR_Y + (y1 - SCALE_ANCHOR_Y) * s;
			z1 = SCALE_ANCHOR_Z + (z1 - SCALE_ANCHOR_Z) * s;
			x2 = SCALE_ANCHOR_X + (x2 - SCALE_ANCHOR_X) * s;
			y2 = SCALE_ANCHOR_Y + (y2 - SCALE_ANCHOR_Y) * s;
			z2 = SCALE_ANCHOR_Z + (z2 - SCALE_ANCHOR_Z) * s;
			x3 = SCALE_ANCHOR_X + (x3 - SCALE_ANCHOR_X) * s;
			y3 = SCALE_ANCHOR_Y + (y3 - SCALE_ANCHOR_Y) * s;
			z3 = SCALE_ANCHOR_Z + (z3 - SCALE_ANCHOR_Z) * s;
		}
		float vx0 = x0 * PX;
		float vy0 = y0 * PX;
		float vz0 = z0 * PX;
		float vx1 = x1 * PX;
		float vy1 = y1 * PX;
		float vz1 = z1 * PX;
		float vx2 = x2 * PX;
		float vy2 = y2 * PX;
		float vz2 = z2 * PX;
		float vx3 = x3 * PX;
		float vy3 = y3 * PX;
		float vz3 = z3 * PX;

		// 计算精确单位面法线 (p1 - p0) × (p3 - p0)
		float ax = vx1 - vx0;
		float ay = vy1 - vy0;
		float az = vz1 - vz0;
		float bx = vx3 - vx0;
		float by = vy3 - vy0;
		float bz = vz3 - vz0;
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

		// 轻微内缩 UV 采样中心避免跨象限邻近像素渗色（1.20.2+ getFrameU/V 接收 0~1 归一化坐标）
		float u0 = sprite.getFrameU((uv[0] + 0.1F) / 16.0F);
		float v0 = sprite.getFrameV((uv[1] + 0.1F) / 16.0F);
		float u1 = sprite.getFrameU((uv[2] - 0.1F) / 16.0F);
		float v1 = sprite.getFrameV((uv[3] - 0.1F) / 16.0F);

		int[] data = new int[32];
		packVertex(data, 0, vx0, vy0, vz0, u0, v0, packedNormal);
		packVertex(data, 1, vx1, vy1, vz1, u1, v0, packedNormal);
		packVertex(data, 2, vx2, vy2, vz2, u1, v1, packedNormal);
		packVertex(data, 3, vx3, vy3, vz3, u0, v1, packedNormal);

		out.add(new BakedQuad(data, tintIndex, dir, sprite, true));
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
		return sprite;
	}

	@Override
	public ModelTransformation getTransformation() {
		return original.getTransformation();
	}

	@Override
	public ModelOverrideList getOverrides() {
		return original.getOverrides();
	}
}
