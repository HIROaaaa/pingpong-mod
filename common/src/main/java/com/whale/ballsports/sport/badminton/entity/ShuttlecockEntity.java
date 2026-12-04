package com.whale.ballsports.sport.badminton.entity;

import com.whale.ballsports.core.match.MatchBallHelper;
import com.whale.ballsports.core.match.MatchStamina;
import com.whale.ballsports.core.match.ScoreboardBlockEntity;
import com.whale.ballsports.core.match.ScoreboardMatchRegistry;
import com.whale.ballsports.core.match.SportType;
import com.whale.ballsports.core.net.ModNetworking;
import com.whale.ballsports.core.registry.ModBlocks;
import com.whale.ballsports.core.registry.ModEntities;
import com.whale.ballsports.core.registry.ModItems;
import com.whale.ballsports.core.server.PaddlePoseTracker;
import com.whale.ballsports.sport.badminton.physics.BadmintonCourtGeometry;
import com.whale.ballsports.sport.badminton.physics.BadmintonPhysics;
import net.minecraft.block.BlockState;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.MovementType;
import net.minecraft.entity.data.DataTracker;
import net.minecraft.entity.data.TrackedData;
import net.minecraft.entity.data.TrackedDataHandlerRegistry;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.network.listener.ClientPlayPacketListener;
import net.minecraft.network.packet.Packet;
import net.minecraft.network.packet.s2c.play.EntitySpawnS2CPacket;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.world.World;

import java.util.List;
import java.util.UUID;
import java.util.function.BiConsumer;

/**
 * 羽毛球实体（服务端权威子步物理 + 空气动力学急坠 + 落地即判分）：
 * - 飞行期间软木球头始终朝向速度方向（尾羽在后），普通飞行无遮挡粒子；
 * - 扣杀 / 跳杀阶段触发专属暴扣轨迹与高亮粒子特效；
 * - 落地瞬间按 13×25 单/双打边线 + 白线容差立即判分，并通过原子运动同步包消除客户端抖动。
 */
public class ShuttlecockEntity extends Entity {

	private static final TrackedData<Boolean> RETURNING =
			DataTracker.registerData(ShuttlecockEntity.class, TrackedDataHandlerRegistry.BOOLEAN);
	private static final TrackedData<Boolean> AWAITING_SERVE =
			DataTracker.registerData(ShuttlecockEntity.class, TrackedDataHandlerRegistry.BOOLEAN);
	private static final TrackedData<Boolean> POINT_ENDED =
			DataTracker.registerData(ShuttlecockEntity.class, TrackedDataHandlerRegistry.BOOLEAN);
	private static final TrackedData<Boolean> SMASH_SHOT =
			DataTracker.registerData(ShuttlecockEntity.class, TrackedDataHandlerRegistry.BOOLEAN);

	public static final int HIT_COOLDOWN_TICKS = 3;
	public static final int RETURN_DELAY_TICKS = 14;
	public static final int MAX_LIFE_TICKS = 1200;
	public static final double MAX_STEP = BadmintonPhysics.MAX_STEP;
	public static final double HIT_NUDGE = 0.22;
	public static final double HIT_LIFT = 0.04;
	public static final double MAX_CLEANUP_RADIUS = 64.0;

	private static BiConsumer<LivingEntity, ItemStack> nonPlayerReturnHandler;

	private Vec3d physicsVelocity = Vec3d.ZERO;
	private int lifeTicks;
	private int hitCooldown;
	private int noSelfCollisionTicks;
	private int returnTicks;
	private int pointEndTicks;
	private UUID ownerUuid;
	private UUID serveOwnerUuid;
	private UUID lastHitterUuid;
	private int lastHitterSide;
	private boolean maidOwnedShuttle;
	private boolean hitByServe;
	private boolean pointHadSmash;
	private boolean netTouchedThisShot;
	private BlockPos matchBoardPos;
	private UUID lastNegSideHitterUuid;
	private UUID lastPosSideHitterUuid;
	private long teamHitLockUntilTick = -1L;
	private int teamHitLockSide = 0;
	private boolean itemReturned;
	private boolean ceilingFaultedThisPoint;
	private Vec3d serveStartPos;
	private boolean matchBall;
	private UUID matchSessionUuid;

	private int motionRevision = 1;
	private int shotRevision = 1;
	private int clientMotionRevision = 0;
	private int clientMotionGraceTicks = 0;
	private int smashFlightTicks = 0;
	private Vec3d clientTrackedPos = Vec3d.ZERO;
	private boolean hasClientTrackedPos;
	private boolean clientPosInitialized;

	public ShuttlecockEntity(EntityType<? extends ShuttlecockEntity> entityType, World world) {
		super(entityType, world);
		this.setNoGravity(true);
		this.ignoreCameraFrustum = true;
	}

	public static void registerReturnHandler(BiConsumer<LivingEntity, ItemStack> handler) {
		nonPlayerReturnHandler = handler;
	}

	public static ShuttlecockEntity tossFromMaid(World world, LivingEntity maid, Vec3d forwardDir, double verticalSpeed) {
		return spawnTossed(world, maid, forwardDir, verticalSpeed, true);
	}

	public static ShuttlecockEntity toss(World world, LivingEntity thrower, double verticalSpeed) {
		return spawnTossed(world, thrower, null, verticalSpeed, false);
	}

	/** 未持拍单手使用羽毛球物品时：仅在身前做极轻短距抛/丢出，避免高抛遮挡。 */
	public static ShuttlecockEntity tossShortFront(World world, LivingEntity thrower,
												   double verticalSpeed, double forwardSpeed) {
		ShuttlecockEntity shuttle = spawnTossed(world, thrower, null, verticalSpeed, false);
		Vec3d dir = thrower.getRotationVec(1.0F);
		Vec3d flat = new Vec3d(dir.x, 0.0, dir.z);
		flat = flat.lengthSquared() < 1.0e-6 ? new Vec3d(0.0, 0.0, 1.0) : flat.normalize();
		shuttle.setPhysicsVelocity(new Vec3d(flat.x * forwardSpeed, verticalSpeed, flat.z * forwardSpeed));
		shuttle.bumpMotionRevision();
		return shuttle;
	}

	/**
	 * 羽毛球专属发球生成入口（禁止高抛补拍）：
	 * - {@code backhandStyle == true}（反手发球）：身前胸腹低位（玩家 y+1.05，女仆 y+0.96）放出；
	 * - {@code backhandStyle == false}（正手发球）：持拍右手侧腰下位置（向右偏 0.25 格，玩家 y+0.92，女仆 y+0.88）放出。
	 */
	public static ShuttlecockEntity launchUnderhandServe(World world, LivingEntity server, Vec3d velocity,
														 boolean backhandStyle, boolean maidOwned,
														 BlockPos boardPos, int hitterSide) {
		ShuttlecockEntity shuttle = new ShuttlecockEntity(ModEntities.SHUTTLECOCK, world);
		Vec3d flat = new Vec3d(velocity.x, 0.0, velocity.z);
		if (flat.lengthSquared() < 1.0e-6) {
			Vec3d look = server.getRotationVec(1.0F);
			flat = new Vec3d(look.x, 0.0, look.z);
		}
		flat = flat.lengthSquared() < 1.0e-6 ? new Vec3d(0.0, 0.0, 1.0) : flat.normalize();
		Vec3d rightFlat = new Vec3d(-flat.z, 0.0, flat.x);

		double spawnY = server.getY() + (backhandStyle
				? (maidOwned ? 0.96 : 1.05)
				: (maidOwned ? 0.88 : 0.92));
		double sideOffset = backhandStyle ? 0.0 : 0.25;
		double fwdOffset = backhandStyle ? 0.50 : 0.45;
		Vec3d pos = new Vec3d(
				server.getX() + flat.x * fwdOffset + rightFlat.x * sideOffset,
				spawnY,
				server.getZ() + flat.z * fwdOffset + rightFlat.z * sideOffset);
		shuttle.refreshPositionAndAngles(pos.x, pos.y, pos.z, server.getYaw(), -25.0F);
		shuttle.ownerUuid = server.getUuid();
		shuttle.serveOwnerUuid = server.getUuid();
		shuttle.lastHitterUuid = server.getUuid();

		BlockPos resolvedBoardPos = boardPos;
		int resolvedSide = hitterSide != 0 ? hitterSide : shuttle.courtHalfSide(server.getPos());
		if (!world.isClient) {
			ScoreboardBlockEntity matchBoard = resolvedBoardPos != null
					&& world.getBlockEntity(resolvedBoardPos) instanceof ScoreboardBlockEntity
					? (ScoreboardBlockEntity) world.getBlockEntity(resolvedBoardPos)
					: ScoreboardMatchRegistry.findActiveMatchNear(world, pos);
			if (matchBoard != null) {
				resolvedBoardPos = matchBoard.getPos();
				if (resolvedSide == 0) {
					resolvedSide = matchBoard.assignedSideSign(server.getUuid());
				}
			}
		}
		shuttle.matchBoardPos = resolvedBoardPos;
		shuttle.lastHitterSide = resolvedSide;
		shuttle.maidOwnedShuttle = maidOwned;
		shuttle.hitByServe = true;
		shuttle.serveStartPos = server.getPos();
		shuttle.netTouchedThisShot = false;
		shuttle.ceilingFaultedThisPoint = false;
		shuttle.noSelfCollisionTicks = 4;
		shuttle.hitCooldown = HIT_COOLDOWN_TICKS;
		shuttle.setPointEnded(false);
		shuttle.setAwaitingServe(false);
		shuttle.setSmashShot(false);
		shuttle.setPhysicsVelocity(velocity);
		shuttle.updateRotationFromVec(velocity);
		shuttle.bumpMotionRevision();
		shuttle.bumpShotRevision();

		if (!world.isClient) {
			ScoreboardMatchRegistry.clearRallySmashNear(world, pos);
			for (ShuttlecockEntity old : world.getEntitiesByClass(ShuttlecockEntity.class,
					server.getBoundingBox().expand(MAX_CLEANUP_RADIUS, 256.0, MAX_CLEANUP_RADIUS), e -> e != shuttle)) {
				if (!old.isMatchBall()) {
					old.refundItemBeforeDiscard();
				}
				old.discard();
			}
		}

		world.spawnEntity(shuttle);
		if (!world.isClient) {
			ScoreboardMatchRegistry.onBadmintonShuttleHit(shuttle, server, true);
			ModNetworking.broadcastShuttleMotion(shuttle);
		}
		world.playSound(null, shuttle.getX(), shuttle.getY(), shuttle.getZ(),
				SoundEvents.ENTITY_PLAYER_ATTACK_SWEEP, SoundCategory.PLAYERS, 0.65F, 1.35F);
		return shuttle;
	}

	private static ShuttlecockEntity spawnTossed(World world, LivingEntity thrower, Vec3d explicitForward,
												 double verticalSpeed, boolean maidOwned) {
		ShuttlecockEntity shuttle = new ShuttlecockEntity(ModEntities.SHUTTLECOCK, world);
		Vec3d dirSrc = explicitForward != null ? explicitForward : thrower.getRotationVec(1.0F);
		Vec3d flat = new Vec3d(dirSrc.x, 0.0, dirSrc.z);
		flat = flat.lengthSquared() < 1.0e-6 ? new Vec3d(0.0, 0.0, 1.0) : flat.normalize();
		Vec3d base = thrower.getEyePos().add(flat.multiply(0.45)).add(0.0, -0.15, 0.0);

		Vec3d pos = base;
		boolean placed = false;
		for (int i = 0; i <= 4; i++) {
			Vec3d cand = base.add(0.0, 0.15 * i, 0.0);
			if (world.isSpaceEmpty(shuttle, shuttle.getBoundingBox().offset(cand.subtract(shuttle.getPos())))) {
				pos = cand;
				placed = true;
				break;
			}
		}
		if (!placed) {
			pos = new Vec3d(thrower.getX(), thrower.getEyePos().y + 0.30, thrower.getZ());
		}

		shuttle.refreshPositionAndAngles(pos.x, pos.y, pos.z, thrower.getYaw(), -85.0F);
		shuttle.ownerUuid = thrower.getUuid();
		shuttle.serveOwnerUuid = thrower.getUuid();
		shuttle.lastHitterUuid = thrower.getUuid();
		net.minecraft.util.math.BlockPos boardPos = null;
		int resolvedSide = shuttle.courtHalfSide(thrower.getPos());
		if (!world.isClient) {
			ScoreboardBlockEntity tossBoard = ScoreboardMatchRegistry.findActiveMatchNear(world, pos);
			if (tossBoard != null) {
				boardPos = tossBoard.getPos();
				if (resolvedSide == 0) {
					resolvedSide = tossBoard.assignedSideSign(thrower.getUuid());
				}
			}
		}
		shuttle.matchBoardPos = boardPos;
		shuttle.lastHitterSide = resolvedSide;
		shuttle.maidOwnedShuttle = maidOwned;
		shuttle.netTouchedThisShot = false;
		shuttle.setPhysicsVelocity(new Vec3d(0.0, verticalSpeed, 0.0));
		shuttle.setAwaitingServe(true);
		shuttle.noSelfCollisionTicks = 2;
		shuttle.bumpMotionRevision();
		shuttle.bumpShotRevision();

		if (!world.isClient) {
			ScoreboardMatchRegistry.clearRallySmashNear(world, pos);
			for (ShuttlecockEntity old : world.getEntitiesByClass(ShuttlecockEntity.class,
					thrower.getBoundingBox().expand(MAX_CLEANUP_RADIUS, 256.0, MAX_CLEANUP_RADIUS), e -> e != shuttle)) {
				if (!old.isMatchBall()) {
					old.refundItemBeforeDiscard();
				}
				old.discard();
			}
		}

		world.spawnEntity(shuttle);
		return shuttle;
	}

	@Override
	public boolean isGlowing() {
		return true;
	}

	@Override
	protected void initDataTracker() {
		this.dataTracker.startTracking(RETURNING, false);
		this.dataTracker.startTracking(AWAITING_SERVE, false);
		this.dataTracker.startTracking(POINT_ENDED, false);
		this.dataTracker.startTracking(SMASH_SHOT, false);
	}

	@Override
	public Packet<ClientPlayPacketListener> createSpawnPacket() {
		return new EntitySpawnS2CPacket(this);
	}

	public Vec3d getPhysicsVelocity() {
		return this.physicsVelocity;
	}

	private void setPhysicsVelocity(Vec3d velocity) {
		this.physicsVelocity = velocity;
		this.setVelocity(velocity);
	}

	public boolean isReturning() {
		return this.dataTracker.get(RETURNING);
	}

	public boolean isAwaitingServe() {
		return this.dataTracker.get(AWAITING_SERVE);
	}

	public void setAwaitingServe(boolean awaiting) {
		this.dataTracker.set(AWAITING_SERVE, awaiting);
	}

	public boolean isPointEnded() {
		return this.dataTracker.get(POINT_ENDED);
	}

	public boolean isHitByServe() {
		return this.hitByServe;
	}

	public Vec3d getServeStartPos() {
		return this.serveStartPos;
	}

	public void setPointEnded(boolean ended) {
		this.dataTracker.set(POINT_ENDED, ended);
	}

	public boolean isSmashShot() {
		return this.dataTracker.get(SMASH_SHOT);
	}

	public void setSmashShot(boolean smash) {
		this.dataTracker.set(SMASH_SHOT, smash);
	}

	public boolean hadSmashThisShot() {
		return this.pointHadSmash;
	}

	public UUID getOwnerUuid() {
		return this.ownerUuid;
	}

	public UUID getServeOwnerUuid() {
		return this.serveOwnerUuid;
	}

	public UUID getLastHitterUuid() {
		return this.lastHitterUuid;
	}

	public int getLastHitterSide() {
		return this.lastHitterSide;
	}

	public int getMotionRevision() {
		return this.motionRevision;
	}

	public void bumpMotionRevision() {
		this.motionRevision++;
	}

	public int getShotRevision() {
		return this.shotRevision;
	}

	public void bumpShotRevision() {
		this.shotRevision++;
	}

	public BlockPos getMatchBoardPos() {
		return this.matchBoardPos;
	}

	public void setMatchBoardPos(BlockPos boardPos) {
		this.matchBoardPos = boardPos != null ? boardPos.toImmutable() : null;
	}

	public boolean isMatchBall() {
		return this.matchBall;
	}

	public UUID getMatchSessionUuid() {
		return this.matchSessionUuid;
	}

	public void setMatchBallInfo(boolean matchBall, BlockPos boardPos, UUID sessionUuid) {
		this.matchBall = matchBall;
		if (boardPos != null) {
			this.matchBoardPos = boardPos.toImmutable();
		}
		this.matchSessionUuid = sessionUuid;
	}

	public UUID getLastTeamHitterUuid(int teamSideSign) {
		return teamSideSign < 0 ? this.lastNegSideHitterUuid : (teamSideSign > 0 ? this.lastPosSideHitterUuid : null);
	}

	public boolean isTeamHitLocked(int teamSide, long worldTime) {
		return teamSide != 0 && this.teamHitLockSide == teamSide && worldTime < this.teamHitLockUntilTick;
	}

	public void lockTeamHit(int teamSide, long worldTime, int durationTicks) {
		if (teamSide != 0 && durationTicks > 0) {
			this.teamHitLockSide = teamSide;
			this.teamHitLockUntilTick = worldTime + durationTicks;
		}
	}

	public boolean canBeHitNow() {
		return !this.isRemoved() && this.hitCooldown <= 0 && !this.isReturning() && !this.isPointEnded();
	}

	public int getSmashFlightTicks() {
		return this.smashFlightTicks;
	}

	@Override
	public boolean shouldRender(double distance) {
		return distance < 192.0 * 192.0;
	}

	@Override
	public boolean shouldRender(double cameraX, double cameraY, double cameraZ) {
		double dx = this.getX() - cameraX;
		double dy = this.getY() - cameraY;
		double dz = this.getZ() - cameraZ;
		return (dx * dx + dy * dy + dz * dz) < 192.0 * 192.0;
	}

	@Override
	public Box getVisibilityBoundingBox() {
		return this.getBoundingBox().expand(1.5);
	}

	@Override
	public void onPlayerCollision(PlayerEntity player) {
		if (this.getWorld().isClient || this.isRemoved() || this.isReturning() || !this.isPointEnded()) {
			return;
		}
		if (this.pointEndTicks < 4 || player == null || player.isSpectator() || !player.isAlive()) {
			return;
		}
		if (this.matchBall) {
			ScoreboardBlockEntity board = ScoreboardMatchRegistry.getLoadedActiveBoard(
					this.getWorld(), this.matchBoardPos, this.matchSessionUuid);
			if (board == null) {
				this.discard();
				return;
			}
			UUID serverUuid = board.getCurrentServerUuid();
			if (serverUuid == null || !serverUuid.equals(player.getUuid())) {
				return;
			}
			finishReturnSilent(player);
			return;
		}
		if (ScoreboardMatchRegistry.findMatchBoardForShuttle(this) != null) {
			return;
		}
		finishReturnSilent(player);
	}

	public void applyAuthoritativeMotion(double x, double y, double z,
										 double vx, double vy, double vz,
										 boolean smashShot, int revision) {
		if (revision > 0 && revision < this.clientMotionRevision) {
			return;
		}
		if (revision > this.clientMotionRevision) {
			Vec3d authPos = new Vec3d(x, y, z);
			this.setPosition(x, y, z);
			this.prevX = x;
			this.prevY = y;
			this.prevZ = z;
			this.clientTrackedPos = authPos;
			this.hasClientTrackedPos = false;
			this.clientPosInitialized = true;
			this.clientMotionGraceTicks = 3;
			this.clientMotionRevision = revision;
			this.smashFlightTicks = smashShot ? BadmintonPhysics.SMASH_FLIGHT_TICKS : 0;
		}
		this.dataTracker.set(SMASH_SHOT, smashShot);
		this.setVelocity(vx, vy, vz);
		this.updateRotationFromVec(new Vec3d(vx, vy, vz));
	}

	@Override
	public boolean collidesWith(Entity other) {
		if (this.noSelfCollisionTicks > 0 && other.getUuid().equals(this.ownerUuid)) {
			return false;
		}
		return super.collidesWith(other);
	}

	@Override
	public void updateTrackedPositionAndAngles(double x, double y, double z, float yaw, float pitch,
											   int interpolationSteps, boolean interpolate) {
		this.setRotation(yaw, pitch);
		if (this.getWorld().isClient) {
			if (this.clientMotionGraceTicks > 0) {
				return;
			}
			Vec3d incoming = new Vec3d(x, y, z);
			if (!this.clientPosInitialized || this.age <= 1 || this.getPos().squaredDistanceTo(incoming) > 9.0) {
				this.setPosition(x, y, z);
				this.prevX = x;
				this.prevY = y;
				this.prevZ = z;
				this.clientTrackedPos = incoming;
				this.hasClientTrackedPos = false;
				this.clientPosInitialized = true;
			} else {
				this.clientTrackedPos = incoming;
				this.hasClientTrackedPos = true;
			}
			return;
		}
		super.updateTrackedPositionAndAngles(x, y, z, yaw, pitch, interpolationSteps, interpolate);
	}

	@Override
	public void tick() {
		super.tick();
		if (this.getWorld().isClient) {
			tickClient();
			return;
		}

		if (this.hitCooldown > 0) {
			this.hitCooldown--;
		}
		if (this.noSelfCollisionTicks > 0) {
			this.noSelfCollisionTicks--;
		}
		this.lifeTicks++;
		if (this.matchBall && (this.lifeTicks % 10 == 0)
				&& ScoreboardMatchRegistry.getLoadedActiveBoard(this.getWorld(), this.matchBoardPos, this.matchSessionUuid) == null) {
			this.discard();
			return;
		}

		if (this.isReturning()) {
			tickReturning();
			return;
		}

		if (this.isPointEnded()) {
			this.setPhysicsVelocity(Vec3d.ZERO);
			this.setVelocity(Vec3d.ZERO);
			this.pointEndTicks++;
			int delay = this.maidOwnedShuttle ? 10 : RETURN_DELAY_TICKS;
			if (this.pointEndTicks >= delay) {
				startReturn();
			}
			return;
		}

		if (this.smashFlightTicks > 0) {
			this.smashFlightTicks--;
		}
		boolean smashActive = this.isSmashShot() && this.smashFlightTicks > 0;
		this.setPhysicsVelocity(BadmintonPhysics.stepVelocity(this.physicsVelocity, smashActive));
		this.stepMovement();
		this.updateRotationFromVec(this.physicsVelocity);
		ModNetworking.broadcastShuttleMotionIfPeriodic(this);

		// 飞行/高空吊球绝不因高度或滞空时间被提前销毁，仅在跌出世界虚空下界时兜底回收
		if (this.getY() < this.getWorld().getBottomY() - 16) {
			startReturn();
		}
	}

	private void tickClient() {
		this.clientPosInitialized = true;
		if (this.clientMotionGraceTicks > 0) {
			this.clientMotionGraceTicks--;
		}
		Vec3d curPos = this.getPos();

		if (this.isPointEnded()) {
			if (this.hasClientTrackedPos) {
				Vec3d next = curPos.squaredDistanceTo(this.clientTrackedPos) > 1.5
						? this.clientTrackedPos
						: curPos.lerp(this.clientTrackedPos, 0.72);
				this.setPosition(next.x, next.y, next.z);
				if (next.squaredDistanceTo(this.clientTrackedPos) < 1.0e-5) {
					this.hasClientTrackedPos = false;
				}
			}
			return;
		}

		if (this.isReturning()) {
			Vec3d stepped = curPos.add(this.getVelocity());
			if (this.hasClientTrackedPos) {
				double errSq = stepped.squaredDistanceTo(this.clientTrackedPos);
				stepped = errSq > 2.25 ? this.clientTrackedPos : stepped.lerp(this.clientTrackedPos, 0.60);
				this.hasClientTrackedPos = false;
			}
			this.setPosition(stepped.x, stepped.y, stepped.z);
			return;
		}

		// 仅扣杀/跳杀飞行期间显示特效粒子，普通飞行零粒子不遮挡视线
		if (this.isSmashShot() && this.age % 2 == 0) {
			this.getWorld().addParticle(ParticleTypes.CRIT,
					this.getX(), this.getY() + 0.12, this.getZ(), 0.0, 0.0, 0.0);
		}

		if (this.smashFlightTicks > 0) {
			this.smashFlightTicks--;
		}
		Vec3d velocity = this.getVelocity();
		boolean smashActive = this.isSmashShot() && this.smashFlightTicks > 0;
		Vec3d nextVel = BadmintonPhysics.stepVelocity(velocity, smashActive);
		this.setVelocity(nextVel);
		this.updateRotationFromVec(nextVel);

		Vec3d predictedPos = curPos.add(nextVel);
		if (this.hasClientTrackedPos) {
			double velLenSq = nextVel.lengthSquared();
			double trackedAhead = this.clientTrackedPos.subtract(predictedPos).dotProduct(nextVel);
			boolean trackedBehind = velLenSq > 0.04 && trackedAhead < -0.25 * velLenSq;
			if (!trackedBehind) {
				double errSq = predictedPos.squaredDistanceTo(this.clientTrackedPos);
				if (errSq > 3.5) {
					predictedPos = this.clientTrackedPos;
				} else if (errSq > 0.03) {
					predictedPos = predictedPos.lerp(this.clientTrackedPos, 0.55);
				} else {
					predictedPos = predictedPos.lerp(this.clientTrackedPos, 0.35);
				}
			}
			this.hasClientTrackedPos = false;
		}
		this.setPosition(predictedPos.x, predictedPos.y, predictedPos.z);
	}

	private void stepMovement() {
		int steps = BadmintonPhysics.computeSubstepCount(this.physicsVelocity);
		if (steps <= 0) {
			return;
		}
		Vec3d step = this.physicsVelocity.multiply(1.0 / steps);

		for (int i = 0; i < steps; i++) {
			Vec3d preVel = this.physicsVelocity;
			Vec3d before = this.getPos();
			this.move(MovementType.SELF, step);
			Vec3d actual = this.getPos().subtract(before);
			Vec3d residual = step.subtract(actual);

			if (residual.lengthSquared() > 1.0e-8) {
				Vec3d normal = dominantCollisionNormal(step, residual);
				if (normal != null) {
					BadmintonPhysics.Surface surface = surfaceFor(normal);
					Vec3d bounced = BadmintonPhysics.bounce(preVel, normal, surface);
					this.setPhysicsVelocity(bounced);
					this.setPosition(this.getPos().add(normal.multiply(1.0e-3)));
					this.bumpMotionRevision();
					this.bumpShotRevision();

					if (surface == BadmintonPhysics.Surface.NET) {
						this.netTouchedThisShot = true;
						this.getWorld().playSound(null, this.getX(), this.getY(), this.getZ(),
								SoundEvents.BLOCK_WOOL_HIT, SoundCategory.PLAYERS, 0.45F, 1.35F);
						this.setSmashShot(false);
						// 撞网或擦网顶时绝不原地冻结或判停：推离网片厚度并给予清晰滑落初速，直到真正触地再判分
						resolveNetEscape(true, preVel, normal);
						ModNetworking.broadcastShuttleMotion(this);
					} else if (surface == BadmintonPhysics.Surface.FLOOR && normal.y > 0.5) {
						// 羽毛球落地瞬间立即判分（若本回合已因撞顶/撞墙判过分，则只稳稳落地不重复计分）
						this.getWorld().playSound(null, this.getX(), this.getY(), this.getZ(),
								SoundEvents.BLOCK_WOOL_STEP, SoundCategory.PLAYERS, 0.55F, 1.45F);
						if (!this.ceilingFaultedThisPoint) {
							judgeLanding();
						}
						endPoint();
						ModNetworking.broadcastShuttleMotion(this);
						return;
					} else {
						// 撞墙 / 撞顶处理：
						// - 撞到室内球馆天花板（normal.y < -0.5）：比赛模式下记界外判分，同时令球正常向下弹落可见，绝不在高空原地冻结/消失；
						// - 自由打球时撞顶/撞墙仅自然反弹下落并继续飞行。
						this.getWorld().playSound(null, this.getX(), this.getY(), this.getZ(),
								SoundEvents.BLOCK_STONE_HIT, SoundCategory.PLAYERS, 0.35F, 1.5F);
						ScoreboardBlockEntity activeBoard = ScoreboardMatchRegistry.findMatchBoardForShuttle(this);
						if (normal.y < -0.5) {
							if (bounced.y > -0.05) {
								bounced = new Vec3d(bounced.x, -0.06, bounced.z);
								this.setPhysicsVelocity(bounced);
							}
							if (activeBoard != null && !this.ceilingFaultedThisPoint && this.lastHitterSide != 0) {
								this.ceilingFaultedThisPoint = true;
								ScoreboardMatchRegistry.notifyBadmintonPointWon(this, -this.lastHitterSide, "badminton_out");
							}
							this.setSmashShot(false);
							ModNetworking.broadcastShuttleMotion(this);
						} else if (activeBoard != null) {
							if (!this.ceilingFaultedThisPoint && this.lastHitterSide != 0) {
								this.ceilingFaultedThisPoint = true;
								ScoreboardMatchRegistry.notifyBadmintonPointWon(this, -this.lastHitterSide, "badminton_out");
							}
							endPoint();
							ModNetworking.broadcastShuttleMotion(this);
							return;
						} else {
							ModNetworking.broadcastShuttleMotion(this);
						}
					}

					step = this.physicsVelocity.multiply(1.0 / steps);
					if (this.physicsVelocity.lengthSquared() < 1.0e-6) {
						break;
					}
				}
			}
		}

		// 子步结束后兜底检查：绝不允许球卡停或重叠在 BadmintonNetBlock 上方/内部
		if (!this.isPointEnded() && !this.isReturning()) {
			resolveNetEscape(false, this.physicsVelocity, Vec3d.ZERO);
		}
	}

	/**
	 * 球网脱离保护：一旦碰撞或重叠在 {@code BadmintonNetBlock} 上/内部，
	 * 立即推出网片有效厚度之外并赋予清晰的水平滑离 + 下坠速度，彻底杜绝卡网悬停。
	 */
	private void resolveNetEscape(boolean fromContact, Vec3d preVel, Vec3d normal) {
		BadmintonCourtGeometry.CourtSpec court = BadmintonCourtGeometry.findCourtSpec(this.getWorld(), this.getPos());
		boolean overlapsNet = isOverlappingNetBlock();
		if (!fromContact && !overlapsNet) {
			return;
		}
		double minClearU = 0.095 + BadmintonPhysics.SHUTTLE_RADIUS + 0.08;
		if (court != null) {
			Vec3d uAxis = court.uAxis();
			Vec3d wAxis = court.wAxis();
			Vec3d rel = this.getPos().subtract(court.center);
			double u = rel.dotProduct(uAxis);
			double w = rel.dotProduct(wAxis);
			double uVel = preVel != null ? preVel.dotProduct(uAxis) : this.physicsVelocity.dotProduct(uAxis);
			boolean nearNetPlane = Math.abs(u) <= minClearU + 0.04
					&& Math.abs(w) <= court.halfAcrossDoubles + 1.0
					&& this.getY() >= court.floorY + 0.55
					&& this.getY() <= court.floorY + court.netHeight + BadmintonPhysics.SHUTTLE_RADIUS + 0.14;
			if (!fromContact && !nearNetPlane && !overlapsNet) {
				return;
			}
			int pushSign;
			if (fromContact && normal != null && normal.y > 0.5) {
				// 擦网顶滚动：若有足够前冲动量则翻过球网，否则回落击球者一侧
				if (Math.abs(uVel) >= 0.05) {
					pushSign = uVel >= 0.0 ? 1 : -1;
				} else if (this.lastHitterSide != 0) {
					pushSign = this.lastHitterSide;
				} else {
					pushSign = u >= 0.0 ? 1 : -1;
				}
			} else if (this.lastHitterSide != 0) {
				pushSign = this.lastHitterSide;
			} else if (Math.abs(uVel) > 1.0e-4) {
				pushSign = uVel > 0.0 ? -1 : 1;
			} else {
				pushSign = u >= 0.0 ? 1 : -1;
			}

			double targetAbsU = Math.max(Math.abs(u), minClearU);
			Vec3d escaped = new Vec3d(
					court.center.x + uAxis.x * (pushSign * targetAbsU) + wAxis.x * w,
					this.getY(),
					court.center.z + uAxis.z * (pushSign * targetAbsU) + wAxis.z * w);
			this.setPosition(escaped);

			double outU = Math.max(0.14, Math.min(0.28, Math.abs(this.physicsVelocity.dotProduct(uAxis)) + 0.10));
			double outW = this.physicsVelocity.dotProduct(wAxis) * 0.55;
			double outY = Math.min(this.physicsVelocity.y, -0.07);
			this.setPhysicsVelocity(new Vec3d(
					uAxis.x * (pushSign * outU) + wAxis.x * outW,
					outY,
					uAxis.z * (pushSign * outU) + wAxis.z * outW));
			this.bumpMotionRevision();
			this.bumpShotRevision();
			return;
		}

		// 无场地几何登记时的通用脱离兜底
		Vec3d pushAxis = Math.abs(this.physicsVelocity.x) >= Math.abs(this.physicsVelocity.z)
				? new Vec3d(this.physicsVelocity.x >= 0.0 ? -1.0 : 1.0, 0.0, 0.0)
				: new Vec3d(0.0, 0.0, this.physicsVelocity.z >= 0.0 ? -1.0 : 1.0);
		if (fromContact && normal != null && (Math.abs(normal.x) > 0.4 || Math.abs(normal.z) > 0.4)) {
			pushAxis = new Vec3d(normal.x, 0.0, normal.z).normalize();
		}
		this.setPosition(this.getPos().add(pushAxis.multiply(0.18)));
		this.setPhysicsVelocity(new Vec3d(
				pushAxis.x * 0.15,
				Math.min(this.physicsVelocity.y, -0.07),
				pushAxis.z * 0.15));
		this.bumpMotionRevision();
		this.bumpShotRevision();
	}

	private boolean isOverlappingNetBlock() {
		Box box = this.getBoundingBox().expand(0.015);
		int minX = MathHelper.floor(box.minX);
		int maxX = MathHelper.floor(box.maxX);
		int minY = MathHelper.floor(box.minY);
		int maxY = MathHelper.floor(box.maxY);
		int minZ = MathHelper.floor(box.minZ);
		int maxZ = MathHelper.floor(box.maxZ);
		for (int x = minX; x <= maxX; x++) {
			for (int y = minY; y <= maxY; y++) {
				for (int z = minZ; z <= maxZ; z++) {
					BlockPos p = new BlockPos(x, y, z);
					BlockState st = this.getWorld().getBlockState(p);
					if (st.isOf(ModBlocks.BADMINTON_NET)) {
						VoxelShape shape = st.getCollisionShape(this.getWorld(), p);
						if (!shape.isEmpty()) {
							List<Box> boxes = shape.getBoundingBoxes();
							for (int i = 0; i < boxes.size(); i++) {
								if (boxes.get(i).offset(x, y, z).intersects(box)) {
									return true;
								}
							}
						}
					}
				}
			}
		}
		return false;
	}

	private void judgeLanding() {
		if (this.lastHitterSide == 0) {
			return;
		}
		BadmintonCourtGeometry.CourtSpec court = BadmintonCourtGeometry.findCourtSpec(this.getWorld(), this.getPos());
		if (court == null) {
			ScoreboardMatchRegistry.notifyBadmintonPointWon(this, -this.lastHitterSide, "badminton_out");
			return;
		}
		ScoreboardBlockEntity board = ScoreboardMatchRegistry.findJudgeBoardForBadminton(this, court.center);
		boolean doubles = board != null && board.isEffectiveBadmintonDoubles();
		double tol = BadmintonPhysics.SHUTTLE_RADIUS + 0.18;
		if (this.hitByServe && (board == null || !board.isNoRulesMode())) {
			boolean expectRight;
			if (board != null) {
				expectRight = board.isCurrentBadmintonServeRightCourt();
			} else if (this.serveStartPos != null) {
				expectRight = this.serveStartPos.subtract(court.center)
						.dotProduct(court.serviceRightAxis(this.lastHitterSide)) >= 0.0;
			} else {
				expectRight = true;
			}
			BadmintonCourtGeometry.ServeJudgment sj = BadmintonCourtGeometry.judgeServeLanding(
					court, this.getPos(), this.lastHitterSide, expectRight, doubles, tol);
			ScoreboardMatchRegistry.notifyBadmintonPointWon(this,
					sj.inBounds ? this.lastHitterSide : -this.lastHitterSide, sj.reasonKey);
			ScoreboardMatchRegistry.clearRallySmashNear(this.getWorld(), this.getPos());
			return;
		}
		boolean inBounds = court.isInBounds(this.getPos(), doubles, tol);
		int landSide = court.sideSignOf(this.getPos());

		if (inBounds && landSide == -this.lastHitterSide) {
			ScoreboardMatchRegistry.notifyBadmintonPointWon(this, this.lastHitterSide, "badminton_in");
		} else {
			ScoreboardMatchRegistry.notifyBadmintonPointWon(this, -this.lastHitterSide, "badminton_out");
		}
		ScoreboardMatchRegistry.clearRallySmashNear(this.getWorld(), this.getPos());
	}

	private static Vec3d dominantCollisionNormal(Vec3d intent, Vec3d residual) {
		double rx = intent.x != 0.0 ? Math.abs(residual.x) : 0.0;
		double ry = intent.y != 0.0 ? Math.abs(residual.y) : 0.0;
		double rz = intent.z != 0.0 ? Math.abs(residual.z) : 0.0;
		if (rx <= 1.0e-9 && ry <= 1.0e-9 && rz <= 1.0e-9) {
			return null;
		}
		if (rx >= ry && rx >= rz) {
			return new Vec3d(-Math.signum(intent.x), 0.0, 0.0);
		}
		if (ry >= rx && ry >= rz) {
			return new Vec3d(0.0, -Math.signum(intent.y), 0.0);
		}
		return new Vec3d(0.0, 0.0, -Math.signum(intent.z));
	}

	private BadmintonPhysics.Surface surfaceFor(Vec3d normal) {
		Vec3d probe = this.getPos().add(normal.multiply(-0.05));
		BlockPos p = BlockPos.ofFloored(probe.x, probe.y, probe.z);
		BlockState st = this.getWorld().getBlockState(p);
		if (st.isOf(ModBlocks.BADMINTON_NET)) {
			return BadmintonPhysics.Surface.NET;
		}
		if (normal.y > 0.5) {
			return BadmintonPhysics.Surface.FLOOR;
		}
		return BadmintonPhysics.Surface.WALL;
	}

	/** 球拍命中羽毛球（由玩家或女仆调用），执行体力扣减、速度下发、音效与粒子特效。 */
	public boolean hitByRacket(LivingEntity hitter, Vec3d velocity, double hitPower, boolean smash, boolean jumpSmash) {
		if (!this.canBeHitNow() || hitter == null) {
			return false;
		}
		boolean wasServe = this.isAwaitingServe();
		boolean actualSmash = smash && !wasServe;
		boolean actualJumpSmash = jumpSmash && !wasServe;

		// 比赛模式下记录并扣减体力，低体力下按软惩罚系数减弱出球速度（绝不锁死）
		double speedMult = 1.0;
		if (hitter instanceof ServerPlayerEntity) {
			ServerPlayerEntity sp = (ServerPlayerEntity) hitter;
			PaddlePoseTracker.State st = PaddlePoseTracker.get(sp);
			if (st.staminaActive) {
				speedMult = MatchStamina.shotSpeedMultiplier(st.stamina);
				if (actualSmash) {
					speedMult = Math.min(speedMult, MatchStamina.smashPowerMultiplier(st.stamina));
				}
				float drainMul = ScoreboardMatchRegistry.getStaminaDrainMultiplier(this.getWorld(), sp.getUuid());
				st.stamina = MatchStamina.drain(st.stamina,
						MatchStamina.badmintonHitCost(hitPower, actualSmash, actualJumpSmash) * drainMul);
			}
		}

		Vec3d finalVel = speedMult < 0.999 ? velocity.multiply(speedMult) : velocity;
		this.setPhysicsVelocity(finalVel);
		Vec3d dir = finalVel.lengthSquared() > 1.0e-8 ? finalVel.normalize() : new Vec3d(0.0, 0.0, 1.0);
		this.setPosition(this.getPos().add(dir.multiply(HIT_NUDGE)).add(0.0, HIT_LIFT, 0.0));

		this.noClip = false;
		this.hitCooldown = HIT_COOLDOWN_TICKS;
		this.lifeTicks = 0;
		this.pointEndTicks = 0;
		this.hitByServe = wasServe;
		if (wasServe) {
			this.serveStartPos = hitter.getPos();
		}
		this.netTouchedThisShot = false;
		this.ceilingFaultedThisPoint = false;
		this.lastHitterUuid = hitter.getUuid();
		int resolvedSide = courtHalfSide(hitter.getPos());
		if (!this.getWorld().isClient) {
			ScoreboardBlockEntity matchBoard = ScoreboardMatchRegistry.findActiveMatchNear(this.getWorld(), this.getPos());
			if (matchBoard != null) {
				if (this.matchBoardPos == null) {
					this.matchBoardPos = matchBoard.getPos();
				}
				if (resolvedSide == 0) {
					resolvedSide = matchBoard.assignedSideSign(hitter.getUuid());
				}
			}
		}
		this.lastHitterSide = resolvedSide;
		this.setPointEnded(false);
		this.setAwaitingServe(false);
		this.pointHadSmash = actualSmash;
		this.smashFlightTicks = actualSmash ? BadmintonPhysics.SMASH_FLIGHT_TICKS : 0;
		this.setSmashShot(actualSmash);
		if (this.lastHitterSide < 0) {
			this.lastNegSideHitterUuid = hitter.getUuid();
		} else if (this.lastHitterSide > 0) {
			this.lastPosSideHitterUuid = hitter.getUuid();
		}
		if (!this.getWorld().isClient && this.lastHitterSide != 0 && !wasServe) {
			lockTeamHit(this.lastHitterSide, this.getWorld().getTime(), 12);
		}
		if (!this.maidOwnedShuttle && hitter instanceof PlayerEntity) {
			this.ownerUuid = hitter.getUuid();
		}
		this.bumpMotionRevision();
		this.bumpShotRevision();

		boolean legalHit = ScoreboardMatchRegistry.onBadmintonShuttleHit(this, hitter, wasServe);
		if (!legalHit) {
			this.setPhysicsVelocity(Vec3d.ZERO);
			this.setPointEnded(true);
		}

		ModNetworking.broadcastShuttleMotion(this);

		double hitSpd = finalVel.length();
		boolean fastSmash = actualSmash && hitSpd >= 2.45;
		float vol = actualJumpSmash ? 1.32F : (actualSmash ? (fastSmash ? 1.18F : 1.05F) : (float) MathHelper.clamp(0.60 + 0.35 * hitPower, 0.55, 0.95));
		float pitch = actualJumpSmash ? (fastSmash ? 1.95F : 1.85F) : (actualSmash ? (fastSmash ? 1.78F : 1.65F) : (float) MathHelper.clamp(1.25 + 0.30 * hitPower, 1.15, 1.60));
		this.getWorld().playSound(null, this.getX(), this.getY(), this.getZ(),
				SoundEvents.ENTITY_PLAYER_ATTACK_SWEEP, SoundCategory.PLAYERS, vol * 0.75F, pitch);
		if (actualSmash || actualJumpSmash) {
			this.getWorld().playSound(null, this.getX(), this.getY(), this.getZ(),
					SoundEvents.ENTITY_PLAYER_ATTACK_CRIT, SoundCategory.PLAYERS,
					actualJumpSmash ? 1.22F : (fastSmash ? 1.02F : 0.85F),
					fastSmash ? 1.70F : 1.55F);
			if (this.getWorld() instanceof ServerWorld) {
				ServerWorld sw = (ServerWorld) this.getWorld();
				sw.spawnParticles(actualJumpSmash ? ParticleTypes.FLAME : ParticleTypes.CRIT,
						this.getX(), this.getY() + 0.14, this.getZ(),
						actualJumpSmash ? (fastSmash ? 18 : 14) : (fastSmash ? 12 : 8), 0.12, 0.12, 0.12, 0.05);
			}
		}
		return true;
	}

	private int courtHalfSide(Vec3d pos) {
		BadmintonCourtGeometry.CourtSpec spec = BadmintonCourtGeometry.findCourtSpec(this.getWorld(), pos);
		return spec != null ? spec.sideSignOf(pos) : 0;
	}

	private void endPoint() {
		if (this.isPointEnded() || this.isReturning()) {
			return;
		}
		this.setPointEnded(true);
		this.setSmashShot(false);
		this.pointHadSmash = false;
		this.pointEndTicks = 0;
		this.setAwaitingServe(false);
		this.setPhysicsVelocity(Vec3d.ZERO);
		this.setVelocity(Vec3d.ZERO);
	}

	private void startReturn() {
		if (this.matchBall && !this.getWorld().isClient
				&& ScoreboardMatchRegistry.getLoadedActiveBoard(this.getWorld(), this.matchBoardPos, this.matchSessionUuid) == null) {
			this.discard();
			return;
		}
		LivingEntity recipient = resolveReturnRecipient();
		if (recipient == null || !(recipient instanceof PlayerEntity) || this.maidOwnedShuttle) {
			finishReturnSilent(recipient);
			return;
		}
		if (this.matchBall || ScoreboardMatchRegistry.findMatchBoardForShuttle(this) != null) {
			finishReturnSilent(recipient);
			return;
		}
		this.returnTicks = 0;
		this.noClip = true;
		this.setPhysicsVelocity(Vec3d.ZERO);
		this.setVelocity(Vec3d.ZERO);
		this.dataTracker.set(RETURNING, true);
	}

	private void finishReturnSilent(LivingEntity recipient) {
		if (!this.itemReturned && recipient != null) {
			this.itemReturned = true;
			if (this.matchBall) {
				ScoreboardBlockEntity board = ScoreboardMatchRegistry.getLoadedActiveBoard(
						this.getWorld(), this.matchBoardPos, this.matchSessionUuid);
				if (board != null && board.isParticipant(recipient.getUuid())
						&& !ScoreboardMatchRegistry.hasMatchBallForSession(recipient, this.matchBoardPos, this.matchSessionUuid)) {
					ItemStack stack = MatchBallHelper.createMatchBall(
							ModItems.SHUTTLECOCK, 1, this.matchBoardPos, this.matchSessionUuid);
					if (recipient instanceof ServerPlayerEntity) {
						MatchBallHelper.givePlayerMatchBall((ServerPlayerEntity) recipient, stack);
					} else if (nonPlayerReturnHandler != null) {
						nonPlayerReturnHandler.accept(recipient, stack);
					}
				}
				this.discard();
				return;
			}
			ItemStack stack = new ItemStack(ModItems.SHUTTLECOCK);
			if (recipient instanceof ServerPlayerEntity) {
				ServerPlayerEntity sp = (ServerPlayerEntity) recipient;
				boolean skipCreativeDup = sp.getAbilities().creativeMode && hasAnyShuttlecock(sp);
				if (!skipCreativeDup && !sp.giveItemStack(stack)) {
					sp.dropItem(stack, false);
				}
			} else if (nonPlayerReturnHandler != null) {
				nonPlayerReturnHandler.accept(recipient, stack);
			}
		}
		this.discard();
	}

	public void discardFromMatchCleanup() {
		if (this.matchBall) {
			this.discard();
			return;
		}
		this.refundItemBeforeDiscard();
		this.discard();
	}

	private void refundItemBeforeDiscard() {
		if (this.isRemoved() || this.itemReturned) {
			return;
		}
		LivingEntity target = resolveReturnRecipient();
		if (target == null) {
			return;
		}
		this.itemReturned = true;
		if (this.matchBall) {
			ScoreboardBlockEntity board = ScoreboardMatchRegistry.getLoadedActiveBoard(
					this.getWorld(), this.matchBoardPos, this.matchSessionUuid);
			if (board != null && board.isParticipant(target.getUuid())
					&& !ScoreboardMatchRegistry.hasMatchBallForSession(target, this.matchBoardPos, this.matchSessionUuid)) {
				ItemStack stack = MatchBallHelper.createMatchBall(
						ModItems.SHUTTLECOCK, 1, this.matchBoardPos, this.matchSessionUuid);
				if (target instanceof ServerPlayerEntity) {
					MatchBallHelper.givePlayerMatchBall((ServerPlayerEntity) target, stack);
				} else if (nonPlayerReturnHandler != null) {
					nonPlayerReturnHandler.accept(target, stack);
				}
			}
			return;
		}
		ItemStack stack = new ItemStack(ModItems.SHUTTLECOCK);
		if (target instanceof ServerPlayerEntity) {
			ServerPlayerEntity sp = (ServerPlayerEntity) target;
			boolean skipCreativeDup = sp.getAbilities().creativeMode && hasAnyShuttlecock(sp);
			if (!skipCreativeDup && !sp.giveItemStack(stack)) {
				sp.dropItem(stack, false);
			}
		} else if (nonPlayerReturnHandler != null) {
			nonPlayerReturnHandler.accept(target, stack);
		}
	}

	private static boolean hasAnyShuttlecock(ServerPlayerEntity player) {
		if (player.getOffHandStack().isOf(ModItems.SHUTTLECOCK) || player.getMainHandStack().isOf(ModItems.SHUTTLECOCK)) {
			return true;
		}
		for (int i = 0; i < player.getInventory().size(); i++) {
			if (player.getInventory().getStack(i).isOf(ModItems.SHUTTLECOCK)) {
				return true;
			}
		}
		return false;
	}

	private LivingEntity resolveReturnRecipient() {
		if (this.matchBall) {
			if (this.getWorld().isClient) {
				return null;
			}
			return ScoreboardMatchRegistry.resolveActiveMatchServerEntity(
					this.getWorld(), this.matchBoardPos, this.matchSessionUuid);
		}
		if (!this.getWorld().isClient && ScoreboardMatchRegistry.findMatchBoardForShuttle(this) == null) {
			LivingEntity matchServer = ScoreboardMatchRegistry.resolveShuttleMatchServerEntity(this);
			if (matchServer != null) {
				return matchServer;
			}
		}
		if (this.ownerUuid != null && this.getWorld() instanceof ServerWorld) {
			Entity e = ((ServerWorld) this.getWorld()).getEntity(this.ownerUuid);
			if (e instanceof LivingEntity && e.isAlive()) {
				return (LivingEntity) e;
			}
		}
		PlayerEntity closest = this.getWorld().getClosestPlayer(
				this.getX(), this.getY(), this.getZ(), 64.0, p -> p.isAlive() && !p.isSpectator());
		if (closest != null) {
			return closest;
		}
		return null;
	}

	private void tickReturning() {
		this.returnTicks++;
		this.noClip = true;
		LivingEntity target = resolveReturnRecipient();
		if (target == null) {
			if (this.returnTicks > 40) {
				this.discard();
			}
			return;
		}
		Vec3d toTarget = target.getEyePos().subtract(this.getPos());
		if (toTarget.length() < 0.95 || this.returnTicks > 40) {
			finishReturnSilent(target);
			return;
		}
		double spd = Math.min(1.40, 0.55 + 0.09 * this.returnTicks);
		Vec3d vel = toTarget.normalize().multiply(spd);
		this.setPhysicsVelocity(vel);
		this.move(MovementType.SELF, vel);
		this.updateRotationFromVec(vel);
	}

	private void updateRotationFromVec(Vec3d velocity) {
		if (velocity == null) {
			return;
		}
		if (!Double.isFinite(velocity.x) || !Double.isFinite(velocity.y) || !Double.isFinite(velocity.z)) {
			return;
		}
		double h = Math.sqrt(velocity.x * velocity.x + velocity.z * velocity.z);
		if (h > 1.0e-4) {
			float nextYaw = (float) (MathHelper.atan2(velocity.x, velocity.z) * 57.29577951308232);
			float nextPitch = (float) (-MathHelper.atan2(velocity.y, h) * 57.29577951308232);
			if (Float.isFinite(nextYaw) && Float.isFinite(nextPitch)) {
				this.setYaw(nextYaw);
				this.setPitch(MathHelper.clamp(nextPitch, -89.5F, 89.5F));
			}
		} else if (Math.abs(velocity.y) > 1.0e-4) {
			// 纯垂直飞行/急坠与 Y 轴共线时沿用现有水平 yaw，避免 atan2(0,0) 突变，仅更新安全俯仰角
			float nextPitch = velocity.y > 0.0 ? -88.0F : 88.0F;
			this.setPitch(nextPitch);
		}
	}

	@Override
	protected void writeCustomDataToNbt(NbtCompound nbt) {
		nbt.putInt("LifeTicks", this.lifeTicks);
		nbt.putBoolean("AwaitingServe", this.isAwaitingServe());
		nbt.putBoolean("MaidOwned", this.maidOwnedShuttle);
		nbt.putBoolean("MatchBall", this.matchBall);
		if (this.matchBoardPos != null) {
			nbt.putLong("MatchBoardPos", this.matchBoardPos.asLong());
		}
		if (this.matchSessionUuid != null) {
			nbt.putUuid("MatchSession", this.matchSessionUuid);
		}
		if (this.ownerUuid != null) {
			nbt.putUuid("Owner", this.ownerUuid);
		}
	}

	@Override
	protected void readCustomDataFromNbt(NbtCompound nbt) {
		this.lifeTicks = nbt.getInt("LifeTicks");
		this.setAwaitingServe(nbt.getBoolean("AwaitingServe"));
		this.maidOwnedShuttle = nbt.getBoolean("MaidOwned");
		this.matchBall = nbt.getBoolean("MatchBall");
		if (nbt.contains("MatchBoardPos")) {
			this.matchBoardPos = BlockPos.fromLong(nbt.getLong("MatchBoardPos"));
		}
		if (nbt.containsUuid("MatchSession")) {
			this.matchSessionUuid = nbt.getUuid("MatchSession");
		}
		if (nbt.containsUuid("Owner")) {
			this.ownerUuid = nbt.getUuid("Owner");
		}
	}
}
