package com.whale.ballsports.sport.badminton.physics;

import com.whale.ballsports.core.registry.ModBlocks;
import com.whale.ballsports.sport.badminton.block.BadmintonCourtBlock;
import net.minecraft.block.BlockState;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;

import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 羽毛球场地几何识别、界内白线判定、辅助击球瞄准与发球站位坐标系工具。
 *
 * <p>标准场地尺寸：13 宽 × 25 长（halfAcross = 6.5 格，单打有效半宽 5.5 格；halfAlong = 12.5 格）；
 * 中线球网高 1.80 格，压到白线（含球体半径与 0.18 格边线容差）一律算有效界内。</p>
 */
public final class BadmintonCourtGeometry {

	public static final double COURT_HALF_ALONG = BadmintonCourtBlock.LENGTH * 0.5;   // 12.5
	public static final double COURT_HALF_ACROSS_DOUBLES = BadmintonCourtBlock.WIDTH * 0.5; // 6.5
	public static final double COURT_HALF_ACROSS_SINGLES = COURT_HALF_ACROSS_DOUBLES - 1.0; // 5.5
	public static final double NET_HEIGHT = BadmintonCourtBlock.NET_HEIGHT; // 1.80
	public static final double FRONT_SERVICE_LINE_U = 3.0;

	public static final class CourtSpec {
		public final BlockPos anchor;
		public final Vec3d center;
		public final boolean alongX;
		public final double halfAlong;
		public final double halfAcrossDoubles;
		public final double halfAcrossSingles;
		public final double floorY;
		public final double netHeight;

		public CourtSpec(BlockPos anchor, Vec3d center, boolean alongX) {
			this.anchor = anchor;
			this.center = center;
			this.alongX = alongX;
			this.halfAlong = COURT_HALF_ALONG;
			this.halfAcrossDoubles = COURT_HALF_ACROSS_DOUBLES;
			this.halfAcrossSingles = COURT_HALF_ACROSS_SINGLES;
			this.floorY = center.y;
			this.netHeight = NET_HEIGHT;
		}

		public Vec3d uAxis() {
			return this.alongX ? new Vec3d(1.0, 0.0, 0.0) : new Vec3d(0.0, 0.0, 1.0);
		}

		public Vec3d wAxis() {
			return this.alongX ? new Vec3d(0.0, 0.0, 1.0) : new Vec3d(1.0, 0.0, 0.0);
		}

		public double halfAcross(boolean doubles) {
			return doubles ? this.halfAcrossDoubles : this.halfAcrossSingles;
		}

		/** 判定落点是否在该羽毛球场界内（计入球体半径 + 白线压线容差）。 */
		public boolean isInBounds(Vec3d pos, boolean doubles, double whiteLineTolerance) {
			if (pos == null) {
				return false;
			}
			Vec3d rel = pos.subtract(this.center);
			double u = Math.abs(rel.dotProduct(uAxis()));
			double w = Math.abs(rel.dotProduct(wAxis()));
			double maxW = halfAcross(doubles) + Math.max(0.0, whiteLineTolerance);
			double maxU = this.halfAlong + Math.max(0.0, whiteLineTolerance);
			return u <= maxU && w <= maxW;
		}

		public int sideSignOf(Vec3d pos) {
			if (pos == null) {
				return 0;
			}
			double u = pos.subtract(this.center).dotProduct(uAxis());
			return u >= 0.0 ? 1 : -1;
		}

		public boolean containsBlock(BlockPos pos) {
			if (this.anchor == null || pos == null) {
				return false;
			}
			if (pos.getY() < this.anchor.getY() || pos.getY() > this.anchor.getY() + 2) {
				return false;
			}
			BlockPos origin = BadmintonCourtBlock.originFromCenter(this.anchor, this.alongX);
			int lenX = this.alongX ? BadmintonCourtBlock.LENGTH : BadmintonCourtBlock.WIDTH;
			int lenZ = this.alongX ? BadmintonCourtBlock.WIDTH : BadmintonCourtBlock.LENGTH;
			return pos.getX() >= origin.getX() && pos.getX() < origin.getX() + lenX
					&& pos.getZ() >= origin.getZ() && pos.getZ() < origin.getZ() + lenZ;
		}
	}

	public static final class SolvedShot {
		public final Vec3d velocity;
		public final boolean smash;
		public final boolean jumpSmash;

		public SolvedShot(Vec3d velocity, boolean smash, boolean jumpSmash) {
			this.velocity = velocity;
			this.smash = smash;
			this.jumpSmash = jumpSmash;
		}
	}

	private static final Map<World, ConcurrentHashMap<BlockPos, CourtSpec>> COURTS =
			Collections.synchronizedMap(new WeakHashMap<World, ConcurrentHashMap<BlockPos, CourtSpec>>());

	private BadmintonCourtGeometry() {
	}

	public static void registerCourt(World world, CourtSpec spec) {
		if (world == null || spec == null || spec.anchor == null) {
			return;
		}
		COURTS.computeIfAbsent(world, w -> new ConcurrentHashMap<BlockPos, CourtSpec>())
				.put(spec.anchor.toImmutable(), spec);
	}

	public static void unregisterCourt(World world, BlockPos anchor) {
		if (world == null || anchor == null) {
			return;
		}
		ConcurrentHashMap<BlockPos, CourtSpec> map = COURTS.get(world);
		if (map != null) {
			map.remove(anchor);
		}
	}

	public static void clearClientCourts() {
		synchronized (COURTS) {
			COURTS.entrySet().removeIf(e -> e.getKey() != null && e.getKey().isClient);
		}
	}

	/** 寻找距离指定位置最近的羽毛球场规格（先查缓存，未命中的话按附近核心/地面方块自愈发现）。 */
	public static CourtSpec findCourtSpec(World world, Vec3d pos) {
		if (world == null || pos == null) {
			return null;
		}
		ConcurrentHashMap<BlockPos, CourtSpec> map = COURTS.get(world);
		CourtSpec best = null;
		double bestDist = 48.0 * 48.0;
		if (map != null && !map.isEmpty()) {
			for (CourtSpec spec : map.values()) {
				double d = spec.center.squaredDistanceTo(pos);
				if (d < bestDist) {
					bestDist = d;
					best = spec;
				}
			}
			if (best != null) {
				return best;
			}
		}

		BlockPos centerBlock = BlockPos.ofFloored(pos);
		for (int dx = -16; dx <= 16; dx++) {
			for (int dz = -16; dz <= 16; dz++) {
				for (int dy = -4; dy <= 2; dy++) {
					BlockPos p = centerBlock.add(dx, dy, dz);
					if (!world.isChunkLoaded(p)) {
						continue;
					}
					BlockState st = world.getBlockState(p);
					if (st.isOf(ModBlocks.BADMINTON_CORE)) {
						boolean alongX = st.get(BadmintonCourtBlock.ALONG_X);
						CourtSpec discovered = BadmintonCourtBlock.createSpec(p, alongX);
						registerCourt(world, discovered);
						double d = discovered.center.squaredDistanceTo(pos);
						if (d < bestDist) {
							bestDist = d;
							best = discovered;
						}
					}
				}
			}
		}
		return best;
	}

	public static BlockPos findCourtAnchor(World world, Vec3d pos) {
		CourtSpec spec = findCourtSpec(world, pos);
		return spec != null ? spec.anchor : null;
	}

	/**
	 * 根据玩家朝向、球场、档位/蓄力力度、左右键与是否起跳，物理求解精准的羽毛球出球速度矢量。
	 *
	 * @param rightButton true=网前小球/轻吊/挑后场；false=高远/平抽/扣杀/跳杀
	 */
	public static SolvedShot solvePlayerShot(World world, Vec3d hitOrigin, Vec3d playerPos, Vec3d lookDir,
											 double power, boolean rightButton, boolean airborne,
											 boolean assistEnabled, boolean smashBuff, double staminaSpeedMul) {
		double p = MathHelper.clamp(power, 0.12, 1.0);
		CourtSpec court = findCourtSpec(world, hitOrigin);
		boolean jumpSmash = !rightButton && airborne && (p >= 0.55 || smashBuff);
		boolean standingSmash = !rightButton && !jumpSmash && (p >= 0.88 || smashBuff);
		boolean isSmash = jumpSmash || standingSmash;

		Vec3d flatLook = new Vec3d(lookDir.x, 0.0, lookDir.z);
		if (flatLook.lengthSquared() < 1.0e-6) {
			flatLook = new Vec3d(0.0, 0.0, 1.0);
		} else {
			flatLook = flatLook.normalize();
		}

		if (court == null || !assistEnabled) {
			// 无场地或手动模式下严格尊重玩家自身准星仰角并施加合适初速
			double spd = (0.48 + 2.15 * p) * staminaSpeedMul * (jumpSmash ? 1.12 : 1.0);
			Vec3d dir = lookDir.lengthSquared() > 1.0e-6 ? lookDir.normalize() : flatLook;
			return new SolvedShot(dir.multiply(spd), isSmash, jumpSmash);
		}

		Vec3d uAxis = court.uAxis();
		int playerSide = court.sideSignOf(playerPos);
		if (playerSide == 0) {
			playerSide = flatLook.dotProduct(uAxis) >= 0.0 ? -1 : 1;
		}
		Vec3d oppDir = uAxis.multiply(-playerSide);
		// 确保水平方向指向对侧半场
		if (flatLook.dotProduct(oppDir) < 0.15) {
			flatLook = oppDir;
		}
		Vec3d flatCross = new Vec3d(flatLook.x, 0.0, flatLook.z).normalize();

		double hitRelU = hitOrigin.subtract(court.center).dotProduct(oppDir); // 负=在己方半场
		double distToNet = Math.max(0.6, -hitRelU);
		double netTopY = court.floorY + court.netHeight;

		// 决定期望落地深度 (u > 0 在对方半场, 12.5 为底线)
		double targetU;
		double degMin;
		double degMax;
		double baseSpeed;
		if (rightButton) {
			if (p < 0.42) {
				// 网前搓/放/轻吊：刚过网急坠
				targetU = MathHelper.lerp(p / 0.42, 1.8, 4.2);
				degMin = 8.0;
				degMax = 46.0;
				baseSpeed = MathHelper.lerp(p / 0.42, 0.46, 0.96);
			} else if (p < 0.72) {
				// 软吊/推中前场
				double t = (p - 0.42) / 0.30;
				targetU = MathHelper.lerp(t, 4.2, 7.6);
				degMin = 10.0;
				degMax = 44.0;
				baseSpeed = MathHelper.lerp(t, 0.92, 1.38);
			} else {
				// 防守挑高球到对方后场
				double t = (p - 0.72) / 0.28;
				targetU = MathHelper.lerp(t, 8.8, 11.4);
				degMin = 30.0;
				degMax = 62.0;
				baseSpeed = MathHelper.lerp(t, 1.70, 2.22);
			}
		} else if (isSmash) {
			// 扣杀 / 跳杀：高初速压低弧线急坠猛攻中后场
			targetU = MathHelper.lerp(p, 5.8, 11.1);
			degMin = jumpSmash ? -16.0 : -10.0;
			degMax = 24.0;
			baseSpeed = (jumpSmash ? 2.65 : 2.38) * MathHelper.lerp(p, 0.85, 1.06);
		} else if (p < 0.56) {
			// 档位 1~4 轻点或平抽
			double t = MathHelper.clamp((p - 0.15) / 0.41, 0.0, 1.0);
			targetU = MathHelper.lerp(t, 2.8, 9.8);
			degMin = 6.0;
			degMax = 44.0;
			baseSpeed = MathHelper.lerp(t, 0.60, 1.75);
		} else {
			// 档位 5~7 高远球 / 进攻平高
			double t = MathHelper.clamp((p - 0.56) / 0.44, 0.0, 1.0);
			targetU = MathHelper.lerp(t, 8.8, 11.7);
			degMin = 24.0;
			degMax = 56.0;
			baseSpeed = MathHelper.lerp(t, 1.85, 2.42);
		}

		// 若体力惩罚生效则缩放初速，同样经弹道求解器避免打不过网但保留落点变浅的软惩罚感受
		double targetSpeed = baseSpeed * staminaSpeedMul;
		Vec3d bestVel = null;
		double bestErr = Double.MAX_VALUE;
		double minNetClear = isSmash ? 0.08 : 0.16;

		double[] speedFactors = {1.0, 0.92, 1.08, 0.84, 1.16, 0.72, 1.24, 0.60};
		for (double factor : speedFactors) {
			double spd = MathHelper.clamp(targetSpeed * factor, 0.38, 2.95);
			for (double deg = degMin; deg <= degMax; deg += 1.0) {
				double rad = Math.toRadians(deg);
				Vec3d cand = new Vec3d(
						flatCross.x * Math.cos(rad) * spd,
						Math.sin(rad) * spd,
						flatCross.z * Math.cos(rad) * spd);
				Vec3d land = simulateLanding(hitOrigin, cand, court, oppDir, netTopY, minNetClear, isSmash);
				if (land == null) {
					continue;
				}
				double landU = land.x;
				double landW = Math.abs(land.y);
				if (landU < 0.8 || landU > court.halfAlong - 0.35 || landW > court.halfAcrossDoubles - 0.35) {
					continue;
				}
				double err = Math.abs(landU - targetU);
				if (err < bestErr) {
					bestErr = err;
					bestVel = cand;
				}
			}
			if (bestVel != null && bestErr < 1.2) {
				break;
			}
		}

		if (bestVel == null) {
			double fallbackDeg = rightButton ? 28.0 : (distToNet < 3.5 ? 24.0 : 38.0);
			double rad = Math.toRadians(fallbackDeg);
			double spd = MathHelper.clamp(targetSpeed, 0.55, 2.25);
			bestVel = new Vec3d(
					flatCross.x * Math.cos(rad) * spd,
					Math.sin(rad) * spd,
					flatCross.z * Math.cos(rad) * spd);
		}
		return new SolvedShot(bestVel, isSmash, jumpSmash);
	}

	/** 3D 弹道仿真并返回 (landU, landW, flightTicks)；若不过网或穿地返回 null。 */
	public static Vec3d simulateLanding(Vec3d startPos, Vec3d startVel, CourtSpec court, Vec3d oppDir,
										double netTopY, double minNetClearance, boolean smashPhase) {
		Vec3d wAxis = court.wAxis();
		Vec3d p = startPos;
		Vec3d v = startVel;
		boolean crossedNet = p.subtract(court.center).dotProduct(oppDir) > 0.15;
		for (int t = 0; t < 160; t++) {
			Vec3d prev = p;
			v = BadmintonPhysics.stepVelocity(v, smashPhase && t < 8);
			p = p.add(v);
			double prevU = prev.subtract(court.center).dotProduct(oppDir);
			double curU = p.subtract(court.center).dotProduct(oppDir);
			if (!crossedNet && curU >= -0.10) {
				double denom = curU - prevU;
				double frac = Math.abs(denom) > 1.0e-6 ? MathHelper.clamp(-prevU / denom, 0.0, 1.0) : 1.0;
				double yAtNet = MathHelper.lerp(frac, prev.y, p.y);
				if (yAtNet <= netTopY + minNetClearance) {
					return null;
				}
				if (curU >= 0.10) {
					crossedNet = true;
				}
			}
			if (p.y <= court.floorY + 0.04 && v.y < 0.0) {
				double denomY = prev.y - p.y;
				double frac = Math.abs(denomY) > 1.0e-6 ? MathHelper.clamp((prev.y - court.floorY) / denomY, 0.0, 1.0) : 1.0;
				Vec3d hitPos = prev.lerp(p, frac);
				double landU = hitPos.subtract(court.center).dotProduct(oppDir);
				double landW = hitPos.subtract(court.center).dotProduct(wAxis);
				return new Vec3d(landU, landW, t + 1);
			}
			if (p.y < court.floorY - 2.0) {
				return null;
			}
		}
		return null;
	}
}
