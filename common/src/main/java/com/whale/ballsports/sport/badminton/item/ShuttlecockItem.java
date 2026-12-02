package com.whale.ballsports.sport.badminton.item;

import com.whale.ballsports.core.match.ScoreboardMatchRegistry;
import com.whale.ballsports.sport.badminton.entity.ShuttlecockEntity;
import com.whale.ballsports.sport.badminton.physics.BadmintonCourtGeometry;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.Hand;
import net.minecraft.util.TypedActionResult;
import net.minecraft.util.UseAction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;

/**
 * 羽毛球物品形态：右键按住蓄力垂直抛球（准备发球/自由练习），非创造模式正常消耗并由回合结束返还。
 */
public class ShuttlecockItem extends Item {

	public static final int MAX_CHARGE_TICKS = 14;
	private static final double MIN_TOSS_SPEED = 0.22;
	private static final double MAX_TOSS_SPEED = 0.34;

	public ShuttlecockItem(Settings settings) {
		super(settings);
	}

	@Override
	public int getMaxUseTime(ItemStack stack) {
		return 72000;
	}

	@Override
	public UseAction getUseAction(ItemStack stack) {
		return UseAction.BOW;
	}

	@Override
	public TypedActionResult<ItemStack> use(World world, PlayerEntity user, Hand hand) {
		ItemStack stack = user.getStackInHand(hand);
		if (hand == Hand.OFF_HAND
				&& user.getMainHandStack().getItem() instanceof BadmintonRacketItem
				&& hasLiveRallyShuttleNear(world, user.getPos())) {
			return TypedActionResult.pass(stack);
		}
		if (!world.isClient) {
			BadmintonCourtGeometry.CourtSpec spec = BadmintonCourtGeometry.findCourtSpec(world, user.getPos());
			Vec3d ref = spec != null ? spec.center : user.getPos();
			if (!ScoreboardMatchRegistry.checkServeAllowed(user, ref)) {
				return TypedActionResult.fail(stack);
			}
			com.whale.ballsports.core.match.ScoreboardBlockEntity board =
					ScoreboardMatchRegistry.findActiveMatchNear(world, ref);
			if (board != null && hasActiveMatchShuttle(world, spec, user.getPos())) {
				return TypedActionResult.fail(stack);
			}
		}
		user.setCurrentHand(hand);
		return TypedActionResult.consume(stack);
	}

	public static boolean hasLiveRallyShuttleNear(World world, Vec3d pos) {
		if (world == null || pos == null) {
			return false;
		}
		net.minecraft.util.math.Box box = net.minecraft.util.math.Box.of(pos, 48.0, 256.0, 48.0);
		return !world.getEntitiesByClass(
				ShuttlecockEntity.class, box,
				s -> s != null && !s.isRemoved() && !s.isReturning() && !s.isPointEnded() && !s.isAwaitingServe()).isEmpty();
	}

	@Override
	public void onStoppedUsing(ItemStack stack, World world, LivingEntity user, int remainingUseTicks) {
		if (world.isClient || stack.isEmpty()) {
			return;
		}
		BadmintonCourtGeometry.CourtSpec spec = BadmintonCourtGeometry.findCourtSpec(world, user.getPos());
		Vec3d ref = spec != null ? spec.center : user.getPos();
		if (user instanceof PlayerEntity) {
			PlayerEntity player = (PlayerEntity) user;
			if (!ScoreboardMatchRegistry.checkServeAllowed(player, ref)) {
				return;
			}
		}
		com.whale.ballsports.core.match.ScoreboardBlockEntity board =
				ScoreboardMatchRegistry.findActiveMatchNear(world, ref);
		if (board != null && hasActiveMatchShuttle(world, spec, user.getPos())) {
			return;
		}
		int usedTicks = this.getMaxUseTime(stack) - remainingUseTicks;
		double ratio = chargeRatio(usedTicks);
		double tossSpeed = MIN_TOSS_SPEED + (MAX_TOSS_SPEED - MIN_TOSS_SPEED) * ratio;

		ShuttlecockEntity.toss(world, user, tossSpeed);
		if (!(user instanceof PlayerEntity) || !((PlayerEntity) user).getAbilities().creativeMode) {
			stack.decrement(1);
		}
		world.playSound(null, user.getX(), user.getY(), user.getZ(),
				SoundEvents.ENTITY_SNOWBALL_THROW, SoundCategory.PLAYERS,
				0.55F, (float) (1.15 + 0.25 * ratio));
	}

	private static boolean hasActiveMatchShuttle(World world, BadmintonCourtGeometry.CourtSpec spec, Vec3d fallbackPos) {
		Vec3d center = spec != null ? spec.center : fallbackPos;
		net.minecraft.util.math.Box box = net.minecraft.util.math.Box.of(center, 64.0, 256.0, 64.0);
		return !world.getEntitiesByClass(
				ShuttlecockEntity.class, box,
				s -> s != null && !s.isRemoved() && !s.isReturning() && !s.isPointEnded()).isEmpty();
	}

	public static double chargeRatio(int usedTicks) {
		return MathHelper.clamp(usedTicks / (double) MAX_CHARGE_TICKS, 0.15, 1.0);
	}
}
