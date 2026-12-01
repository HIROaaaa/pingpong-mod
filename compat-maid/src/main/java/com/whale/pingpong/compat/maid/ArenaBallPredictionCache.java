package com.whale.pingpong.compat.maid;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.whale.pingpong.entity.PingPongBallEntity;
import com.whale.pingpong.item.MaidPingPongPaddleItem;
import com.whale.pingpong.match.ScoreboardBlockEntity;
import com.whale.pingpong.physics.PingPongPhysics;
import com.whale.pingpong.util.TableGeometry;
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
 * 50v50 / 巨型球台共享弹道预测与接球指派缓存。
 *
 * <p>同一回合每次击球或落台弹跳仅由首个触发的服务端 tick 计算一次弹道并选出第一/第二接球女仆，
 * 同侧其余 48 名女仆 O(1) 读取缓存并保持网格站位，避免 O(N^2) 物理预测与百人扎堆寻路卡顿。</p>
 */
public final class ArenaBallPredictionCache {

	public static final class Prediction {
		public final long stamp;
		public final long computedTick;
		public final Vec3d interceptPos;
		public final UUID primaryAssignee;
		public final UUID secondaryAssignee;

		public Prediction(long stamp, long computedTick, Vec3d interceptPos,
						  UUID primaryAssignee, UUID secondaryAssignee) {
			this.stamp = stamp;
			this.computedTick = computedTick;
			this.interceptPos = interceptPos;
			this.primaryAssignee = primaryAssignee;
			this.secondaryAssignee = secondaryAssignee;
		}

		public boolean isAssigned(UUID uuid) {
			if (uuid == null) {
				return false;
			}
			return uuid.equals(this.primaryAssignee) || uuid.equals(this.secondaryAssignee);
		}
	}

	private static final ConcurrentHashMap<UUID, Prediction> CACHE = new ConcurrentHashMap<UUID, Prediction>();

	private ArenaBallPredictionCache() {
	}

	public static void clear() {
		CACHE.clear();
	}

	/**
	 * 计算 5×10（按队内人数自适应）错位站位坐标，spawn50v50 与女仆待机回位共用同一套坐标。
	 */
	public static Vec3d computeArenaGridSpot(TableGeometry.TableSpec table, int sideSign, int slotIndex, int teamSize) {
		Vec3d uAxis = table.alongX ? new Vec3d(1.0, 0.0, 0.0) : new Vec3d(0.0, 0.0, 1.0);
		Vec3d maidAxis = uAxis.multiply(sideSign);
		Vec3d oppDir = maidAxis.multiply(-1.0);
		Vec3d serverRight = oppDir.crossProduct(new Vec3d(0.0, 1.0, 0.0)).normalize();

		int safeSize = Math.max(1, teamSize);
		int safeIdx = Math.max(0, slotIndex) % safeSize;
		int cols = Math.max(1, (safeSize + 4) / 5);
		int rows = (safeSize + cols - 1) / cols;
		int row = safeIdx / cols;
		int col = safeIdx % cols;

		double baseBehind = table.halfAlong + (table.isGiant ? 1.15 : 0.85);
		double rowSpacing = table.isGiant ? 1.45 : 1.05;
		double u = baseBehind + row * rowSpacing;

		double spanAcross = Math.max(1.0, table.halfAcross * 2.0 - (table.isGiant ? 1.60 : 0.60));
		double t = cols <= 1 ? 0.5 : (double) col / (double) (cols - 1);
		double halfCellShift = cols > 1 ? (spanAcross / (double) cols) * 0.35 : 0.0;
		double stagger = rows > 1 ? ((row % 2 == 1) ? halfCellShift : -halfCellShift) : 0.0;
		double w = (t - 0.5) * spanAcross + stagger;
		double groundY = table.center.y - table.topY;

		Vec3d p = table.center.add(maidAxis.multiply(u)).add(serverRight.multiply(w));
		return new Vec3d(p.x, groundY, p.z);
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
		if (existing != null && existing.stamp == stamp && (now - existing.computedTick) < 30L) {
			return existing;
		}

		Vec3d uAxis = table.alongX ? new Vec3d(1.0, 0.0, 0.0) : new Vec3d(0.0, 0.0, 1.0);
		Vec3d maidAxis = uAxis.multiply(targetSideSign);
		Vec3d wAxis = uAxis.crossProduct(new Vec3d(0.0, 1.0, 0.0)).normalize();
		double groundY = table.center.y - table.topY;

		Vec3d interceptPos = predictInterceptForSpec(
				ball.getPos(), ball.getPhysicsVelocity(), ball.getSpin(),
				table, maidAxis, wAxis, groundY);

		UUID bestPrimary = null;
		UUID bestSecondary = null;
		double bestDist1 = Double.MAX_VALUE;
		double bestDist2 = Double.MAX_VALUE;

		if (activeMatch != null && activeMatch.isNoRulesMode()) {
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
						|| !MaidPingPongTask.UID.equals(candidate.getTask().getUid())) {
					continue;
				}
				double dSq = candidate.getPos().squaredDistanceTo(interceptPos);
				if (dSq < bestDist1) {
					bestDist2 = bestDist1;
					bestSecondary = bestPrimary;
					bestDist1 = dSq;
					bestPrimary = candidate.getUuid();
				} else if (dSq < bestDist2) {
					bestDist2 = dSq;
					bestSecondary = candidate.getUuid();
				}
			}
		} else {
			double boxSpan = table.isGiant ? 88.0 : 28.0;
			List<EntityMaid> nearby = world.getEntitiesByClass(
					EntityMaid.class,
					Box.of(table.center, boxSpan, 18.0, boxSpan),
					m -> m.isAlive()
							&& MaidPingPongPaddleItem.isAnyMaidPaddle(m.getMainHandStack())
							&& m.getTask() != null
							&& MaidPingPongTask.UID.equals(m.getTask().getUid()));
			for (int i = 0; i < nearby.size(); i++) {
				EntityMaid candidate = nearby.get(i);
				double uCandidate = candidate.getPos().subtract(table.center).dotProduct(maidAxis);
				if (uCandidate <= 0.25) {
					continue;
				}
				double dSq = candidate.getPos().squaredDistanceTo(interceptPos);
				if (dSq < bestDist1) {
					bestDist2 = bestDist1;
					bestSecondary = bestPrimary;
					bestDist1 = dSq;
					bestPrimary = candidate.getUuid();
				} else if (dSq < bestDist2) {
					bestDist2 = dSq;
					bestSecondary = candidate.getUuid();
				}
			}
		}

		if (bestPrimary == null && fallbackMaid != null) {
			bestPrimary = fallbackMaid.getUuid();
		}

		Prediction created = new Prediction(stamp, now, interceptPos, bestPrimary, bestSecondary);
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
		double maxEndClearance = table.halfAlong + (table.isGiant ? 10.50 : 5.20);
		double minEndClearance = table.halfAlong + (table.isGiant ? 0.55 : 0.36);
		double sidelineClearance = table.halfAcross + (table.isGiant ? 0.55 : 0.42);
		boolean bounced = false;
		double bounceU = p.subtract(table.center).dotProduct(maidAxis);
		double bounceW = p.subtract(table.center).dotProduct(wAxis);
		int maxTicks = table.isGiant ? 110 : 65;

		for (int t = 0; t < maxTicks; t++) {
			Vec3d acc = new Vec3d(0.0, -scale.gravity(), 0.0)
					.add(PingPongPhysics.magnusAcceleration(v, s, scale));
			v = PingPongPhysics.applyAirDrag(v.add(acc), scale);
			s = PingPongPhysics.decaySpin(s, scale);
			p = p.add(v);
			if (p.y <= tableTopY && v.y < 0.0) {
				double uHit = p.subtract(table.center).dotProduct(maidAxis);
				double wHit = p.subtract(table.center).dotProduct(wAxis);
				if (uHit >= -table.halfAlong && uHit <= table.halfAlong
						&& Math.abs(wHit) <= table.halfAcross) {
					if (!bounced && uHit > 0.0) {
						bounced = true;
						bounceU = uHit;
						bounceW = wHit;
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
			if (bounced && u >= table.halfAlong + 0.45) {
				double slowThresh = table.isGiant ? 0.32 : 0.22;
				if (vu < slowThresh && v.y <= 0.05 && p.y <= tableTopY + (table.isGiant ? 1.40 : 0.65)) {
					break;
				}
				if (vu >= slowThresh && v.y <= -0.02 && p.y <= tableTopY + (table.isGiant ? 0.90 : 0.30)
						&& u >= table.halfAlong + (table.isGiant ? 1.65 : 1.15)) {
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
		double shortBounceCap = table.isGiant ? table.halfAlong * 0.58 : 1.55;
		double shortPredCap = table.isGiant ? table.halfAlong * 0.85 : 2.25;
		boolean isShortBall = (bounced && bounceU < shortBounceCap && predU < shortPredCap)
				|| (predU > 0.25 && predU < (shortPredCap - 0.20) && vuEnd < 0.14);

		if (isShortBall) {
			double useW = bounced ? bounceW : predW;
			double useU = bounced ? bounceU : predU;
			if (Math.abs(useW) > (table.isGiant ? table.halfAcross * 0.65 : 0.82)
					&& useU < (table.isGiant ? table.halfAlong * 0.72 : 1.85)) {
				double sideW = (useW >= 0.0 ? 1.0 : -1.0) * sidelineClearance;
				double reachU = MathHelper.clamp(useU + 0.45, table.isGiant ? 2.5 : 0.95, minEndClearance);
				Vec3d pt = table.center.add(maidAxis.multiply(reachU)).add(wAxis.multiply(sideW));
				return new Vec3d(pt.x, groundY, pt.z);
			}
			double tightW = MathHelper.clamp(useW, -(table.halfAcross + 0.65), table.halfAcross + 0.65);
			Vec3d pt = table.center.add(maidAxis.multiply(minEndClearance)).add(wAxis.multiply(tightW));
			return new Vec3d(pt.x, groundY, pt.z);
		}

		double depthBoost = vuEnd > 0.22 ? MathHelper.clamp((vuEnd - 0.18) * 3.6, 0.40, table.isGiant ? 3.20 : 1.85) : 0.42;
		double targetU = MathHelper.clamp(predU + depthBoost, table.halfAlong + 0.65, maxEndClearance);
		double targetW = MathHelper.clamp(predW, -(table.halfAcross + 1.45), table.halfAcross + 1.45);
		Vec3d pt = table.center.add(maidAxis.multiply(targetU)).add(wAxis.multiply(targetW));
		return new Vec3d(pt.x, groundY, pt.z);
	}
}
