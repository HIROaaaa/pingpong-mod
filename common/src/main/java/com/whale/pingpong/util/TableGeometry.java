package com.whale.pingpong.util;

import com.whale.pingpong.block.ModBlocks;
import com.whale.pingpong.block.PingPongTableBlock;
import com.whale.pingpong.entity.PingPongBallEntity;
import com.whale.pingpong.physics.PingPongContact;
import com.whale.pingpong.physics.PingPongPhysics;
import net.minecraft.block.BlockState;
import net.minecraft.entity.LivingEntity;
import net.minecraft.util.Arm;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;

import net.minecraft.util.math.random.Random;

import java.util.List;

/**
 * 球台几何：找台、算「该站哪边、往哪打」。
 *
 * 【为什么需要它】用户要求 6：跟球视角下击球点不能跟着视线跑，而应该由
 * 「球台的朝向 + 玩家站在球台哪一边」决定 —— 两个人站在台子两端，击球点必须各在一侧，
 * 否则两人会挤在同一侧的同一片空气里挥拍。
 *
 * 这里只做纯几何计算，不碰实体、不发包，方便服务端权威使用，也方便单测。
 */
public final class TableGeometry {

	/** 击球点相对眼睛的高度偏移（格）：正手比眼睛略低，球心大约在这个高度 */
	private static final double PADDLE_HEIGHT = 0.45;
	/** 击球点朝球台方向的前伸距离（格） */
	private static final double FORWARD = 0.55;
	/** 击球点左右偏移（格）：正手在外侧、反手在内侧 */
	private static final double SIDE_OUT = 0.38;

	// ---- 引拍圆弧（需求 12）----
	/** 正手引拍圆弧半径（格）：以肘关节为圆心 */
	private static final double FOREHAND_ARC_RADIUS = 0.45;
	/** 正手引拍时肘部整体后移量（格） */
	private static final double ELBOW_BACK = 0.25;
	/** 反手引拍圆弧半径（格）：幅度明显小于正手 */
	private static final double BACKHAND_ARC_RADIUS = 0.28;
	/** 反手引拍时整体后移量（格） */
	private static final double BACKHAND_BACK = 0.12;

	/** 「台内」判定距离（格）：眼到最近台缘的水平距离小于它就算站在台内（球改小后略放宽，方便够到近网短球） */
	private static final double IN_TABLE_DISTANCE = 1.35;
	/** 球台半长（沿长边，格）：5 格长的台子 */
	public static final double TABLE_HALF_ALONG = 2.5;
	/** 球台半宽（沿短边，格）：3 格宽的台子 */
	public static final double TABLE_HALF_ACROSS = 1.5;
	/** 自动模式正反手判定相对中线的右手侧偏移（格）：略微右移使胸前中线与偏左来球落入反手，同时避免正手转换卡死 */
	public static final double AUTO_HAND_SHIFT = 0.14;

	/**
	 * 实时空间快照：持续记录玩家位置、球台位置/朝向与球位置/速度，
	 * 供相对出球方向、自动正反手、自动倾角求解与击球判定共用。
	 */
	public static final class SpatialContext {
		public final Vec3d playerPos;
		public final Vec3d playerEye;
		public final Vec3d playerLook;
		public final boolean hasTable;
		public final Vec3d tableCenter;
		public final boolean tableAlongX;
		public final Vec3d outward;
		public final Vec3d toward;
		public final boolean hasBall;
		public final Vec3d ballPos;
		public final Vec3d ballVelocity;
		public final Vec3d ballSpin;
		public final Vec3d playerToBall;
		public final double ballDistance;
		public final double distToNet;
		public final double distToFarEdge;
		public final boolean isServe;

		public SpatialContext(Vec3d playerPos, Vec3d playerEye, Vec3d playerLook,
							  boolean hasTable, Vec3d tableCenter, boolean tableAlongX,
							  Vec3d outward, Vec3d toward,
							  boolean hasBall, Vec3d ballPos, Vec3d ballVelocity, Vec3d ballSpin,
							  Vec3d playerToBall, double ballDistance,
							  double distToNet, double distToFarEdge, boolean isServe) {
			this.playerPos = playerPos;
			this.playerEye = playerEye;
			this.playerLook = playerLook;
			this.hasTable = hasTable;
			this.tableCenter = tableCenter;
			this.tableAlongX = tableAlongX;
			this.outward = outward;
			this.toward = toward;
			this.hasBall = hasBall;
			this.ballPos = ballPos;
			this.ballVelocity = ballVelocity;
			this.ballSpin = ballSpin;
			this.playerToBall = playerToBall;
			this.ballDistance = ballDistance;
			this.distToNet = distToNet;
			this.distToFarEdge = distToFarEdge;
			this.isServe = isServe;
		}
	}

	private TableGeometry() {
	}

	/** 采集玩家（或女仆等生物）、球台与球的实时空间位置快照。 */
	public static SpatialContext captureContext(World world, LivingEntity player, PingPongBallEntity explicitBall) {
		Vec3d pPos = player != null ? player.getPos() : Vec3d.ZERO;
		Vec3d pEye = player != null ? player.getEyePos() : Vec3d.ZERO;
		Vec3d pLook = player != null ? player.getRotationVec(1.0F) : new Vec3d(0.0, 0.0, 1.0);

		BlockPos anchor = (world != null && player != null) ? findTable(world, pPos) : null;
		boolean hasTable = anchor != null;
		Vec3d tableCenter = hasTable ? centerOf(world, anchor) : Vec3d.ZERO;
		boolean alongX = true;
		if (hasTable) {
			BlockState state = world.getBlockState(anchor);
			if (state.isOf(ModBlocks.PINGPONG_TABLE)) {
				alongX = state.get(PingPongTableBlock.ALONG_X);
			}
		}
		Vec3d outward = hasTable ? outwardFrom(tableCenter, pPos) : Vec3d.ZERO;
		Vec3d toward = outward.lengthSquared() < 1.0e-8 ? horizontalLook(pLook) : outward.multiply(-1.0);
		if (toward.lengthSquared() < 1.0e-8) {
			toward = new Vec3d(0.0, 0.0, 1.0);
		}

		PingPongBallEntity ball = explicitBall;
		if (ball == null && world != null && player != null) {
			ball = findPrimaryBall(world, player, toward);
		}
		boolean hasBall = ball != null && !ball.isRemoved();
		boolean isServe = hasBall && ball.isAwaitingServe();
		Vec3d bPos = hasBall ? ball.getBoundingBox().getCenter() : Vec3d.ZERO;
		Vec3d bVel = hasBall ? ball.getVelocity() : Vec3d.ZERO;
		Vec3d bSpin = hasBall ? ball.getSpin() : Vec3d.ZERO;
		Vec3d rel = hasBall ? bPos.subtract(pPos) : Vec3d.ZERO;
		double bDist = hasBall ? rel.length() : Double.MAX_VALUE;

		double distNet = 3.00;
		double distFar = 5.50;
		if (hasTable) {
			Vec3d refPos = hasBall ? bPos : pPos.add(toward.multiply(0.55));
			double[] range = oppositeTableRange(tableCenter, alongX, toward, refPos, toward);
			distNet = range[0];
			distFar = range[1];
		}

		return new SpatialContext(pPos, pEye, pLook, hasTable, tableCenter, alongX, outward, toward,
				hasBall, bPos, bVel, bSpin, rel, bDist, distNet, distFar, isServe);
	}

	/** 计算从 refPos 沿指定水平出球方向到达「对面半台」球网线与对端台缘的精确距离 [distNet, distFar]。 */
	public static double[] oppositeTableRange(SpatialContext ctx, Vec3d outgoingDir) {
		if (ctx == null || !ctx.hasTable) {
			return new double[]{3.00, 5.50};
		}
		Vec3d refPos = ctx.hasBall ? ctx.ballPos : ctx.playerPos.add(ctx.toward.multiply(0.55));
		return oppositeTableRange(ctx.tableCenter, ctx.tableAlongX, ctx.toward, refPos, outgoingDir);
	}

	/** 计算从 refPos 沿指定水平出球方向到达「对面半台」球网线与对端台缘的精确距离 [distNet, distFar]。 */
	public static double[] oppositeTableRange(Vec3d tableCenter, boolean alongX, Vec3d toward,
												Vec3d refPos, Vec3d outgoingDir) {
		Vec3d uAxis = longAxisFor(alongX, toward);
		Vec3d wAxis = uAxis.crossProduct(new Vec3d(0.0, 1.0, 0.0)).normalize();
		Vec3d dir = horizontalLook(outgoingDir);
		if (dir.lengthSquared() < 1.0e-8) {
			dir = uAxis;
		}
		Vec3d rel = refPos.subtract(tableCenter);
		double u0 = rel.dotProduct(uAxis);
		double w0 = rel.dotProduct(wAxis);
		double du = Math.max(0.20, dir.dotProduct(uAxis));
		double dw = dir.dotProduct(wAxis);

		double distNet = MathHelper.clamp(-u0 / du, 0.25, 6.00);
		double tEndU = (TABLE_HALF_ALONG - u0) / du;
		double tEndW = Double.POSITIVE_INFINITY;
		if (Math.abs(dw) > 1.0e-5) {
			double halfW = TABLE_HALF_ACROSS - 0.12;
			double boundW = dw > 0.0 ? halfW : -halfW;
			double sideHit = (boundW - w0) / dw;
			if (sideHit > distNet + 0.35) {
				tEndW = sideHit;
			}
		}
		double distFar = Math.max(distNet + 0.80, Math.min(tEndU, tEndW));
		return new double[]{distNet, distFar};
	}

	public static Vec3d longAxisFor(boolean alongX, Vec3d toward) {
		Vec3d axis = alongX ? new Vec3d(1.0, 0.0, 0.0) : new Vec3d(0.0, 0.0, 1.0);
		return axis.dotProduct(toward) >= 0.0 ? axis : axis.multiply(-1.0);
	}

	/** 寻找击球者身边最相关的球（优先来球与活跃移动中的球，避免地面闲置球抢占判定）。 */
	public static PingPongBallEntity findPrimaryBall(World world, LivingEntity player, Vec3d toward) {
		if (world == null || player == null) {
			return null;
		}
		Box search = player.getBoundingBox().expand(9.5);
		List<PingPongBallEntity> balls = world.getEntitiesByClass(PingPongBallEntity.class, search, b -> true);
		PingPongBallEntity best = null;
		double bestScore = Double.MAX_VALUE;
		Vec3d eye = player.getEyePos();
		for (PingPongBallEntity ball : balls) {
			Vec3d rel = ball.getPos().add(0.0, PingPongPhysics.BALL_RADIUS, 0.0).subtract(eye);
			double distSq = rel.lengthSquared();
			double forwardDot = rel.dotProduct(toward);
			Vec3d vel = ball.getVelocity();
			double speedSq = vel.lengthSquared();
			boolean approaching = vel.dotProduct(toward) < -0.025;
			double penalty = forwardDot < -0.6 ? 18.0 : 0.0;
			if (ball.isAwaitingServe()) {
				penalty -= 12.0;
			} else if (approaching) {
				penalty -= 10.0;
			} else if (speedSq > 0.0025) {
				penalty -= 4.0;
			} else {
				penalty += 8.0;
			}
			double score = distSq + penalty;
			if (score < bestScore) {
				bestScore = score;
				best = ball;
			}
		}
		return best;
	}

	/** 找球台：返回最近整张球台的某块方块坐标（优先台面中心），附近没台子返回 null。 */
	public static BlockPos findTable(World world, Vec3d from) {
		if (world == null || from == null) {
			return null;
		}
		BlockPos origin = BlockPos.ofFloored(from);
		BlockPos best = null;
		double bestDistance = Double.MAX_VALUE;

		for (BlockPos pos : BlockPos.iterateOutwards(origin, 10, 3, 10)) {
			BlockState state = world.getBlockState(pos);
			if (!state.isOf(ModBlocks.PINGPONG_TABLE)) {
				continue;
			}
			Vec3d center = centerOf(world, pos);
			double distance = center.squaredDistanceTo(from);
			if (distance < bestDistance) {
				bestDistance = distance;
				best = pos.toImmutable();
			}
		}
		return best;
	}

	/** 给定球台方块，算出整张 3×4 球台台面的精确几何中心。 */
	public static Vec3d centerOf(World world, BlockPos blockPos) {
		if (world == null || blockPos == null) {
			return Vec3d.ZERO;
		}
		BlockState state = world.getBlockState(blockPos);
		if (state.isOf(ModBlocks.PINGPONG_TABLE)) {
			return PingPongTableBlock.tableCenter(blockPos, state);
		}
		return centerOf(blockPos);
	}

	/** 兼容无 World 调用的几何中心。 */
	public static Vec3d centerOf(BlockPos anchor) {
		return new Vec3d(anchor.getX() + 0.5, anchor.getY() + PingPongTableBlock.TOP_Y, anchor.getZ() + 0.5);
	}

	/** 台面中心 → 玩家的水平单位向量；玩家站在台子正中时返回 Vec3d.ZERO。 */
	public static Vec3d outward(World world, Vec3d playerPos) {
		BlockPos anchor = findTable(world, playerPos);
		if (anchor == null) {
			return Vec3d.ZERO;
		}
		return outwardFrom(centerOf(world, anchor), playerPos);
	}

	/**
	 * 台面中心 → 玩家的水平单位向量。
	 * 玩家正好站在台子正中（水平距离极小）时返回 ZERO，调用方应退回「按视线」的旧逻辑。
	 */
	public static Vec3d outwardFrom(Vec3d tableCenter, Vec3d playerPos) {
		if (tableCenter == null || playerPos == null) {
			return Vec3d.ZERO;
		}
		Vec3d flat = new Vec3d(playerPos.x - tableCenter.x, 0.0, playerPos.z - tableCenter.z);
		if (flat.lengthSquared() < 1.0e-4) {
			return Vec3d.ZERO;
		}
		return flat.normalize();
	}

	/**
	 * 计算击球点（拍面中心）的世界坐标。
	 *
	 * @param lookUnit 玩家视线单位向量
	 * @param outward  台面中心 → 玩家的水平单位向量（Vec3d.ZERO 表示附近没有球台）
	 * @param hand     当前手型
	 * @param eyePos   玩家眼睛位置
	 */
	public static Vec3d paddlePoint(Vec3d eyePos, Vec3d lookUnit, Vec3d outward, PlayerHand hand) {
		return paddlePoint(eyePos, lookUnit, outward, hand, 0.0);
	}

	/**
	 * 计算击球点（拍面中心）的世界坐标，可带**引拍进度**（需求 12）。
	 *
	 * <h3>为什么击球点会随引拍变化</h3>
	 * 现实里引拍不是"把手往后一收"这么简单：正手引拍时，前臂以**肘关节**为圆心向后下方画圆，
	 * 于是击球点同时**后移、下沉、并绕着肘划弧**；反手引拍幅度小得多，而且更偏"贴身往后带"。
	 * 这条直接决定"你引拍到什么程度，球拍就出现在哪里"，所以必须参与命中判定，
	 * 否则视觉上拍子在身后、判定却还在身前，玩家会觉得"明明够到了却没打到"。
	 *
	 * <pre>
	 * 正手：以肘为圆心、半径 0.45 格，圆弧 0° → 70°，整体后移 0.25·p、下沉 0.18·p
	 * 反手：半径 0.28 格，圆弧 0° → 40°，后移 0.12·p、下沉 0.10·p
	 * </pre>
	 *
	 * @param windUp 引拍进度 0~1（= 蓄力比例；0 表示没引拍，击球点在准备位置）
	 */
	public static Vec3d paddlePoint(Vec3d eyePos, Vec3d lookUnit, Vec3d outward, PlayerHand hand, double windUp) {
		return paddlePoint(eyePos, lookUnit, outward, hand, windUp, false);
	}

	/**
	 * 完整版：带引拍圆弧（需求 12）与台内伸手（需求 19）。
	 *
	 * @param inTable 是否处于台内（由 {@link #inTable(World, Vec3d)} 判定后传入）
	 */
	public static Vec3d paddlePoint(Vec3d eyePos, Vec3d lookUnit, Vec3d outward, PlayerHand hand, double windUp,
									boolean inTable) {
		// 侧向：水平垂直于「我 → 台子中心」方向的那根轴。
		// radial 指向玩家（背离球台），取 radial 与竖直轴的叉积得到玩家的右手方向。
		Vec3d side = outward.lengthSquared() < 1.0e-8
				? rightOfLook(lookUnit)
				: new Vec3d(0.0, 1.0, 0.0).crossProduct(outward).normalize();

		double sideSign = hand == PlayerHand.FOREHAND ? 1.0 : -1.0;
		// 没有球台时 radial 为零，退化成「拍面在视线前方」，至少不朝身后挥
		Vec3d forward = outward.lengthSquared() < 1.0e-8 ? horizontalLook(lookUnit) : outward.multiply(-1.0);

		double p = Math.max(0.0, Math.min(1.0, windUp));
		double backOut;
		double drop;
		double sideOut = SIDE_OUT * sideSign;
		if (hand == PlayerHand.FOREHAND) {
			// 以肘为圆心的圆弧：角度越大，拍子越靠后越靠下；同时肘本身也往后带一点
			double angle = Math.toRadians(70.0 * p);
			backOut = ELBOW_BACK * p + FOREHAND_ARC_RADIUS * Math.sin(angle);
			drop = PADDLE_HEIGHT - FOREHAND_ARC_RADIUS * (1.0 - Math.cos(angle)) * 0.6;
			sideOut += FOREHAND_ARC_RADIUS * Math.sin(angle) * 0.35 * sideSign;  // 绕肘的侧向摆动（让动作看得出是画圈）
		} else {
			// 反手：贴身往后带，幅度小很多
			double angle = Math.toRadians(40.0 * p);
			backOut = BACKHAND_BACK * p + BACKHAND_ARC_RADIUS * Math.sin(angle);
			drop = PADDLE_HEIGHT - BACKHAND_ARC_RADIUS * (1.0 - Math.cos(angle)) * 0.5;
			sideOut -= BACKHAND_ARC_RADIUS * Math.sin(angle) * 0.15 * sideSign;
		}

		// 【需求 19】台内：眼到台缘很近时，手臂要往台内多伸一点。
		double reach = inTable ? IN_TABLE_REACH : 0.0;

		return eyePos
				.add(forward.multiply(FORWARD - backOut + reach))
				.add(side.multiply(sideOut))
				.add(0.0, drop, 0.0);
	}

	/** 台内伸手最大量（格）：球改小后增大前伸覆盖台内近网短球 */
	public static final double IN_TABLE_REACH = 0.45;

	/** 计算空间点到球上一帧飞行线段的最近距离（防止小球高速挥拍时在帧间穿拍而过）。 */
	public static double distToSegment(Vec3d point, Vec3d segStart, Vec3d segEnd) {
		Vec3d ab = segEnd.subtract(segStart);
		double lenSq = ab.lengthSquared();
		if (lenSq < 1.0e-8) {
			return point.distanceTo(segEnd);
		}
		double t = MathHelper.clamp(point.subtract(segStart).dotProduct(ab) / lenSq, 0.0, 1.0);
		return point.distanceTo(segStart.add(ab.multiply(t)));
	}

	/**
	 * 是否处于「台内」位置（需求 19）：玩家离最近台缘的水平距离小于 {@link #IN_TABLE_DISTANCE}。
	 *
	 * 台内搓球时身体要往台内前倾、手臂也要向球伸出去 —— 渲染层按这个标志改姿态，
	 * 命中判定也据此把击球点往前送一点。
	 */
	public static boolean inTable(World world, Vec3d playerPos) {
		BlockPos anchor = findTable(world, playerPos);
		if (anchor == null) {
			return false;
		}
		BlockState state = world.getBlockState(anchor);
		boolean alongX = state.isOf(ModBlocks.PINGPONG_TABLE) ? state.get(PingPongTableBlock.ALONG_X) : true;
		Vec3d center = centerOf(world, anchor);
		// 台子是 5 格长 × 3 格宽（半长 2.5、半宽 1.5），按实际朝向取玩家到台面外接矩形的水平距离
		double halfX = alongX ? TABLE_HALF_ALONG : TABLE_HALF_ACROSS;
		double halfZ = alongX ? TABLE_HALF_ACROSS : TABLE_HALF_ALONG;
		double dx = Math.abs(playerPos.x - center.x);
		double dz = Math.abs(playerPos.z - center.z);
		double outsideX = Math.max(0.0, dx - halfX);
		double outsideZ = Math.max(0.0, dz - halfZ);
		double outside = Math.sqrt(outsideX * outsideX + outsideZ * outsideZ);
		return outside < IN_TABLE_DISTANCE;
	}

	/**
	 * 出球方向：
	 * - 有球台：主要朝球台对面的那一侧（-outward），再按视线做修正 ——
	 *   这样「跟球视角」下即便视线锁在球上，打出去的球依然是朝对面半台的；
	 * - 没球台：退回原来的「按视线」，保持自由练习时的手感。
	 */
	public static Vec3d hitDirection(Vec3d lookUnit, Vec3d outward) {
		if (outward.lengthSquared() < 1.0e-8) {
			return lookUnit.normalize();
		}
		Vec3d toward = outward.multiply(-1.0);
		Vec3d horizontalLook = horizontalLook(lookUnit);
		// 视线本来就在球的水平方向上，混一点保证「指向哪儿打到哪儿」的手感
		Vec3d mixed = horizontalLook.lengthSquared() < 1.0e-8
				? toward
				: toward.multiply(0.60).add(horizontalLook.multiply(0.40));
		return mixed.normalize();
	}

	/** 水平朝向球台中心的单位向量；正好在台子正上方时返回 ZERO。 */
	public static Vec3d towardTable(World world, Vec3d playerPos) {
		return outward(world, playerPos).multiply(-1.0);
	}

	/**
	 * 根据实时「玩家位置 + 球台位置 + 球位置」确定击球后球的水平飞行方向。
	 *
	 * <p>优先顺着「人 → 球」的相对指向并锁定对面球台目标半区，保证玩家在台前任意位置击球都能自然飞向对方球台。
	 */
	public static Vec3d hitDirection(SpatialContext ctx) {
		if (ctx == null) {
			return new Vec3d(1.0, 0.0, 0.0);
		}
		if (!ctx.hasTable) {
			return ctx.hasBall && ctx.playerToBall.x * ctx.playerToBall.x + ctx.playerToBall.z * ctx.playerToBall.z > 0.04
					? horizontalLook(ctx.playerToBall).multiply(0.45).add(horizontalLook(ctx.playerLook).multiply(0.55)).normalize()
					: ctx.playerLook.normalize();
		}
		Vec3d axis = longAxisFor(ctx.tableAlongX, ctx.toward);
		Vec3d oppTarget = ctx.tableCenter.add(axis.multiply(TABLE_HALF_ALONG * 0.52));
		Vec3d toOpp = ctx.hasBall ? horizontalLook(oppTarget.subtract(ctx.ballPos)) : axis;
		if (toOpp.lengthSquared() < 1.0e-8) {
			toOpp = axis;
		}
		Vec3d relHoriz = ctx.hasBall ? horizontalLook(ctx.playerToBall) : Vec3d.ZERO;
		Vec3d lookHoriz = horizontalLook(ctx.playerLook);
		Vec3d blended = toOpp.multiply(0.68);
		if (relHoriz.lengthSquared() > 1.0e-8 && relHoriz.dotProduct(axis) > -0.25) {
			blended = blended.add(relHoriz.multiply(0.18));
		}
		if (lookHoriz.lengthSquared() > 1.0e-8 && lookHoriz.dotProduct(axis) > -0.1) {
			blended = blended.add(lookHoriz.multiply(0.14));
		}
		Vec3d flat = horizontalLook(blended);
		if (flat.lengthSquared() < 1.0e-8 || flat.dotProduct(axis) < 0.25) {
			return axis;
		}
		return flat;
	}

	/** 在对方半台随机选取一个合法落点（供 > 1 格宽松命中随机上台使用）。 */
	public static Vec3d randomTableTarget(SpatialContext ctx, Random rng) {
		Vec3d axis = ctx.hasTable ? longAxisFor(ctx.tableAlongX, ctx.toward) : horizontalLook(ctx.playerLook);
		if (axis.lengthSquared() < 1.0e-8) {
			axis = new Vec3d(1.0, 0.0, 0.0);
		}
		Vec3d side = axis.crossProduct(new Vec3d(0.0, 1.0, 0.0)).normalize();
		if (ctx.hasTable) {
			double along = 0.55 + rng.nextDouble() * (TABLE_HALF_ALONG - 0.90);
			double across = (rng.nextDouble() * 2.0 - 1.0) * (TABLE_HALF_ACROSS - 0.35);
			return ctx.tableCenter.add(axis.multiply(along)).add(side.multiply(across));
		}
		double dist = 3.2 + rng.nextDouble() * 1.4;
		double across = (rng.nextDouble() * 2.0 - 1.0) * 0.9;
		return ctx.playerPos.add(axis.multiply(dist)).add(side.multiply(across));
	}

	/** 计算点到 3×5 球台外接矩形的水平距离（在球台范围内返回 0）。 */
	public static double distanceOutsideTable(Vec3d tableCenter, boolean alongX, Vec3d pos) {
		if (tableCenter == null || pos == null) {
			return 0.0;
		}
		double halfX = alongX ? TABLE_HALF_ALONG : TABLE_HALF_ACROSS;
		double halfZ = alongX ? TABLE_HALF_ACROSS : TABLE_HALF_ALONG;
		double dx = Math.abs(pos.x - tableCenter.x);
		double dz = Math.abs(pos.z - tableCenter.z);
		double outsideX = Math.max(0.0, dx - halfX);
		double outsideZ = Math.max(0.0, dz - halfZ);
		return Math.hypot(outsideX, outsideZ);
	}

	/**
	 * 根据击球者到球台的水平距离动态调整最大球速：
	 * 近台/中台（距台缘 <= 1.8 格）维持原上限 0.78 不变；远台时平滑提高上限以保证球有能力上台。
	 */
	public static double effectiveMaxHitSpeed(SpatialContext ctx) {
		double base = PingPongBallEntity.MAX_HIT_SPEED;
		if (ctx == null || !ctx.hasTable) {
			return base;
		}
		double outside = distanceOutsideTable(ctx.tableCenter, ctx.tableAlongX, ctx.playerPos);
		if (outside <= 1.8) {
			return base;
		}
		return base + MathHelper.clamp((outside - 1.8) * 0.085, 0.0, 0.44);
	}

	/** 远台距离球速增益倍率（近/中台恒为 1.0）。 */
	public static double farDistanceSpeedScale(SpatialContext ctx) {
		if (ctx == null || !ctx.hasTable) {
			return 1.0;
		}
		double outside = distanceOutsideTable(ctx.tableCenter, ctx.tableAlongX, ctx.playerPos);
		if (outside <= 1.8) {
			return 1.0;
		}
		return 1.0 + MathHelper.clamp((outside - 1.8) * 0.075, 0.0, 0.40);
	}

	/** 自动联合求解结果（包含最佳拍面前倾角、最佳变线侧偏、推荐击球力度）。 */
	public static final class AutoAimResult {
		public final double tilt;
		public final double sideTilt;
		public final double power;

		public AutoAimResult(double tilt, double sideTilt, double power) {
			this.tilt = tilt;
			this.sideTilt = sideTilt;
			this.power = power;
		}
	}

	/**
	 * 自动模式（#9）：根据来球位置、速度、玩家站位与球台几何，按开关联合求解「前倾角 + 力度 + 侧偏」。
	 */
	public static AutoAimResult solveAutoAim(SpatialContext ctx, StrokeType stroke,
											 double userPower, double userTilt, double userSide,
											 int strafeDir, boolean allowTilt, boolean allowSide,
											 boolean allowPower, double speedMultiplier) {
		double clampedPower = MathHelper.clamp(userPower, 0.0, 1.0);
		double clampedTilt = MathHelper.clamp(userTilt, -1.0, 1.0);
		double effectiveSide = allowSide ? MathHelper.clamp(strafeDir, -1.0, 1.0) : MathHelper.clamp(userSide, -1.0, 1.0);
		if (ctx == null || stroke == null || ctx.isServe) {
			return new AutoAimResult(clampedTilt, effectiveSide, clampedPower);
		}
		if (!allowTilt && !allowPower) {
			return new AutoAimResult(clampedTilt, effectiveSide, clampedPower);
		}

		Vec3d baseForward = hitDirection(ctx);
		Vec3d deflectedForward = deflectHorizontal(baseForward, effectiveSide);
		StrokeType.Basis basis = StrokeType.Basis.of(baseForward);
		Vec3d incomingV = ctx.hasBall ? ctx.ballVelocity : new Vec3d(-0.30, -0.04, 0.0);
		Vec3d incomingSpin = ctx.hasBall ? ctx.ballSpin : Vec3d.ZERO;
		double tableTopY = ctx.hasTable ? ctx.tableCenter.y : PingPongTableBlock.TOP_Y;
		double netX = ctx.distToNet;
		double farX = ctx.distToFarEdge;
		if (ctx.hasTable) {
			double[] range = oppositeTableRange(ctx, deflectedForward);
			netX = range[0];
			farX = range[1];
		}

		double diffScale = MathHelper.clamp(speedMultiplier, 0.55, 1.45) * farDistanceSpeedScale(ctx);
		double maxSpeed = effectiveMaxHitSpeed(ctx);
		double targetFrac = (stroke.isPush() || stroke.isChop()) ? 0.44 : 0.60;
		double targetLand = netX + (farX - netX) * targetFrac;
		double aimPitchTerm = ctx.playerLook.y < -0.99 ? 0.0
				: (-Math.toDegrees(Math.asin(MathHelper.clamp(ctx.playerLook.y, -1.0, 1.0))) * PingPongBallEntity.AIM_PITCH_WEIGHT);
		// ctx.ballPos 为碰撞箱中心（getY + 0.10），允许低于台面的下沉来球保留真实高度以正确拉高上台
		double ballBottomY = ctx.hasBall ? Math.max(tableTopY - 0.65, ctx.ballPos.y - 0.10) : (tableTopY + 0.23);

		double[] powers = allowPower ? new double[]{0.26, 0.38, 0.50, 0.62, 0.74, 0.88} : new double[]{clampedPower};
		int tiltSteps = allowTilt ? 28 : 0;

		double bestTilt = clampedTilt;
		double bestPower = clampedPower;
		double bestScore = Double.MAX_VALUE;
		double fallbackTilt = clampedTilt;
		double fallbackPower = clampedPower;
		double fallbackScore = Double.MAX_VALUE;

		for (double candPower : powers) {
			double minOutSpeed = stroke.isPush()
					? (0.20 + 0.16 * candPower)
					: Math.min(maxSpeed, 0.36 + 0.14 * candPower);
			for (int i = 0; i <= tiltSteps; i++) {
				double candidateTilt = allowTilt ? (-1.0 + i * (2.0 / tiltSteps)) : clampedTilt;
				double tiltOffset = -candidateTilt * PingPongBallEntity.PLAYER_TILT_MAX_DEGREES + aimPitchTerm;
				Vec3d normal = stroke.worldNormal(basis, tiltOffset);
				Vec3d swing = stroke.worldSwing(basis, stroke.isBackhand() ? -3.5 : 3.5);
				PingPongContact.Result res = PingPongContact.hit(
						incomingV, incomingSpin,
						PingPongPhysics.BALL_RADIUS, PingPongPhysics.MASS, PingPongPhysics.INERTIA,
						normal, swing, stroke.swingSpeed, candPower, stroke.surface);
				double tiltSpeedScale = MathHelper.clamp(1.0 + candidateTilt * PingPongBallEntity.TILT_SPEED_COUPLING, 0.78, 1.25);
				double speed = MathHelper.clamp(res.velocity().length() * tiltSpeedScale * diffScale,
						minOutSpeed * Math.min(1.0, diffScale), maxSpeed);
				double elevDeg = PingPongBallEntity.launchElevationDegrees(stroke, candidateTilt, candPower);
				double elevRad = Math.toRadians(elevDeg);
				Vec3d spin = PingPongBallEntity.adjustStrokeSpin(stroke, res.spin(), basis, candidateTilt, candPower);

				double land = simulateLanding(ballBottomY, tableTopY, speed, elevRad, spin, deflectedForward, netX, farX, true);
				if (!Double.isNaN(land)) {
					double score = Math.abs(land - targetLand) + Math.abs(candidateTilt) * 0.04;
					if (elevDeg > 28.0) {
						score += (elevDeg - 28.0) * 0.08;
					}
					if (allowPower) {
						score += Math.abs(candPower - clampedPower) * 0.08;
					}
					if (score < bestScore) {
						bestScore = score;
						bestTilt = candidateTilt;
						bestPower = candPower;
					}
				} else {
					double anyLand = simulateLanding(ballBottomY, tableTopY, speed, elevRad, spin, deflectedForward, netX, farX, false);
					if (!Double.isNaN(anyLand)) {
						double score = Math.abs(anyLand - targetLand);
						if (score < fallbackScore) {
							fallbackScore = score;
							fallbackTilt = candidateTilt;
							fallbackPower = candPower;
						}
					}
				}
			}
		}
		return bestScore < Double.MAX_VALUE
				? new AutoAimResult(bestTilt, effectiveSide, bestPower)
				: new AutoAimResult(fallbackTilt, effectiveSide, fallbackPower);
	}

	private static Vec3d deflectHorizontal(Vec3d forward, double side) {
		Vec3d flat = horizontalLook(forward);
		if (flat.lengthSquared() < 1.0e-8) {
			return new Vec3d(1.0, 0.0, 0.0);
		}
		double deflectDegrees = MathHelper.clamp(side, -1.0, 1.0) * PingPongBallEntity.PLAYER_SIDE_MAX_DEGREES;
		if (Math.abs(deflectDegrees) < 1.0e-4) {
			return flat;
		}
		double rad = Math.toRadians(deflectDegrees);
		return new Vec3d(
				flat.x * Math.cos(rad) - flat.z * Math.sin(rad),
				0.0,
				flat.x * Math.sin(rad) + flat.z * Math.cos(rad)).normalize();
	}

	/**
	 * 自动模式：击球前预判并求解最适合稳健过网并落到对方半台的最佳拍面前倾角 {@code tilt ∈ [-1, 1]}。
	 */
	public static double solveAutoTilt(SpatialContext ctx, StrokeType stroke, double power) {
		return solveAutoTilt(ctx, stroke, power, 1.0);
	}

	/**
	 * 自动模式：按指定球速倍率预判并求解最适合稳健过网并落到对方半台的最佳拍面前倾角 {@code tilt ∈ [-1, 1]}。
	 */
	public static double solveAutoTilt(SpatialContext ctx, StrokeType stroke, double power, double speedMultiplier) {
		return solveAutoAim(ctx, stroke, power, 0.0, 0.0, 0, true, false, false, speedMultiplier).tilt;
	}

	private static double simulateLanding(double contactY, double tableTopY, double speed, double elevRad, Vec3d spin,
											Vec3d forward, double netX, double farX, boolean strictBounds) {
		double vx = speed * Math.cos(elevRad);
		double vy = speed * Math.sin(elevRad);
		Vec3d flat = horizontalLook(forward);
		Vec3d topAxis = new Vec3d(0.0, 1.0, 0.0).crossProduct(flat).normalize();
		double backspinRate = -spin.dotProduct(topAxis);
		double startX = PingPongBallEntity.PADDLE_HIT_NUDGE * Math.cos(elevRad);
		double x = startX;
		double y = contactY + PingPongBallEntity.PADDLE_HIT_NUDGE * Math.sin(elevRad) + PingPongBallEntity.PADDLE_HIT_LIFT;
		double netTop = tableTopY + PingPongTableBlock.NET_HEIGHT;
		double netFrontX = Math.max(x + 0.01, netX - 0.15);
		double netBackX = Math.max(netFrontX + 0.01, netX + 0.04);
		double ownEndX = netX > TABLE_HALF_ALONG + 0.25 ? Math.max(startX + 0.14, netX - TABLE_HALF_ALONG - 0.10) : Double.NaN;
		double maxApexY = Math.max(contactY + 0.28, tableTopY + (strictBounds ? 0.90 : 1.15));
		boolean checkedFront = false;
		boolean crossedNet = false;
		double reqNetClear = strictBounds ? 0.10 : 0.03;
		for (int t = 0; t < 240; t++) {
			double prevX = x;
			double prevY = y;
			double mx = PingPongPhysics.MAGNUS_COEFFICIENT * (-backspinRate * vy);
			double my = PingPongPhysics.MAGNUS_COEFFICIENT * (backspinRate * vx);
			vx += mx;
			vy += -PingPongPhysics.GRAVITY + my;
			double spd = Math.hypot(vx, vy);
			double drag = MathHelper.clamp(1.0 - (PingPongPhysics.DRAG_LINEAR + PingPongPhysics.DRAG_QUADRATIC * spd), 0.75, 1.0);
			vx *= drag;
			vy *= drag;
			backspinRate *= PingPongPhysics.SPIN_DECAY;
			x += vx;
			y += vy;
			if (y > maxApexY) {
				return Double.NaN;
			}
			if (strictBounds && !Double.isNaN(ownEndX) && x >= ownEndX && x < netFrontX && y <= tableTopY + 0.01) {
				return Double.NaN;
			}
			if (!checkedFront && x >= netFrontX) {
				double frac = Math.abs(x - prevX) > 1.0e-6 ? MathHelper.clamp((netFrontX - prevX) / (x - prevX), 0.0, 1.0) : 1.0;
				double yFront = MathHelper.lerp(frac, prevY, y);
				if (yFront <= netTop + reqNetClear) {
					return Double.NaN;
				}
				checkedFront = true;
			}
			if (!crossedNet && x >= netBackX) {
				double frac = Math.abs(x - prevX) > 1.0e-6 ? MathHelper.clamp((netBackX - prevX) / (x - prevX), 0.0, 1.0) : 1.0;
				double yBack = MathHelper.lerp(frac, prevY, y);
				if (yBack <= netTop + reqNetClear) {
					return Double.NaN;
				}
				crossedNet = true;
			}
			if (crossedNet && y <= tableTopY && vy < 0.0) {
				if (!strictBounds) {
					return x;
				}
				return (x > netX + 0.10 && x < farX - 0.12) ? x : Double.NaN;
			}
			if (y < tableTopY - 2.0 || (strictBounds && x > farX + 1.0)) {
				return Double.NaN;
			}
		}
		return Double.NaN;
	}

	/**
	 * 自动模式判断正反手：结合球台主轴方向与来球速度落点预判，提前在身前分出正反手。
	 *
	 * <p>当来球朝己方飞来时，按到达击球平面前的预判位置计算左右偏移（避免球还在对半台对角线时
	 * 迟迟不换手）；己方刚击出且飞向对半台的远去球则保持当前手型直到对手回球。</p>
	 */
	public static PlayerHand detectAutoHand(World world, LivingEntity player, PlayerHand current) {
		PlayerHand fallback = current != null ? current : PlayerHand.FOREHAND;
		if (world == null || player == null) {
			return fallback;
		}
		BlockPos anchor = findTable(world, player.getPos());
		Vec3d toward;
		if (anchor != null) {
			Vec3d tableCenter = centerOf(world, anchor);
			Vec3d outwardDir = outwardFrom(tableCenter, player.getPos());
			Vec3d toTable = outwardDir.lengthSquared() < 1.0e-8
					? horizontalLook(player.getRotationVec(1.0F))
					: outwardDir.multiply(-1.0);
			BlockState state = world.getBlockState(anchor);
			boolean alongX = !state.isOf(ModBlocks.PINGPONG_TABLE) || state.get(PingPongTableBlock.ALONG_X);
			Vec3d longAxis = longAxisFor(alongX, toTable);
			Vec3d sideAxis = longAxis.crossProduct(new Vec3d(0.0, 1.0, 0.0)).normalize();
			Vec3d relTable = player.getPos().subtract(tableCenter);
			toward = Math.abs(relTable.dotProduct(longAxis)) >= Math.abs(relTable.dotProduct(sideAxis)) * 0.85
					? longAxis
					: toTable;
		} else {
			toward = horizontalLook(player.getRotationVec(1.0F));
		}
		if (toward.lengthSquared() < 1.0e-8) {
			return fallback;
		}
		Vec3d right = toward.crossProduct(new Vec3d(0.0, 1.0, 0.0));
		if (right.lengthSquared() < 1.0e-8) {
			return fallback;
		}
		right = right.normalize();
		if (player.getMainArm() == Arm.LEFT) {
			right = right.multiply(-1.0);
		}

		PingPongBallEntity best = findPrimaryBall(world, player, toward);
		if (best == null) {
			return fallback;
		}

		Vec3d ballPos = best.getPos();
		Vec3d vel = best.getVelocity();
		Vec3d hitPlane = player.getPos().add(toward.multiply(FORWARD));
		double distToHitPlane = hitPlane.subtract(ballPos).dotProduct(toward.multiply(-1.0));
		double approachSpeed = -vel.dotProduct(toward);
		Vec3d refPos = ballPos;
		if (approachSpeed > 0.04 && distToHitPlane > 0.0) {
			double tAhead = MathHelper.clamp(distToHitPlane / approachSpeed, 0.0, 8.0);
			refPos = ballPos.add(vel.x * tAhead, 0.0, vel.z * tAhead);
		} else if (approachSpeed < -0.10 && distToHitPlane > 1.2) {
			return fallback;
		}

		double lateral = refPos.subtract(player.getPos()).dotProduct(right);
		final double hysteresis = 0.05;
		if (current == PlayerHand.BACKHAND) {
			return lateral > AUTO_HAND_SHIFT + hysteresis ? PlayerHand.FOREHAND : PlayerHand.BACKHAND;
		}
		return lateral < AUTO_HAND_SHIFT - hysteresis ? PlayerHand.BACKHAND : PlayerHand.FOREHAND;
	}

	private static Vec3d horizontalLook(Vec3d look) {
		Vec3d flat = new Vec3d(look.x, 0.0, look.z);
		return flat.lengthSquared() < 1.0e-6 ? Vec3d.ZERO : flat.normalize();
	}

	private static Vec3d rightOfLook(Vec3d look) {
		Vec3d flat = horizontalLook(look);
		if (flat == Vec3d.ZERO) {
			return new Vec3d(1.0, 0.0, 0.0);
		}
		// 右方向 = 前向 × 上方向（右手系）
		return flat.crossProduct(new Vec3d(0.0, 1.0, 0.0)).normalize();
	}
}
