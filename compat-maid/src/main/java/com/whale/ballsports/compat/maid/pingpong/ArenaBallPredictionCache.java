package com.whale.ballsports.compat.maid.pingpong;

import com.whale.ballsports.compat.maid.MaidBallSportsTask;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.whale.ballsports.sport.pingpong.entity.PingPongBallEntity;
import com.whale.ballsports.sport.pingpong.item.MaidPingPongPaddleItem;
import com.whale.ballsports.core.match.ScoreboardBlockEntity;
import com.whale.ballsports.sport.pingpong.physics.PingPongPhysics;
import com.whale.ballsports.sport.pingpong.physics.TableGeometry;
import net.minecraft.entity.Entity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 10v10 / 无规则巨型球台共享弹道预测、多接球手协同指派与全场动态补位计算器。
 *
 * <p>同一回合每次击球或落台弹跳仅计算一次弹道并选出距预测落点最近的 3 名接球女仆全力冲刺；
 * 其余队友根据实时球位、攻防态势以及 2.5~3.5 格软排斥（Separation）全场动态联动补位。</p>
 */
public final class ArenaBallPredictionCache {

	public static final class Prediction {
		public final long stamp;
		public final long computedTick;
		public final Vec3d interceptPos;
		public final UUID primaryAssignee;
		public final UUID secondaryAssignee;
		public final UUID tertiaryAssignee;
		public final boolean allowOnTableRescue;

		public Prediction(long stamp, long computedTick, Vec3d interceptPos,
						  UUID primaryAssignee, UUID secondaryAssignee, UUID tertiaryAssignee,
						  boolean allowOnTableRescue) {
			this.stamp = stamp;
			this.computedTick = computedTick;
			this.interceptPos = interceptPos;
			this.primaryAssignee = primaryAssignee;
			this.secondaryAssignee = secondaryAssignee;
			this.tertiaryAssignee = tertiaryAssignee;
			this.allowOnTableRescue = allowOnTableRescue;
		}

		public boolean isAssigned(UUID uuid) {
			if (uuid == null) {
				return false;
			}
			return uuid.equals(this.primaryAssignee)
					|| uuid.equals(this.secondaryAssignee)
					|| uuid.equals(this.tertiaryAssignee);
		}
	}

	private static final ConcurrentHashMap<UUID, Prediction> CACHE = new ConcurrentHashMap<UUID, Prediction>();

	private ArenaBallPredictionCache() {
	}

	public static void clear() {
		CACHE.clear();
	}

	/**
	 * 计算生成与基础开局散开站位（10v10 为宽松双线展开，多人时自动按行扩展）。
	 */
	public static Vec3d computeArenaGridSpot(TableGeometry.TableSpec table, int sideSign, int slotIndex, int teamSize) {
		Vec3d uAxis = table.alongX ? new Vec3d(1.0, 0.0, 0.0) : new Vec3d(0.0, 0.0, 1.0);
		Vec3d maidAxis = uAxis.multiply(sideSign);
		Vec3d oppDir = maidAxis.multiply(-1.0);
		Vec3d serverRight = oppDir.crossProduct(new Vec3d(0.0, 1.0, 0.0)).normalize();

		int safeSize = Math.max(1, teamSize);
		int safeIdx = Math.max(0, slotIndex) % safeSize;
		int cols;
		if (safeSize <= 12) {
			cols = Math.max(1, (safeSize + 1) / 2);
		} else {
			cols = Math.max(1, (safeSize + 4) / 5);
		}
		int rows = (safeSize + cols - 1) / cols;
		int row = safeIdx / cols;
		int col = safeIdx % cols;

		double baseBehind = table.halfAlong + (table.isGiant ? 1.55 : 0.85);
		double rowSpacing = safeSize <= 12 ? (table.isGiant ? 2.65 : 1.35) : (table.isGiant ? 1.75 : 1.05);
		double u = baseBehind + row * rowSpacing;

		double spanAcross = Math.max(1.0, table.halfAcross * 2.0 - (table.isGiant ? 1.80 : 0.60));
		double t = cols <= 1 ? 0.5 : (double) col / (double) (cols - 1);
		double halfCellShift = cols > 1 ? (spanAcross / (double) cols) * 0.35 : 0.0;
		double stagger = rows > 1 ? ((row % 2 == 1) ? halfCellShift : -halfCellShift) : 0.0;
		double w = (t - 0.5) * spanAcross + stagger;
		double groundY = table.center.y - table.topY;

		Vec3d p = table.center.add(maidAxis.multiply(u)).add(serverRight.multiply(w));
		return new Vec3d(p.x, groundY, p.z);
	}

	/**
	 * 计算非主要接球女仆的全场动态联动补位点（随球横向移动 + 攻防纵深压上/退守 + 队友 3.2 格软排斥）。
	 */
	public static Vec3d computeDynamicSupportSpot(ServerWorld world, EntityMaid self,
												  TableGeometry.TableSpec table, int maidSideSign,
												  int slotIndex, int teamSize, PingPongBallEntity ball,
												  ScoreboardBlockEntity activeMatch, double groundY) {
		Vec3d uAxis = table.alongX ? new Vec3d(1.0, 0.0, 0.0) : new Vec3d(0.0, 0.0, 1.0);
		Vec3d maidAxis = uAxis.multiply(maidSideSign);
		Vec3d oppDir = maidAxis.multiply(-1.0);
		Vec3d serverRight = oppDir.crossProduct(new Vec3d(0.0, 1.0, 0.0)).normalize();

		int safeSize = Math.max(1, teamSize);
		int safeIdx = Math.max(0, slotIndex) % safeSize;
		int frontCount = (safeSize + 1) / 2;
		boolean isFront = safeIdx < frontCount;
		int lineSize = isFront ? frontCount : Math.max(1, safeSize - frontCount);
		int lineIdx = isFront ? safeIdx : (safeIdx - frontCount);

		double spanAcross = table.isGiant ? (table.halfAcross * 2.0 + 3.0) : (table.halfAcross * 2.0);
		double t = lineSize <= 1 ? 0.5 : (double) lineIdx / (double) (lineSize - 1);
		double baseW = (t - 0.5) * spanAcross + (isFront ? -0.45 : 0.45);

		double ballShiftW = 0.0;
		double depthU;
		if (ball == null) {
			depthU = table.halfAlong + (isFront ? (table.isGiant ? 1.55 : 0.90) : (table.isGiant ? 4.45 : 1.90));
		} else {
			Vec3d bRel = ball.getPos().subtract(table.center);
			double bU = bRel.dotProduct(maidAxis);
			double bW = bRel.dotProduct(serverRight);
			double bVu = ball.getPhysicsVelocity().dotProduct(maidAxis);
			ballShiftW = MathHelper.clamp(bW * 0.44, -table.halfAcross * 0.55, table.halfAcross * 0.55);

			boolean incoming = (bVu > 0.02 || bU > 0.0);
			if (!incoming) {
				// 我方进攻压上姿态：前排紧贴端线压迫、后排保持中距离补位
				depthU = table.halfAlong + (isFront ? (table.isGiant ? 1.15 : 0.75) : (table.isGiant ? 3.55 : 1.65));
			} else {
				// 己方防守退守姿态：按来球速度自适应拉深纵深，覆盖边角大调动
				double speedBoost = MathHelper.clamp(bVu * (table.isGiant ? 2.6 : 1.5), 0.0, table.isGiant ? 5.2 : 1.8);
				depthU = table.halfAlong + (isFront ? (table.isGiant ? 2.15 : 1.05) : (table.isGiant ? 5.65 : 2.35)) + speedBoost;
			}
		}

		double targetW = MathHelper.clamp(baseW + ballShiftW,
				-(table.halfAcross + (table.isGiant ? 7.5 : 1.5)),
				table.halfAcross + (table.isGiant ? 7.5 : 1.5));
		Vec3d rawPos = table.center.add(maidAxis.multiply(depthU)).add(serverRight.multiply(targetW));

		// 轻量队友软排斥（保持 2.5~3.5 格自然间距，杜绝全场动态跑动时扎堆）
		if (world != null && self != null && activeMatch != null && activeMatch.isNoRulesMode()) {
			List<UUID> teamIds = activeMatch.getNoRulesTeamCopy(maidSideSign);
			double sepX = 0.0;
			double sepZ = 0.0;
			double sepRadius = table.isGiant ? 3.2 : 1.8;
			double sepRadiusSq = sepRadius * sepRadius;
			for (int i = 0; i < teamIds.size(); i++) {
				UUID otherId = teamIds.get(i);
				if (otherId.equals(self.getUuid())) {
					continue;
				}
				Entity other = world.getEntity(otherId);
				if (!(other instanceof EntityMaid) || !other.isAlive()) {
					continue;
				}
				double dx = rawPos.x - other.getX();
				double dz = rawPos.z - other.getZ();
				double dSq = dx * dx + dz * dz;
				if (dSq > 1.0e-5 && dSq < sepRadiusSq) {
					double d = Math.sqrt(dSq);
					double strength = (sepRadius - d) * 0.90;
					sepX += (dx / d) * strength;
					sepZ += (dz / d) * strength;
				}
			}
			double sepLen = Math.hypot(sepX, sepZ);
			double maxPush = table.isGiant ? 3.2 : 1.2;
			if (sepLen > maxPush) {
				sepX = (sepX / sepLen) * maxPush;
				sepZ = (sepZ / sepLen) * maxPush;
			}
			rawPos = rawPos.add(sepX, 0.0, sepZ);
		}

		Vec3d finalRel = rawPos.subtract(table.center);
		double safeU = MathHelper.clamp(finalRel.dotProduct(maidAxis),
				table.halfAlong + (table.isGiant ? 0.75 : 0.45),
				table.halfAlong + (table.isGiant ? 18.0 : 5.5));
		double safeW = MathHelper.clamp(finalRel.dotProduct(serverRight),
				-(table.halfAcross + (table.isGiant ? 10.0 : 1.5)),
				table.halfAcross + (table.isGiant ? 10.0 : 1.5));
		Vec3d finalPt = table.center.add(maidAxis.multiply(safeU)).add(serverRight.multiply(safeW));
		return new Vec3d(finalPt.x, groundY, finalPt.z);
	}

	public static Prediction getOrCompute(ServerWorld world, PingPongBallEntity ball,
										  TableGeometry.TableSpec table, int targetSideSign,
										  ScoreboardBlockEntity activeMatch, EntityMaid fallbackMaid) {
		if (world == null || ball == null || table == null) {
			return null;
		}
		long now = world.getTime();
		long stamp = computeStamp(ball, targetSideSign);
		Prediction existing = CACHE.get(ball.getUuid());
		if (existing != null && existing.stamp == stamp && (now - existing.computedTick) < 80L) {
			if (existing.primaryAssignee != null) {
				Entity curPrimary = world.getEntity(existing.primaryAssignee);
				if (curPrimary instanceof EntityMaid && curPrimary.isAlive()
						&& MaidPingPongPaddleItem.isAnyMaidPaddle(((EntityMaid) curPrimary).getMainHandStack())) {
					return existing;
				}
			} else {
				return existing;
			}
		}

		Vec3d uAxis = table.alongX ? new Vec3d(1.0, 0.0, 0.0) : new Vec3d(0.0, 0.0, 1.0);
		Vec3d maidAxis = uAxis.multiply(targetSideSign);
		Vec3d wAxis = uAxis.crossProduct(new Vec3d(0.0, 1.0, 0.0)).normalize();
		double groundY = table.center.y - table.topY;

		Vec3d interceptPos = predictInterceptForSpec(
				ball.getPos(), ball.getPhysicsVelocity(), ball.getSpin(),
				table, maidAxis, wAxis, groundY);

		UUID best1 = null;
		UUID best2 = null;
		UUID best3 = null;
		double d1 = Double.MAX_VALUE;
		double d2 = Double.MAX_VALUE;
		double d3 = Double.MAX_VALUE;

		if (activeMatch != null && activeMatch.isDoublesMode() && activeMatch.getDoublesExpectedHitterUuid() != null) {
			UUID exp = activeMatch.getDoublesExpectedHitterUuid();
			if (activeMatch.assignedSideSign(exp) == targetSideSign) {
				best1 = exp;
			}
		} else if (activeMatch != null && activeMatch.isNoRulesMode()) {
			List<UUID> teamIds = activeMatch.getNoRulesTeamCopy(targetSideSign);
			for (int i = 0; i < teamIds.size(); i++) {
				Entity e = world.getEntity(teamIds.get(i));
				if (!(e instanceof EntityMaid)) {
					continue;
				}
				EntityMaid candidate = (EntityMaid) e;
				if (!candidate.isAlive()
						|| !MaidPingPongPaddleItem.isAnyMaidPaddle(candidate.getMainHandStack())
						|| candidate.getTask() == null
						|| !MaidBallSportsTask.UID.equals(candidate.getTask().getUid())) {
					continue;
				}
				double dSq = candidate.getPos().squaredDistanceTo(interceptPos);
				if (dSq < d1) {
					d3 = d2; best3 = best2;
					d2 = d1; best2 = best1;
					d1 = dSq; best1 = candidate.getUuid();
				} else if (dSq < d2) {
					d3 = d2; best3 = best2;
					d2 = dSq; best2 = candidate.getUuid();
				} else if (dSq < d3) {
					d3 = dSq; best3 = candidate.getUuid();
				}
			}
		} else {
			UUID lastTeamHitter = ball.getLastTeamHitterUuid(targetSideSign);
			double boxSpan = table.isGiant ? 136.0 : 28.0;
			List<EntityMaid> nearby = world.getEntitiesByClass(
					EntityMaid.class,
					Box.of(table.center, boxSpan, 18.0, boxSpan),
					m -> m.isAlive()
							&& MaidPingPongPaddleItem.isAnyMaidPaddle(m.getMainHandStack())
							&& m.getTask() != null
							&& MaidBallSportsTask.UID.equals(m.getTask().getUid()));
			for (int i = 0; i < nearby.size(); i++) {
				EntityMaid candidate = nearby.get(i);
				double uCandidate = candidate.getPos().subtract(table.center).dotProduct(maidAxis);
				if (uCandidate <= 0.25) {
					continue;
				}
				double dSq = candidate.getPos().squaredDistanceTo(interceptPos);
				if (!table.isGiant && lastTeamHitter != null && candidate.getUuid().equals(lastTeamHitter)) {
					// 双打优先轮流由另一名队友接击，避免连续抢击
					dSq += 144.0;
				}
				if (dSq < d1) {
					d3 = d2; best3 = best2;
					d2 = d1; best2 = best1;
					d1 = dSq; best1 = candidate.getUuid();
				} else if (dSq < d2) {
					d3 = d2; best3 = best2;
					d2 = dSq; best2 = candidate.getUuid();
				} else if (dSq < d3) {
					d3 = dSq; best3 = candidate.getUuid();
				}
			}
		}

		if (best1 == null && fallbackMaid != null) {
			best1 = fallbackMaid.getUuid();
		}

		boolean allowOnTableRescue = table.isGiant && interceptPos.y >= (table.center.y - 0.25);
		Prediction created = new Prediction(stamp, now, interceptPos, best1, best2, best3, allowOnTableRescue);
		CACHE.put(ball.getUuid(), created);
		if (CACHE.size() > 64) {
			pruneStale(now);
		}
		return created;
	}

	private static long computeStamp(PingPongBallEntity ball, int targetSideSign) {
		long rev = ball.getMotionRevision() & 0xFFFFFFFFL;
		long side = (targetSideSign + 2L) & 0xFFL;
		long bounce = (ball.getLastBounceSide() + 2L) & 0xFFL;
		long serve = ball.isAwaitingServe() ? 1L : 0L;
		return (rev << 20) | (side << 12) | (bounce << 4) | serve;
	}

	private static void pruneStale(long now) {
		Iterator<Map.Entry<UUID, Prediction>> it = CACHE.entrySet().iterator();
		while (it.hasNext()) {
			if (now - it.next().getValue().computedTick > 200L) {
				it.remove();
			}
		}
	}

	public static Vec3d predictInterceptForSpec(Vec3d pos, Vec3d vel, Vec3d spin,
												TableGeometry.TableSpec table, Vec3d maidAxis, Vec3d wAxis, double groundY) {
		PingPongPhysics.PhysicsScale scale = table.physicsScale();
		Vec3d p = pos;
		Vec3d v = vel;
		Vec3d s = spin;
		double tableTopY = table.center.y;
		double maxEndClearance = table.halfAlong + (table.isGiant ? 18.00 : 5.20);
		double minEndClearance = table.halfAlong + (table.isGiant ? 0.55 : 0.24);
		double sidelineClearance = table.halfAcross + (table.isGiant ? 0.65 : 0.34);
		double startU = pos.subtract(table.center).dotProduct(maidAxis);
		double startW = pos.subtract(table.center).dotProduct(wAxis);
		boolean alreadyBounced = startU > 0.15 && startU <= table.halfAlong + 0.12
				&& Math.abs(startW) <= table.halfAcross + 0.15
				&& pos.y <= tableTopY + (table.isGiant ? 1.25 : 0.45)
				&& vel.y >= -0.04;
		boolean bounced = alreadyBounced;
		double bounceU = startU;
		double bounceW = startW;
		double riseU = bounceU;
		double riseW = bounceW;
		int ticksAfterBounce = 0;
		int maxTicks = table.isGiant ? 120 : 65;

		for (int t = 0; t < maxTicks; t++) {
			Vec3d acc = new Vec3d(0.0, -scale.gravity(), 0.0)
					.add(PingPongPhysics.magnusAcceleration(v, s, scale));
			v = PingPongPhysics.applyAirDrag(v.add(acc), scale);
			s = PingPongPhysics.decaySpin(s, scale);
			p = p.add(v);
			if (bounced) {
				ticksAfterBounce++;
				if (ticksAfterBounce <= 6 || (v.y > 0.0 && p.y <= tableTopY + (table.isGiant ? 1.4 : 0.55))) {
					riseU = p.subtract(table.center).dotProduct(maidAxis);
					riseW = p.subtract(table.center).dotProduct(wAxis);
				}
			}
			if (p.y <= tableTopY && v.y < 0.0) {
				double uHit = p.subtract(table.center).dotProduct(maidAxis);
				double wHit = p.subtract(table.center).dotProduct(wAxis);
				if (uHit >= -table.halfAlong && uHit <= table.halfAlong
						&& Math.abs(wHit) <= table.halfAcross) {
					if (bounced && uHit > 0.0) {
						// 严禁继续模拟违例二跳滚动导致预测点错漂到端线外：在己台二跳前立即收口短球抢点
						break;
					}
					if (!bounced && uHit > 0.0) {
						bounced = true;
						bounceU = uHit;
						bounceW = wHit;
						riseU = uHit;
						riseW = wHit;
						ticksAfterBounce = 0;
					}
					PingPongPhysics.BounceResult br = PingPongPhysics.bounce(
							v, s, new Vec3d(0.0, 1.0, 0.0), PingPongPhysics.Surface.TABLE, scale);
					v = br.velocity();
					s = br.spin();
					p = new Vec3d(p.x, tableTopY + 0.02, p.z);
				}
			}
			double u = p.subtract(table.center).dotProduct(maidAxis);
			double vu = v.dotProduct(maidAxis);
			if (bounced && u >= table.halfAlong + 0.35) {
				double slowThresh = table.isGiant ? 0.45 : 0.24;
				if (vu < slowThresh && v.y <= 0.08 && p.y <= tableTopY + (table.isGiant ? 1.50 : 0.65)) {
					break;
				}
				if (vu >= slowThresh && p.y <= tableTopY + (table.isGiant ? 1.20 : 0.44)
						&& u >= table.halfAlong + (table.isGiant ? 1.80 : 0.85)) {
					break;
				}
			}
			if (u >= maxEndClearance || p.y < groundY - 0.1) {
				break;
			}
		}

		double predU = p.subtract(table.center).dotProduct(maidAxis);
		double predW = p.subtract(table.center).dotProduct(wAxis);
		double vuEnd = v.dotProduct(maidAxis);
		double shortBounceCap = table.isGiant ? table.halfAlong * 0.66 : 1.55;
		double shortPredCap = table.isGiant ? table.halfAlong * 0.90 : 2.25;
		boolean isShortBall = (bounced && bounceU < shortBounceCap && predU < shortPredCap)
				|| (predU > 0.25 && predU < (shortPredCap - 0.20) && vuEnd < 0.35);

		if (isShortBall) {
			double useW = bounced ? bounceW : predW;
			double useU = bounced ? bounceU : predU;
			if (Math.abs(useW) > (table.isGiant ? table.halfAcross * 0.68 : 0.82)
					&& useU < (table.isGiant ? table.halfAlong * 0.82 : 1.85)) {
				double sideW = (useW >= 0.0 ? 1.0 : -1.0) * sidelineClearance;
				double reachU = MathHelper.clamp(useU + 0.45, table.isGiant ? 2.5 : 0.95, minEndClearance);
				Vec3d pt = table.center.add(maidAxis.multiply(reachU)).add(wAxis.multiply(sideW));
				return new Vec3d(pt.x, groundY, pt.z);
			}
			if (table.isGiant && useU < table.halfAlong - 2.4 && Math.abs(useW) < table.halfAcross - 2.2) {
				// 巨型球台台内短球且无法从台外够到：返回台面高度抢点，允许接球女仆临时跃上己方台面救球
				double rescueU = MathHelper.clamp(bounced ? riseU + 0.55 : useU, 1.45, table.halfAlong - 0.75);
				double rescueW = MathHelper.clamp(bounced ? riseW : useW, -(table.halfAcross - 0.60), table.halfAcross - 0.60);
				Vec3d pt = table.center.add(maidAxis.multiply(rescueU)).add(wAxis.multiply(rescueW));
				return new Vec3d(pt.x, tableTopY, pt.z);
			}
			double tightW = MathHelper.clamp(useW, -(table.halfAcross + 0.85), table.halfAcross + 0.85);
			Vec3d pt = table.center.add(maidAxis.multiply(minEndClearance)).add(wAxis.multiply(tightW));
			return new Vec3d(pt.x, groundY, pt.z);
		}

		double depthBoost = vuEnd > 0.22 ? MathHelper.clamp((vuEnd - 0.18) * (table.isGiant ? 4.2 : 3.6), 0.40, table.isGiant ? 5.40 : 1.85) : 0.42;
		double targetU = MathHelper.clamp(predU + depthBoost, table.halfAlong + 0.75, maxEndClearance);
		double targetW = MathHelper.clamp(predW, -(table.halfAcross + (table.isGiant ? 6.5 : 1.45)), table.halfAcross + (table.isGiant ? 6.5 : 1.45));
		Vec3d pt = table.center.add(maidAxis.multiply(targetU)).add(wAxis.multiply(targetW));
		return new Vec3d(pt.x, groundY, pt.z);
	}
}
