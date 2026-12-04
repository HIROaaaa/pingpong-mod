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
	public static final double FRONT_SERVICE_LINE_U = 3.5;
	public static final double DOUBLES_LONG_SERVICE_LINE_U = 11.0;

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

		/** 从指定半场（{@code sideSign} 为 -1 或 +1）面向球网时的右手侧单位向量。 */
		public Vec3d serviceRightAxis(int sideSign) {
			int s = sideSign >= 0 ? 1 : -1;
			Vec3d oppDir = uAxis().multiply(-s);
			return oppDir.crossProduct(new Vec3d(0.0, 1.0, 0.0)).normalize();
		}

		public double halfAcross(boolean doubles) {
			return doubles ? this.halfAcrossDoubles : this.halfAcrossSingles;
		}

		public double getEffectiveHalfAcross(com.whale.ballsports.core.match.ScoreboardBlockEntity board) {
			boolean doubles = board != null && board.isEffectiveBadmintonDoubles();
			return halfAcross(doubles);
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

	public static final class ServeJudgment {
		public final boolean inBounds;
		public final String reasonKey;

		public ServeJudgment(boolean inBounds, String reasonKey) {
			this.inBounds = inBounds;
			this.reasonKey = reasonKey;
		}
	}

	/**
	 * 羽毛球发球专项判界（严格对应世界空间斜对角与单双打前后发球线）：
	 * - 前发球线 {@link #FRONT_SERVICE_LINE_U}（3.5 格）：未过线判短球违例；
	 * - 双打后发球线 {@link #DOUBLES_LONG_SERVICE_LINE_U}（11.0 格） / 单打底线 {@code halfAlong}（12.5 格）：越线判长球/出界；
	 * - 横向边线：单打 5.5 格 / 双打 6.5 格；
	 * - 斜对角发球区（以对方半场 {@code serviceRightAxis(-serverSide)} 区分，压中线容差内有效）。
	 */
	public static ServeJudgment judgeServeLanding(CourtSpec court, Vec3d landPos, int serverSide,
												  boolean expectRightBox, boolean doubles, double whiteLineTolerance) {
		if (court == null || landPos == null || serverSide == 0) {
			return new ServeJudgment(false, "badminton_out");
		}
		int s = serverSide >= 0 ? 1 : -1;
		int landSide = court.sideSignOf(landPos);
		if (landSide != -s) {
			return new ServeJudgment(false, "badminton_out");
		}
		double tol = Math.max(0.0, whiteLineTolerance);
		Vec3d rel = landPos.subtract(court.center);
		double oppU = rel.dotProduct(court.uAxis()) * (-s);
		double absW = Math.abs(rel.dotProduct(court.wAxis()));
		double minU = FRONT_SERVICE_LINE_U - tol;
		double maxU = (doubles ? DOUBLES_LONG_SERVICE_LINE_U : court.halfAlong) + tol;
		double maxW = court.halfAcross(doubles) + tol;

		if (oppU < minU) {
			return new ServeJudgment(false, "badminton_serve_short");
		}
		if (absW > maxW) {
			return new ServeJudgment(false, "badminton_out");
		}
		if (oppU > maxU) {
			return new ServeJudgment(false, doubles ? "badminton_serve_long" : "badminton_out");
		}
		double landOppRight = rel.dotProduct(court.serviceRightAxis(-s));
		boolean inDiagBox = expectRightBox ? (landOppRight >= -tol) : (landOppRight <= tol);
		if (!inDiagBox) {
			return new ServeJudgment(false, "badminton_serve_wrong_court");
		}
		return new ServeJudgment(true, "badminton_in");
	}

	/** 计算女仆发球站位点（严格站于左/右发球区内，禁止站死在中线上）。 */
	public static Vec3d computeMaidServeSpot(CourtSpec court, int sideSign, boolean rightBox, boolean doubles) {
		if (court == null) {
			return Vec3d.ZERO;
		}
		int s = sideSign >= 0 ? 1 : -1;
		Vec3d maidAxis = court.uAxis().multiply(s);
		Vec3d rightAxis = court.serviceRightAxis(s);
		double serveU = doubles ? 4.85 : 5.25;
		double serveW = (rightBox ? 1.0 : -1.0) * (doubles ? 2.35 : 2.50);
		Vec3d p = court.center.add(maidAxis.multiply(serveU)).add(rightAxis.multiply(serveW));
		return new Vec3d(p.x, court.floorY, p.z);
	}

	/** 计算女仆发球斜对角目标落点（严格指向对角发球区且避开前/后发球线危险边缘）。 */
	public static Vec3d computeMaidServeTarget(CourtSpec court, int serverSide, boolean rightBox,
											   boolean doubles, boolean highServe,
											   double randDepth, double randLateral) {
		if (court == null) {
			return Vec3d.ZERO;
		}
		int s = serverSide >= 0 ? 1 : -1;
		Vec3d oppDir = court.uAxis().multiply(-s);
		Vec3d oppRight = court.serviceRightAxis(-s);
		double depthFrac = MathHelper.clamp(randDepth, 0.0, 1.0);
		double latFrac = MathHelper.clamp(randLateral, 0.0, 1.0);
		double targetU;
		if (highServe) {
			double minDepth = doubles ? 8.35 : 9.60;
			double maxDepth = doubles ? (DOUBLES_LONG_SERVICE_LINE_U - 1.25) : (court.halfAlong - 1.35);
			targetU = MathHelper.lerp(depthFrac, minDepth, maxDepth);
		} else {
			targetU = MathHelper.lerp(depthFrac, FRONT_SERVICE_LINE_U + 0.95, FRONT_SERVICE_LINE_U + 2.25);
		}
		double minLat = 1.05;
		double maxLat = Math.max(minLat + 0.5, court.halfAcross(doubles) - 1.10);
		double targetOppRight = (rightBox ? 1.0 : -1.0) * MathHelper.lerp(latFrac, minLat, maxLat);
		Vec3d p = court.center.add(oppDir.multiply(targetU)).add(oppRight.multiply(targetOppRight));
		return new Vec3d(p.x, court.floorY, p.z);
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
		for (int dx = -18; dx <= 18; dx++) {
			for (int dz = -18; dz <= 18; dz++) {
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
	 * 玩家羽毛球出球弹道求解：
	 * - 左键（平抽 / 高远 / 跳杀）：按玩家实时 3D 视线方向（Yaw + Pitch）出球；
	 * - 右键（低手兜捞 / 放网 / 防守挑高）：水平方向严格按视角 Yaw 计算（绝不因低头导致 XZ 退化），
	 *   并强制采用 +30°~+68° 正向上仰角由下往上起球，彻底杜绝救球时朝地板砸球。
	 */
	public static SolvedShot solvePlayerShot(World world, Vec3d hitOrigin, Vec3d playerPos, Vec3d lookDir,
											 float playerYaw, float playerPitch,
											 double power, boolean rightButton, boolean airborne,
											 boolean assistEnabled, boolean smashBuff, double staminaSpeedMul) {
		double p = MathHelper.clamp(power, 0.12, 1.0);
		boolean jumpSmash = !rightButton && airborne && (p >= 0.55 || smashBuff);
		boolean standingSmash = !rightButton && !jumpSmash && (p >= 0.88 || smashBuff);
		boolean isSmash = jumpSmash || standingSmash;

		double stamMul = MathHelper.clamp(staminaSpeedMul, 0.55, 1.15);

		if (rightButton) {
			double yawRad = Math.toRadians(playerYaw);
			double horizX = -Math.sin(yawRad);
			double horizZ = Math.cos(yawRad);

			double elevDeg;
			if (p <= 0.30) {
				elevDeg = MathHelper.lerp((p - 0.12) / 0.18, 34.0, 42.0);
			} else if (p <= 0.65) {
				elevDeg = MathHelper.lerp((p - 0.30) / 0.35, 42.0, 54.0);
			} else {
				elevDeg = MathHelper.lerp((p - 0.65) / 0.35, 54.0, 64.0);
			}
			elevDeg = MathHelper.clamp(elevDeg + MathHelper.clamp(-playerPitch * 0.08, -4.0, 4.0), 30.0, 68.0);
			double baseSpeed = (0.44 + 1.38 * p) * stamMul;

			double elevRad = Math.toRadians(elevDeg);
			Vec3d dir = new Vec3d(horizX * Math.cos(elevRad), Math.sin(elevRad), horizZ * Math.cos(elevRad));
			Vec3d velocity = dir.multiply(baseSpeed);

			if (assistEnabled && world != null && playerPos != null) {
				CourtSpec court = findCourtSpec(world, playerPos);
				if (court != null) {
					int mySide = court.sideSignOf(playerPos);
					Vec3d oppDir = court.uAxis().multiply(-mySide);
					double forwardDot = horizX * oppDir.x + horizZ * oppDir.z;
					if (forwardDot > 0.20) {
						double netTopY = court.floorY + court.netHeight;
						Vec3d check = simulateLanding(hitOrigin, velocity, court, oppDir, netTopY, 0.24, false);
						if (check == null || check.x < 1.55) {
							double boostedElev = Math.max(elevDeg, 46.0);
							for (double tryElev : new double[]{elevDeg, boostedElev, 56.0}) {
								double er = Math.toRadians(MathHelper.clamp(tryElev, 30.0, 68.0));
								Vec3d tryDir = new Vec3d(horizX * Math.cos(er), Math.sin(er), horizZ * Math.cos(er));
								boolean found = false;
								for (double sp = Math.max(baseSpeed, 0.90); sp <= 1.95; sp += 0.10) {
									Vec3d cand = tryDir.multiply(sp);
									Vec3d land = simulateLanding(hitOrigin, cand, court, oppDir, netTopY, 0.24, false);
									if (land != null && land.x >= 1.55 && land.x <= court.halfAlong - 0.6) {
										velocity = cand;
										found = true;
										break;
									}
								}
								if (found) {
									break;
								}
							}
						}
					}
				}
			}
			return new SolvedShot(velocity, false, false);
		}

		Vec3d dir = lookDir != null && lookDir.lengthSquared() > 1.0e-6
				? lookDir.normalize()
				: new Vec3d(0.0, 0.25, 1.0).normalize();

		double baseSpeed;
		if (jumpSmash) {
			// 起跳扣杀：爆发超高速贯穿下压（匹配 QUADRATIC_DRAG）
			baseSpeed = (1.75 + 0.95 * p) * 1.10;
		} else if (standingSmash) {
			// 站立重杀 / 必杀激活
			baseSpeed = 1.65 + 0.90 * p;
		} else {
			// 左键 1~7 档或连续蓄力：轻推 / 平抽 / 底线高远球
			baseSpeed = 0.46 + 2.04 * p;
		}

		double spd = baseSpeed * stamMul;
		return new SolvedShot(dir.multiply(spd), isSmash, jumpSmash);
	}

	/**
	 * 玩家羽毛球双模式发球弹道求解（支持反手发球 & 正手发球 + 连续蓄力 / 档位）：
	 * - {@code backhandStyle == true}（反手发球）：低蓄力极其贴网低平短发（+18°~+26°），高蓄力平快偷后场（+34°~+46°）；
	 * - {@code backhandStyle == false}（正手发球）：中低蓄力柔和中长发球（+28°~+42°），高蓄力深底线高远发球（+44°~+60°）。
	 */
	public static Vec3d solvePlayerUnderhandServe(World world, Vec3d launchOrigin, Vec3d playerPos,
												  float playerYaw, boolean backhandStyle,
												  boolean useChargePower, float chargePower, int tier,
												  double staminaSpeedMul) {
		int t = MathHelper.clamp(tier, 1, 9);
		double stamMul = MathHelper.clamp(staminaSpeedMul, 0.65, 1.15);
		double yawRad = Math.toRadians(playerYaw);
		double horizX = -Math.sin(yawRad);
		double horizZ = Math.cos(yawRad);

		double p = useChargePower
				? MathHelper.clamp(chargePower, 0.05, 1.0)
				: (t <= 3 ? MathHelper.lerp((t - 1) / 2.0, 0.08, 0.36) : MathHelper.lerp((t - 4) / 5.0, 0.48, 1.0));

		double elevDeg;
		double baseSpeed;
		double targetU;
		if (backhandStyle) {
			if (p <= 0.45) {
				double k = MathHelper.clamp(p / 0.45, 0.0, 1.0);
				elevDeg = MathHelper.lerp(k, 18.0, 26.0);
				baseSpeed = MathHelper.lerp(k, 0.72, 0.94) * stamMul;
				targetU = MathHelper.lerp(k, FRONT_SERVICE_LINE_U + 0.55, FRONT_SERVICE_LINE_U + 2.35);
			} else {
				double k = MathHelper.clamp((p - 0.45) / 0.55, 0.0, 1.0);
				elevDeg = MathHelper.lerp(k, 34.0, 46.0);
				baseSpeed = MathHelper.lerp(k, 1.05, 1.56) * stamMul;
				targetU = MathHelper.lerp(k, 7.2, COURT_HALF_ALONG - 0.95);
			}
		} else {
			if (p <= 0.45) {
				double k = MathHelper.clamp(p / 0.45, 0.0, 1.0);
				elevDeg = MathHelper.lerp(k, 28.0, 42.0);
				baseSpeed = MathHelper.lerp(k, 0.80, 1.12) * stamMul;
				targetU = MathHelper.lerp(k, FRONT_SERVICE_LINE_U + 0.90, 7.2);
			} else {
				double k = MathHelper.clamp((p - 0.45) / 0.55, 0.0, 1.0);
				elevDeg = MathHelper.lerp(k, 44.0, 60.0);
				baseSpeed = MathHelper.lerp(k, 1.18, 1.82) * stamMul;
				targetU = MathHelper.lerp(k, 8.2, COURT_HALF_ALONG - 0.85);
			}
		}

		double elevRad = Math.toRadians(elevDeg);
		Vec3d velocity = new Vec3d(
				horizX * Math.cos(elevRad) * baseSpeed,
				Math.sin(elevRad) * baseSpeed,
				horizZ * Math.cos(elevRad) * baseSpeed);

		if (world != null && playerPos != null) {
			CourtSpec court = findCourtSpec(world, playerPos);
			if (court != null) {
				int mySide = court.sideSignOf(playerPos);
				Vec3d oppDir = court.uAxis().multiply(-mySide);
				double forwardDot = horizX * oppDir.x + horizZ * oppDir.z;
				if (forwardDot > 0.25) {
					double netTopY = court.floorY + court.netHeight;
					double bestDiff = Double.MAX_VALUE;
					Vec3d bestCand = null;
					double spMin = p <= 0.45 ? 0.64 : 0.98;
					double spMax = p <= 0.45 ? 1.28 : 2.05;
					for (double sp = spMin; sp <= spMax; sp += 0.04) {
						Vec3d cand = new Vec3d(
								horizX * Math.cos(elevRad) * sp,
								Math.sin(elevRad) * sp,
								horizZ * Math.cos(elevRad) * sp);
						Vec3d land = simulateLanding(launchOrigin, cand, court, oppDir, netTopY, 0.22, false);
						if (land != null && land.x >= FRONT_SERVICE_LINE_U * 0.65 && land.x <= court.halfAlong - 0.45) {
							double diff = Math.abs(land.x - targetU);
							if (diff < bestDiff) {
								bestDiff = diff;
								bestCand = cand;
							}
						}
					}
					if (bestCand != null) {
						velocity = bestCand;
					}
				}
			}
		}
		return velocity;
	}

	public static final double RALLY_MIN_NET_CLEARANCE = 0.18;
	public static final double NET_POST_EXTRA_HEIGHT = 0.044;

	/**
	 * 女仆专用精确二分弹道求解器：
	 * 严格使用与 {@link BadmintonPhysics#stepVelocity} 完全一致的气动阻力积分 + HIT_NUDGE 偏移，
	 * 在安全净空过网与界内安全边距约束下二分收敛出球速度，彻底消除女仆乱打飞出场外的问题。
	 */
	public static Vec3d solveMaidShot(Vec3d shuttlePos, Vec3d targetPoint, CourtSpec court, Vec3d oppDir,
									  double degMin, double degMax, double preferDeg,
									  boolean smashPhase, boolean doubles) {
		double maxSafeU = court != null ? court.halfAlong - 0.85 : 11.65;
		double maxSafeW = court != null ? court.halfAcross(doubles) - 0.72 : 4.78;
		return solveShotCore(shuttlePos, targetPoint, court, oppDir, degMin, degMax, preferDeg,
				smashPhase, smashPhase ? 0.18 : 0.28, 1.55, maxSafeU, maxSafeW, true, false, false, 2.0, true);
	}

	/**
	 * 逆天难度 / 高阶贴线专用求解器：强制安全过网净空（>= 0.18 格）与边线余量，并通过前向校验消除网侧擦网。
	 */
	public static Vec3d solveMaidAttackShot(Vec3d shuttlePos, Vec3d targetPoint, CourtSpec court, Vec3d oppDir,
											double degMin, double degMax, double preferDeg,
											boolean smashPhase, boolean doubles,
											double minNetClear, double edgeMargin) {
		double margin = MathHelper.clamp(edgeMargin, 0.42, 1.20);
		double maxSafeU = (court != null ? court.halfAlong : COURT_HALF_ALONG) - margin;
		double maxSafeW = (court != null ? court.halfAcross(doubles) : COURT_HALF_ACROSS_SINGLES) - margin;
		return solveShotCore(shuttlePos, targetPoint, court, oppDir, degMin, degMax, preferDeg,
				smashPhase, Math.max(RALLY_MIN_NET_CLEARANCE, minNetClear), 0.95, maxSafeU, maxSafeW, true, false, false, 2.0, true);
	}

	/**
	 * 逆天难度（GODLIKE）专属暴扣/跳杀/网前扑杀求解器：
	 * 开放更高初速档位（起跳/网前扑杀最高 3.65 格/tick，站立扣杀最高 3.15 格/tick），
	 * 在严格满足 {@link #verifyRallyTrajectory}（过网 >= 0.18 且 100% 界内）前提下，
	 * 优先选择初速最快、飞行耗时最短、弧线最尖锐的合法解。
	 */
	public static Vec3d solveMaidGodlikeSmashShot(Vec3d shuttlePos, Vec3d targetPoint, CourtSpec court, Vec3d oppDir,
												  double degMin, double degMax, double preferDeg,
												  boolean doubles, double minNetClear, double edgeMargin,
												  boolean highExplosiveSmash) {
		if (court == null || targetPoint == null) {
			return solveMaidAttackShot(shuttlePos, targetPoint, court, oppDir, degMin, degMax, preferDeg,
					true, doubles, minNetClear, edgeMargin);
		}
		double margin = MathHelper.clamp(edgeMargin, 0.42, 1.20);
		double maxSafeU = court.halfAlong - margin;
		double maxSafeW = court.halfAcross(doubles) - margin;
		double safeClear = Math.max(RALLY_MIN_NET_CLEARANCE, minNetClear);
		double maxSearchSpd = highExplosiveSmash ? 3.65 : 3.15;
		double netTopY = court.floorY + court.netHeight;
		double nudge = com.whale.ballsports.sport.badminton.entity.ShuttlecockEntity.HIT_NUDGE;
		double lift = com.whale.ballsports.sport.badminton.entity.ShuttlecockEntity.HIT_LIFT;

		double baseTargetU = targetPoint.subtract(court.center).dotProduct(oppDir);
		double baseTargetW = targetPoint.subtract(court.center).dotProduct(court.wAxis());
		double[] extraDepths = {0.0, 1.2, 2.4, 3.6};

		Vec3d bestVel = null;
		double bestScore = -1.0e9;

		for (int ti = 0; ti < extraDepths.length; ti++) {
			double candU = baseTargetU + extraDepths[ti];
			if (ti > 0 && candU > maxSafeU - 0.10) {
				continue;
			}
			candU = MathHelper.clamp(candU, 1.8, maxSafeU);
			Vec3d tPt = court.center.add(oppDir.multiply(candU)).add(court.wAxis().multiply(baseTargetW));
			Vec3d flatDelta = new Vec3d(tPt.x - shuttlePos.x, 0.0, tPt.z - shuttlePos.z);
			double horizLen = flatDelta.length();
			Vec3d horizUnit = horizLen > 1.0e-5 ? flatDelta.normalize() : oppDir;

			for (double deg = degMin; deg <= degMax + 1.0e-4; deg += 1.0) {
				double rad = Math.toRadians(deg);
				double cosD = Math.cos(rad);
				double sinD = Math.sin(rad);
				Vec3d launchUnit = new Vec3d(horizUnit.x * cosD, sinD, horizUnit.z * cosD);
				Vec3d simStart = shuttlePos.add(launchUnit.multiply(nudge)).add(0.0, lift, 0.0);
				double simTargetDist = Math.hypot(tPt.x - simStart.x, tPt.z - simStart.z);

				double lo = 0.55;
				double hi = maxSearchSpd;
				for (int iter = 0; iter < 15; iter++) {
					double mid = 0.5 * (lo + hi);
					Vec3d cand = launchUnit.multiply(mid);
					Vec3d land = simulateLanding(simStart, cand, court, oppDir, netTopY, safeClear, true);
					if (land == null) {
						lo = mid;
						continue;
					}
					Vec3d landWorld = court.center.add(oppDir.multiply(land.x)).add(court.wAxis().multiply(land.y));
					double flownDist = Math.hypot(landWorld.x - simStart.x, landWorld.z - simStart.z);
					if (flownDist < simTargetDist) {
						lo = mid;
					} else {
						hi = mid;
					}
				}

				double bisect = 0.5 * (lo + hi);
				double[] speedChecks = {
						bisect,
						Math.min(maxSearchSpd, bisect * 1.15),
						Math.min(maxSearchSpd, bisect * 1.32),
						hi
				};
				for (double spd : speedChecks) {
					Vec3d cand = launchUnit.multiply(spd);
					Vec3d land = simulateLanding(simStart, cand, court, oppDir, netTopY, safeClear, true);
					if (land == null || land.x < 0.95 || land.x > maxSafeU || Math.abs(land.y) > maxSafeW) {
						continue;
					}
					if (!verifyRallyTrajectory(shuttlePos, cand, court, oppDir, true, maxSafeU, maxSafeW, RALLY_MIN_NET_CLEARANCE)) {
						continue;
					}
					Vec3d landWorld = court.center.add(oppDir.multiply(land.x)).add(court.wAxis().multiply(land.y));
					double err = Math.hypot(landWorld.x - targetPoint.x, landWorld.z - targetPoint.z);
					double flightTicks = land.z;
					double score = spd * 1.50 - flightTicks * 0.45 - err * 0.16;
					if (score > bestScore) {
						bestScore = score;
						bestVel = cand;
					}
				}
			}
		}

		if (bestVel != null) {
			return bestVel;
		}
		return solveMaidAttackShot(shuttlePos, targetPoint, court, oppDir, degMin, degMax, preferDeg,
				true, doubles, minNetClear, edgeMargin);
	}

	public static final double SERVE_MIN_NET_CLEARANCE = 0.25;

	/**
	 * 女仆发球专用弹道求解器（零 HIT_NUDGE 二次偏移，严格命中斜对角且不踩前/后发球线）。
	 */
	public static Vec3d solveMaidServe(Vec3d launchOrigin, Vec3d targetPoint, CourtSpec court, Vec3d oppDir,
									   double degMin, double degMax, double preferDeg,
									   boolean doubles, boolean expectRightBox) {
		return solveMaidServe(null, launchOrigin, targetPoint, court, oppDir,
				degMin, degMax, preferDeg, true, doubles, expectRightBox);
	}

	/**
	 * 女仆发球专用弹道求解器（含真实物理前向模拟校验 + 不足 {@code netHeight + 0.25} 自动抬角重算）：
	 * 当传入 {@code serverPos} 时，按 {@code ShuttlecockEntity.launchUnderhandServe} 的实际出球坐标进行校验。
	 */
	public static Vec3d solveMaidServe(Vec3d serverPos, Vec3d launchOrigin, Vec3d targetPoint,
									   CourtSpec court, Vec3d oppDir,
									   double degMin, double degMax, double preferDeg,
									   boolean backhandStyle, boolean doubles, boolean expectRightBox) {
		if (court == null || targetPoint == null) {
			return new Vec3d(0.0, 0.52, 0.85);
		}
		int oppSide = court.sideSignOf(court.center.add(oppDir));
		int serverSide = -oppSide;
		double minSafeU = FRONT_SERVICE_LINE_U + 0.45;
		double maxSafeU = (doubles ? DOUBLES_LONG_SERVICE_LINE_U : court.halfAlong) - 0.65;
		double maxSafeW = court.halfAcross(doubles) - 0.55;

		double[][] brackets = {
				{degMin, degMax, preferDeg},
				{Math.max(degMin, 24.0), Math.max(degMax, 38.0), Math.max(preferDeg, 29.0)},
				{30.0, 48.0, 38.0},
				{36.0, 58.0, 46.0}
		};
		for (int b = 0; b < brackets.length; b++) {
			double bMin = brackets[b][0];
			double bMax = brackets[b][1];
			double bPref = brackets[b][2];
			if (bMin > bMax) {
				continue;
			}
			Vec3d cand = solveShotCore(launchOrigin, targetPoint, court, oppDir, bMin, bMax, bPref,
					false, 0.30, minSafeU, maxSafeU, maxSafeW, false, true, expectRightBox, 1.0);
			Vec3d actualOrigin = serverPos != null
					? computeMaidServeSpawnPos(serverPos, cand, backhandStyle)
					: launchOrigin;
			if (verifyServeTrajectory(actualOrigin, cand, court, oppDir, serverSide, doubles, expectRightBox)) {
				return cand;
			}
		}

		// 保底重算：若目标贴近极端死角或站位偏前导致上述角域未过检，用安全对角中区目标重新抬角求解并前向验证
		Vec3d oppRightAxis = court.serviceRightAxis(-serverSide);
		double safeMidU = doubles ? 6.20 : 6.80;
		double safeMidW = (expectRightBox ? 1.0 : -1.0) * Math.min(2.40, court.halfAcross(doubles) - 1.15);
		Vec3d safeTarget = court.center.add(oppDir.multiply(safeMidU)).add(oppRightAxis.multiply(safeMidW));
		Vec3d flatDelta = new Vec3d(safeTarget.x - launchOrigin.x, 0.0, safeTarget.z - launchOrigin.z);
		Vec3d safeHoriz = flatDelta.lengthSquared() > 1.0e-6 ? flatDelta.normalize() : oppDir;
		for (double deg = 26.0; deg <= 58.0; deg += 2.0) {
			double rad = Math.toRadians(deg);
			Vec3d unit = new Vec3d(safeHoriz.x * Math.cos(rad), Math.sin(rad), safeHoriz.z * Math.cos(rad));
			for (double spd = 0.62; spd <= 1.85; spd += 0.05) {
				Vec3d cand = unit.multiply(spd);
				Vec3d actualOrigin = serverPos != null
						? computeMaidServeSpawnPos(serverPos, cand, backhandStyle)
						: launchOrigin;
				if (verifyServeTrajectory(actualOrigin, cand, court, oppDir, serverSide, doubles, expectRightBox)) {
					return cand;
				}
			}
		}
		return new Vec3d(safeHoriz.x * 0.80, 0.72, safeHoriz.z * 0.80);
	}

	/** 与 {@code ShuttlecockEntity.launchUnderhandServe} 100% 一致的实际出生坐标计算。 */
	public static Vec3d computeMaidServeSpawnPos(Vec3d serverPos, Vec3d velocity, boolean backhandStyle) {
		Vec3d flat = new Vec3d(velocity.x, 0.0, velocity.z);
		flat = flat.lengthSquared() < 1.0e-6 ? new Vec3d(0.0, 0.0, 1.0) : flat.normalize();
		Vec3d rightFlat = new Vec3d(-flat.z, 0.0, flat.x);
		double spawnY = serverPos.y + (backhandStyle ? 0.96 : 0.88);
		double sideOffset = backhandStyle ? 0.0 : 0.25;
		double fwdOffset = backhandStyle ? 0.50 : 0.45;
		return new Vec3d(
				serverPos.x + flat.x * fwdOffset + rightFlat.x * sideOffset,
				spawnY,
				serverPos.z + flat.z * fwdOffset + rightFlat.z * sideOffset);
	}

	/**
	 * 发球真实物理前向模拟校验（与 {@code ShuttlecockEntity} 阻力/重力/子步完全一致）：
	 * 1) 经过球网平面（|u| <= 0.20）时严格高于 {@code netHeight + 0.25}；
	 * 2) 落点严格进入对方斜对角有效发球区（单打 3.5~12.5、双打 3.5~11.0，含安全边距）。
	 */
	public static boolean verifyServeTrajectory(Vec3d startPos, Vec3d startVel, CourtSpec court,
												 Vec3d oppDir, int serverSide,
												 boolean doubles, boolean expectRightBox) {
		if (startPos == null || startVel == null || court == null) {
			return false;
		}
		if (startVel.dotProduct(oppDir) <= 0.12) {
			return false;
		}
		double minRequiredYAtNet = court.floorY + court.netHeight + SERVE_MIN_NET_CLEARANCE;
		Vec3d p = startPos;
		Vec3d v = startVel;
		boolean crossedNet = false;
		for (int t = 0; t < BadmintonPhysics.MAX_PREDICTION_TICKS; t++) {
			Vec3d prev = p;
			v = BadmintonPhysics.stepVelocity(v, false);
			int steps = BadmintonPhysics.computeSubstepCount(v);
			if (steps <= 0) {
				return false;
			}
			Vec3d step = v.multiply(1.0 / steps);
			for (int i = 0; i < steps; i++) {
				Vec3d prevSub = p;
				p = p.add(step);
				double subU = p.subtract(court.center).dotProduct(oppDir);
				if (Math.abs(subU) <= 0.20 && p.y <= minRequiredYAtNet) {
					return false;
				}
				if (p.y <= court.floorY) {
					if (!crossedNet) {
						return false;
					}
					double denom = prevSub.y - p.y;
					double alpha = denom > 1.0e-6 ? MathHelper.clamp((prevSub.y - court.floorY) / denom, 0.0, 1.0) : 1.0;
					Vec3d landPos = prevSub.lerp(p, alpha);
					Vec3d rel = landPos.subtract(court.center);
					double oppU = rel.dotProduct(oppDir);
					double absW = Math.abs(rel.dotProduct(court.wAxis()));
					double maxU = (doubles ? DOUBLES_LONG_SERVICE_LINE_U : court.halfAlong) - 0.15;
					double maxW = court.halfAcross(doubles) - 0.15;
					if (oppU < FRONT_SERVICE_LINE_U + 0.15 || oppU > maxU || absW > maxW) {
						return false;
					}
					ServeJudgment sj = judgeServeLanding(court, landPos, serverSide, expectRightBox, doubles, 0.0);
					if (!sj.inBounds) {
						return false;
					}
					double oppRight = rel.dotProduct(court.serviceRightAxis(-serverSide));
					return expectRightBox ? (oppRight >= 0.15) : (oppRight <= -0.15);
				}
			}
			double prevU = prev.subtract(court.center).dotProduct(oppDir);
			double curU = p.subtract(court.center).dotProduct(oppDir);
			if (!crossedNet && curU >= -0.10) {
				double denom = curU - prevU;
				double frac = Math.abs(denom) > 1.0e-6 ? MathHelper.clamp(-prevU / denom, 0.0, 1.0) : 1.0;
				double yAtNet = MathHelper.lerp(frac, prev.y, p.y);
				if (yAtNet <= minRequiredYAtNet) {
					return false;
				}
				if (curU >= 0.20) {
					crossedNet = true;
				}
			}
			if (p.y < court.floorY - 2.0) {
				return false;
			}
		}
		return false;
	}

	/**
	 * 失误专用出界球求解器：让回球真实飞出对方底线或边线外（0.6 ~ 1.8 格）。
	 */
	public static Vec3d solveMaidOutShot(Vec3d shuttlePos, Vec3d targetOutPoint, CourtSpec court, Vec3d oppDir, boolean doubles) {
		double maxOutU = (court != null ? court.halfAlong : COURT_HALF_ALONG) + 2.4;
		double maxOutW = (court != null ? court.halfAcross(doubles) : COURT_HALF_ACROSS_SINGLES) + 2.0;
		return solveShotCore(shuttlePos, targetOutPoint, court, oppDir, 22.0, 44.0, 32.0,
				false, 0.24, 1.5, maxOutU, maxOutW, true, false, false, 2.0);
	}

	/**
	 * 失误专用下网/挂网求解器：严格模拟弹道，确保球真实撞上球网中上部网格（不会从网底空隙钻过或半途坠地）。
	 */
	public static Vec3d solveMaidNetFaultShot(Vec3d shuttlePos, CourtSpec court, Vec3d oppDir, double aimLateralW) {
		if (court == null) {
			return oppDir.multiply(0.85).add(0.0, 0.08, 0.0);
		}
		double clampedW = MathHelper.clamp(aimLateralW, -court.halfAcrossSingles + 0.8, court.halfAcrossSingles - 0.8);
		Vec3d netTarget = court.center.add(court.wAxis().multiply(clampedW));
		Vec3d flatDelta = new Vec3d(netTarget.x - shuttlePos.x, 0.0, netTarget.z - shuttlePos.z);
		Vec3d horizUnit = flatDelta.lengthSquared() > 1.0e-5 ? flatDelta.normalize() : oppDir;
		double idealNetY = court.floorY + court.netHeight * 0.72; // 约 1.30 格，稳稳命中 UPPER_NET (1.00~1.80)
		double minNetY = court.floorY + 0.92;
		double maxNetY = court.floorY + court.netHeight - 0.14;

		Vec3d bestVel = null;
		double bestErr = Double.MAX_VALUE;
		for (double deg = -14.0; deg <= 38.0; deg += 2.0) {
			double rad = Math.toRadians(deg);
			Vec3d unit = new Vec3d(horizUnit.x * Math.cos(rad), Math.sin(rad), horizUnit.z * Math.cos(rad));
			Vec3d simStart = shuttlePos.add(unit.multiply(com.whale.ballsports.sport.badminton.entity.ShuttlecockEntity.HIT_NUDGE))
					.add(0.0, com.whale.ballsports.sport.badminton.entity.ShuttlecockEntity.HIT_LIFT, 0.0);
			for (double spd = 0.65; spd <= 2.25; spd += 0.10) {
				Vec3d cand = unit.multiply(spd);
				Vec3d p = simStart;
				Vec3d v = cand;
				for (int t = 0; t < 80; t++) {
					Vec3d prev = p;
					BadmintonPhysics.StepResult step = BadmintonPhysics.advanceSingleTick(p, v, false, 0, court.floorY);
					p = step.pos;
					v = step.vel;
					if (step.landed) {
						break;
					}
					double prevU = prev.subtract(court.center).dotProduct(oppDir);
					double curU = p.subtract(court.center).dotProduct(oppDir);
					if (curU >= 0.0 && prevU < 0.0) {
						double denom = curU - prevU;
						double frac = Math.abs(denom) > 1.0e-6 ? MathHelper.clamp(-prevU / denom, 0.0, 1.0) : 1.0;
						double yAtNet = MathHelper.lerp(frac, prev.y, p.y);
						if (yAtNet >= minNetY && yAtNet <= maxNetY) {
							double err = Math.abs(yAtNet - idealNetY) + Math.abs(spd - 1.25) * 0.08;
							if (err < bestErr) {
								bestErr = err;
								bestVel = cand;
							}
						}
						break;
					}
				}
			}
		}
		if (bestVel != null) {
			return bestVel;
		}
		Vec3d delta = netTarget.add(0.0, idealNetY - netTarget.y, 0.0).subtract(shuttlePos);
		Vec3d dir = delta.lengthSquared() > 1.0e-6 ? delta.normalize() : oppDir;
		return new Vec3d(dir.x * 1.15, dir.y * 1.15 + 0.16, dir.z * 1.15);
	}

	private static Vec3d solveShotCore(Vec3d shuttlePos, Vec3d targetPoint, CourtSpec court, Vec3d oppDir,
									   double degMin, double degMax, double preferDeg,
									   boolean smashPhase, double minNetClear,
									   double minSafeU, double maxSafeU, double maxSafeW,
									   boolean applyHitOffset, boolean checkServeDiagonal, boolean expectRightBox) {
		return solveShotCore(shuttlePos, targetPoint, court, oppDir, degMin, degMax, preferDeg,
				smashPhase, minNetClear, minSafeU, maxSafeU, maxSafeW, applyHitOffset, checkServeDiagonal, expectRightBox, 2.0, false);
	}

	private static Vec3d solveShotCore(Vec3d shuttlePos, Vec3d targetPoint, CourtSpec court, Vec3d oppDir,
									   double degMin, double degMax, double preferDeg,
									   boolean smashPhase, double minNetClear,
									   double minSafeU, double maxSafeU, double maxSafeW,
									   boolean applyHitOffset, boolean checkServeDiagonal, boolean expectRightBox,
									   double degStep) {
		return solveShotCore(shuttlePos, targetPoint, court, oppDir, degMin, degMax, preferDeg,
				smashPhase, minNetClear, minSafeU, maxSafeU, maxSafeW, applyHitOffset, checkServeDiagonal, expectRightBox, degStep, false);
	}

	private static Vec3d solveShotCore(Vec3d shuttlePos, Vec3d targetPoint, CourtSpec court, Vec3d oppDir,
									   double degMin, double degMax, double preferDeg,
									   boolean smashPhase, double minNetClear,
									   double minSafeU, double maxSafeU, double maxSafeW,
									   boolean applyHitOffset, boolean checkServeDiagonal, boolean expectRightBox,
									   double degStep, boolean verifyRallySafety) {
		if (court == null || targetPoint == null) {
			return new Vec3d(0.0, 0.45, 0.85);
		}
		Vec3d flatDelta = new Vec3d(targetPoint.x - shuttlePos.x, 0.0, targetPoint.z - shuttlePos.z);
		double horizLen = flatDelta.length();
		Vec3d horizUnit = horizLen > 1.0e-5 ? flatDelta.normalize() : oppDir;
		double netTopY = court.floorY + court.netHeight;
		Vec3d oppRightAxis = oppDir.multiply(-1.0).crossProduct(new Vec3d(0.0, 1.0, 0.0)).normalize();

		double nudge = applyHitOffset ? com.whale.ballsports.sport.badminton.entity.ShuttlecockEntity.HIT_NUDGE : 0.0;
		double lift = applyHitOffset ? com.whale.ballsports.sport.badminton.entity.ShuttlecockEntity.HIT_LIFT : 0.0;

		double safeNetClear = verifyRallySafety ? Math.max(RALLY_MIN_NET_CLEARANCE, minNetClear) : minNetClear;
		double maxSearchSpeed = smashPhase ? 3.55 : 2.95;
		Vec3d bestVel = searchShotBracket(shuttlePos, targetPoint, court, oppDir, horizUnit, oppRightAxis,
				degMin, degMax, preferDeg, smashPhase, safeNetClear, minSafeU, maxSafeU, maxSafeW,
				applyHitOffset, checkServeDiagonal, expectRightBox, degStep, maxSearchSpeed, verifyRallySafety);
		if (bestVel != null) {
			return bestVel;
		}

		// 若低平/贴边角域未找到满足真实过网校验的合法解，自动抬升仰角重新求解
		if (verifyRallySafety) {
			double escMin = Math.max(degMin, 14.0);
			double escMax = Math.max(degMax, 54.0);
			Vec3d escalated = searchShotBracket(shuttlePos, targetPoint, court, oppDir, horizUnit, oppRightAxis,
					escMin, escMax, Math.max(preferDeg, 28.0), false, Math.max(0.20, safeNetClear),
					minSafeU, maxSafeU, maxSafeW, applyHitOffset, false, false, 2.0, 2.95, true);
			if (escalated != null) {
				return escalated;
			}
		}

		if (smashPhase && degMax < 26.0) {
			for (double deg = 8.0; deg <= 28.0; deg += 4.0) {
				double rad = Math.toRadians(deg);
				Vec3d unit = new Vec3d(horizUnit.x * Math.cos(rad), Math.sin(rad), horizUnit.z * Math.cos(rad));
				Vec3d simStart = shuttlePos.add(unit.multiply(nudge)).add(0.0, lift, 0.0);
				for (double spd = 1.60; spd <= 3.10; spd += 0.25) {
					Vec3d cand = unit.multiply(spd);
					Vec3d land = simulateLanding(simStart, cand, court, oppDir, netTopY, Math.max(0.18, safeNetClear), true);
					if (land != null && land.x >= 1.6 && land.x <= maxSafeU && Math.abs(land.y) <= maxSafeW
							&& (!verifyRallySafety || verifyRallyTrajectory(shuttlePos, cand, court, oppDir, true, maxSafeU, maxSafeW, RALLY_MIN_NET_CLEARANCE))) {
						return cand;
					}
				}
			}
		}

		// 二重安全保底：直瞄目标方向或中场安全区，覆盖高仰角近网兜捞（最高 74°）并强制通过过网校验
		Vec3d safeMid = checkServeDiagonal
				? targetPoint
				: court.center.add(oppDir.multiply(6.6));
		Vec3d safeDir = new Vec3d(safeMid.x - shuttlePos.x, 0.0, safeMid.z - shuttlePos.z);
		safeDir = safeDir.lengthSquared() > 1.0e-6 ? safeDir.normalize() : oppDir;
		double fallbackClear = Math.max(0.22, safeNetClear);
		for (double deg = 24.0; deg <= 74.0; deg += 3.0) {
			double rad = Math.toRadians(deg);
			Vec3d unit = new Vec3d(safeDir.x * Math.cos(rad), Math.sin(rad), safeDir.z * Math.cos(rad));
			Vec3d simStart = applyHitOffset ? shuttlePos.add(unit.multiply(nudge)).add(0.0, lift, 0.0) : shuttlePos;
			for (double spd = 0.45; spd <= 2.35; spd += 0.08) {
				Vec3d cand = unit.multiply(spd);
				Vec3d land = simulateLanding(simStart, cand, court, oppDir, netTopY, fallbackClear, false);
				if (land != null && land.x >= minSafeU && land.x <= maxSafeU && Math.abs(land.y) <= maxSafeW) {
					if (checkServeDiagonal) {
						Vec3d landWorld = court.center.add(oppDir.multiply(land.x)).add(court.wAxis().multiply(land.y));
						double landOppRight = landWorld.subtract(court.center).dotProduct(oppRightAxis);
						if ((expectRightBox && landOppRight < 0.35) || (!expectRightBox && landOppRight > -0.35)) {
							continue;
						}
					}
					if (!verifyRallySafety || verifyRallyTrajectory(shuttlePos, cand, court, oppDir, false, maxSafeU, maxSafeW, RALLY_MIN_NET_CLEARANCE)) {
						return cand;
					}
				}
			}
		}
		return new Vec3d(safeDir.x * 0.65, 1.08, safeDir.z * 0.65);
	}

	private static Vec3d searchShotBracket(Vec3d shuttlePos, Vec3d targetPoint, CourtSpec court, Vec3d oppDir,
										   Vec3d horizUnit, Vec3d oppRightAxis,
										   double degMin, double degMax, double preferDeg,
										   boolean smashPhase, double minNetClear,
										   double minSafeU, double maxSafeU, double maxSafeW,
										   boolean applyHitOffset, boolean checkServeDiagonal, boolean expectRightBox,
										   double degStep, double maxSearchSpeed, boolean verifyRallySafety) {
		double netTopY = court.floorY + court.netHeight;
		double nudge = applyHitOffset ? com.whale.ballsports.sport.badminton.entity.ShuttlecockEntity.HIT_NUDGE : 0.0;
		double lift = applyHitOffset ? com.whale.ballsports.sport.badminton.entity.ShuttlecockEntity.HIT_LIFT : 0.0;
		Vec3d bestVel = null;
		double bestScore = Double.MAX_VALUE;
		for (double deg = degMin; deg <= degMax + 1.0e-4; deg += degStep) {
			double rad = Math.toRadians(deg);
			double cosD = Math.cos(rad);
			double sinD = Math.sin(rad);
			Vec3d launchUnit = new Vec3d(horizUnit.x * cosD, sinD, horizUnit.z * cosD);
			Vec3d simStart = applyHitOffset ? shuttlePos.add(launchUnit.multiply(nudge)).add(0.0, lift, 0.0) : shuttlePos;
			double simTargetDist = Math.hypot(targetPoint.x - simStart.x, targetPoint.z - simStart.z);

			double lo = 0.32;
			double hi = maxSearchSpeed;
			for (int iter = 0; iter < 15; iter++) {
				double mid = 0.5 * (lo + hi);
				Vec3d cand = launchUnit.multiply(mid);
				Vec3d land = simulateLanding(simStart, cand, court, oppDir, netTopY, minNetClear, smashPhase);
				if (land == null) {
					lo = mid;
					continue;
				}
				Vec3d landWorld = court.center.add(oppDir.multiply(land.x)).add(court.wAxis().multiply(land.y));
				double flownDist = Math.hypot(landWorld.x - simStart.x, landWorld.z - simStart.z);
				if (flownDist < simTargetDist) {
					lo = mid;
				} else {
					hi = mid;
				}
			}

			double[] checks = {0.5 * (lo + hi), lo, hi};
			for (double spd : checks) {
				Vec3d cand = launchUnit.multiply(spd);
				Vec3d land = simulateLanding(simStart, cand, court, oppDir, netTopY, minNetClear, smashPhase);
				if (land == null) {
					continue;
				}
				double landU = land.x;
				double landW = Math.abs(land.y);
				if (landU < minSafeU || landU > maxSafeU || landW > maxSafeW) {
					continue;
				}
				if (verifyRallySafety && !verifyRallyTrajectory(shuttlePos, cand, court, oppDir, smashPhase, maxSafeU, maxSafeW, RALLY_MIN_NET_CLEARANCE)) {
					continue;
				}
				Vec3d landWorld = court.center.add(oppDir.multiply(land.x)).add(court.wAxis().multiply(land.y));
				if (checkServeDiagonal) {
					double landOppRight = landWorld.subtract(court.center).dotProduct(oppRightAxis);
					if ((expectRightBox && landOppRight < 0.40) || (!expectRightBox && landOppRight > -0.40)) {
						continue;
					}
				}
				double err = Math.hypot(landWorld.x - targetPoint.x, landWorld.z - targetPoint.z);
				double score = err + 0.05 * Math.abs(deg - preferDeg);
				if (score < bestScore) {
					bestScore = score;
					bestVel = cand;
				}
			}
		}
		return bestVel;
	}

	/**
	 * 正常回合回球前向子步校验：确保经过球网与两侧网柱走廊（|u| <= 0.23）时
	 * 球体底部严格避开网顶与网柱（含安全净空）且落点在合法界内。
	 */
	public static boolean verifyRallyTrajectory(Vec3d shuttlePos, Vec3d startVel, CourtSpec court,
												 Vec3d oppDir, boolean smashPhase,
												 double maxSafeU, double maxSafeW, double minNetClear) {
		if (shuttlePos == null || startVel == null || court == null) {
			return false;
		}
		double spdSq = startVel.lengthSquared();
		if (spdSq < 1.0e-6 || startVel.dotProduct(oppDir) <= 0.10) {
			return false;
		}
		Vec3d dir = startVel.normalize();
		Vec3d p = shuttlePos.add(dir.multiply(com.whale.ballsports.sport.badminton.entity.ShuttlecockEntity.HIT_NUDGE))
				.add(0.0, com.whale.ballsports.sport.badminton.entity.ShuttlecockEntity.HIT_LIFT, 0.0);
		Vec3d v = startVel;
		Vec3d wAxis = court.wAxis();
		int smashTicks = smashPhase ? BadmintonPhysics.SMASH_FLIGHT_TICKS : 0;
		boolean crossedNet = p.subtract(court.center).dotProduct(oppDir) > 0.23;
		for (int t = 0; t < BadmintonPhysics.MAX_PREDICTION_TICKS; t++) {
			int nextSmash = smashTicks > 0 ? smashTicks - 1 : 0;
			boolean smashActive = smashPhase && nextSmash > 0;
			v = BadmintonPhysics.stepVelocity(v, smashActive);
			smashTicks = nextSmash;
			int steps = BadmintonPhysics.computeSubstepCount(v);
			if (steps <= 0) {
				return false;
			}
			Vec3d step = v.multiply(1.0 / steps);
			for (int i = 0; i < steps; i++) {
				Vec3d prevSub = p;
				p = p.add(step);
				Vec3d rel = p.subtract(court.center);
				double subU = rel.dotProduct(oppDir);
				double subW = rel.dotProduct(wAxis);
				if (Math.abs(subU) <= 0.23) {
					double netTop = court.floorY + court.netHeight
							+ (Math.abs(subW) >= court.halfAcrossSingles - 0.15 ? NET_POST_EXTRA_HEIGHT : 0.0);
					if (p.y <= netTop + minNetClear) {
						return false;
					}
				}
				if (subU > 0.23) {
					crossedNet = true;
				}
				if (p.y <= court.floorY) {
					if (!crossedNet) {
						return false;
					}
					double denom = prevSub.y - p.y;
					double alpha = denom > 1.0e-6 ? MathHelper.clamp((prevSub.y - court.floorY) / denom, 0.0, 1.0) : 1.0;
					Vec3d landPos = prevSub.lerp(p, alpha);
					Vec3d lRel = landPos.subtract(court.center);
					double landU = lRel.dotProduct(oppDir);
					double landW = Math.abs(lRel.dotProduct(wAxis));
					return landU >= 0.65 && landU <= maxSafeU + 0.35 && landW <= maxSafeW + 0.30;
				}
			}
			if (p.y < court.floorY - 2.0) {
				return false;
			}
		}
		return false;
	}

	/** 3D 弹道仿真并返回 (landU, landW, flightTicks)；若不过网或穿地返回 null。 */
	public static Vec3d simulateLanding(Vec3d startPos, Vec3d startVel, CourtSpec court, Vec3d oppDir,
										double netTopY, double minNetClearance, boolean smashPhase) {
		Vec3d wAxis = court.wAxis();
		Vec3d p = startPos;
		Vec3d v = startVel;
		int smashTicks = smashPhase ? BadmintonPhysics.SMASH_FLIGHT_TICKS : 0;
		boolean crossedNet = p.subtract(court.center).dotProduct(oppDir) > 0.23;
		for (int t = 0; t < BadmintonPhysics.MAX_PREDICTION_TICKS; t++) {
			Vec3d prev = p;
			BadmintonPhysics.StepResult step = BadmintonPhysics.advanceSingleTick(
					p, v, smashPhase, smashTicks, court.floorY);
			p = step.pos;
			v = step.vel;
			smashTicks = step.remainingSmashTicks;

			double prevU = prev.subtract(court.center).dotProduct(oppDir);
			double curU = p.subtract(court.center).dotProduct(oppDir);
			double curW = p.subtract(court.center).dotProduct(wAxis);
			double postOffset = Math.abs(curW) >= court.halfAcrossSingles - 0.15 ? NET_POST_EXTRA_HEIGHT : 0.0;
			if (!crossedNet && curU >= -0.23) {
				double denom = curU - prevU;
				if (prevU < 0.0 && curU >= 0.0) {
					double frac = Math.abs(denom) > 1.0e-6 ? MathHelper.clamp(-prevU / denom, 0.0, 1.0) : 1.0;
					double yAtNet = MathHelper.lerp(frac, prev.y, p.y);
					if (yAtNet <= netTopY + postOffset + minNetClearance) {
						return null;
					}
				}
				if (Math.abs(curU) <= 0.23 && p.y <= netTopY + postOffset + minNetClearance * 0.90) {
					return null;
				}
				if (curU > 0.23) {
					crossedNet = true;
				}
			}
			if (step.landed) {
				Vec3d hitPos = step.landPos;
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
