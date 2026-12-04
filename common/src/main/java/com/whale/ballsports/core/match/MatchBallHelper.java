package com.whale.ballsports.core.match;

import com.whale.ballsports.core.registry.ModItems;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.NbtComponent;
import net.minecraft.entity.Entity;
import net.minecraft.entity.ItemEntity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtHelper;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

import java.util.List;
import java.util.UUID;

/**
 * 比赛专用临时球统一标记、校验与回收工具（Java 8 兼容）。
 *
 * <p>核心红线：只识别并清理带有 {@link #TAG_MATCH_BALL} = true 的比赛专用球，
 * 绝不触碰或干扰玩家自己合成/携带的普通羽毛球与乒乓球。</p>
 */
public final class MatchBallHelper {

	public static final String TAG_MATCH_BALL = "ballsports_match_ball";
	public static final String TAG_MATCH_POS = "ballsports_match_pos";
	public static final String TAG_MATCH_SESSION = "ballsports_match_session";

	private MatchBallHelper() {
	}

	public static boolean isBallItem(ItemStack stack) {
		return !stack.isEmpty() && (stack.isOf(ModItems.SHUTTLECOCK) || stack.isOf(ModItems.PINGPONG_BALL));
	}

	public static boolean isMatchBall(ItemStack stack) {
		if (!isBallItem(stack)) {
			return false;
		}
		NbtComponent comp = stack.get(DataComponentTypes.CUSTOM_DATA);
		if (comp == null || comp.isEmpty()) {
			return false;
		}
		return comp.copyNbt().getBoolean(TAG_MATCH_BALL);
	}

	public static BlockPos getBoardPos(ItemStack stack) {
		if (!isMatchBall(stack)) {
			return null;
		}
		NbtComponent comp = stack.get(DataComponentTypes.CUSTOM_DATA);
		if (comp == null || comp.isEmpty()) {
			return null;
		}
		NbtCompound nbt = comp.copyNbt();
		if (nbt.contains(TAG_MATCH_POS, NbtElement.LONG_TYPE)) {
			return BlockPos.fromLong(nbt.getLong(TAG_MATCH_POS));
		}
		return NbtHelper.toBlockPos(nbt, TAG_MATCH_POS).orElse(null);
	}

	public static UUID getSessionUuid(ItemStack stack) {
		if (!isMatchBall(stack)) {
			return null;
		}
		NbtComponent comp = stack.get(DataComponentTypes.CUSTOM_DATA);
		if (comp == null || comp.isEmpty()) {
			return null;
		}
		NbtCompound nbt = comp.copyNbt();
		if (!nbt.containsUuid(TAG_MATCH_SESSION)) {
			return null;
		}
		return nbt.getUuid(TAG_MATCH_SESSION);
	}

	public static ItemStack createMatchBall(Item item, int count, BlockPos boardPos, UUID sessionUuid) {
		ItemStack stack = new ItemStack(item, Math.max(1, count));
		NbtComponent.set(DataComponentTypes.CUSTOM_DATA, stack, nbt -> {
			nbt.putBoolean(TAG_MATCH_BALL, true);
			if (boardPos != null) {
				nbt.putLong(TAG_MATCH_POS, boardPos.asLong());
			}
			if (sessionUuid != null) {
				nbt.putUuid(TAG_MATCH_SESSION, sessionUuid);
			}
		});
		return stack;
	}

	public static boolean matchesSession(ItemStack stack, BlockPos boardPos, UUID sessionUuid) {
		if (!isMatchBall(stack)) {
			return false;
		}
		if (boardPos != null) {
			BlockPos p = getBoardPos(stack);
			if (!boardPos.equals(p)) {
				return false;
			}
		}
		if (sessionUuid != null) {
			UUID s = getSessionUuid(stack);
			if (!sessionUuid.equals(s)) {
				return false;
			}
		}
		return true;
	}

	public static void appendMatchBallTooltip(ItemStack stack, List<Text> tooltip) {
		if (tooltip != null && isMatchBall(stack)) {
			tooltip.add(Text.translatable("tooltip.ballsports.match_ball").formatted(Formatting.GOLD));
		}
	}

	/**
	 * 校验物品栏/指针上的比赛专用球是否仍归属于一场已加载且处于进行中/间歇状态的同场次有效比赛。
	 */
	public static boolean isValidHeldMatchBall(World world, Entity holder, ItemStack stack) {
		if (!(world instanceof ServerWorld) || !isMatchBall(stack) || !(holder instanceof LivingEntity)) {
			return false;
		}
		LivingEntity living = (LivingEntity) holder;
		if (!living.isAlive()) {
			return false;
		}
		BlockPos boardPos = getBoardPos(stack);
		UUID sessionUuid = getSessionUuid(stack);
		if (boardPos == null || sessionUuid == null) {
			return false;
		}
		ScoreboardBlockEntity board = ScoreboardMatchRegistry.getLoadedActiveBoard(world, boardPos, sessionUuid);
		if (board == null || !board.isParticipant(living.getUuid())) {
			return false;
		}
		if (board.isBadmintonMode()) {
			return stack.isOf(ModItems.SHUTTLECOCK);
		}
		return stack.isOf(ModItems.PINGPONG_BALL);
	}

	/**
	 * 校验并即时销毁持有者手中失效的比赛专用球（绝对忽略普通球）。
	 */
	public static void tickValidateHeldStack(ItemStack stack, World world, Entity entity) {
		if (world == null || world.isClient || !isMatchBall(stack)) {
			return;
		}
		if (!isValidHeldMatchBall(world, entity, stack)) {
			stack.setCount(0);
		}
	}

	public static int countPlayerMatchBalls(PlayerEntity player, BlockPos boardPos, UUID sessionUuid) {
		if (player == null) {
			return 0;
		}
		int total = 0;
		PlayerInventory inv = player.getInventory();
		for (int i = 0; i < inv.size(); i++) {
			ItemStack s = inv.getStack(i);
			if (matchesSession(s, boardPos, sessionUuid)) {
				total += s.getCount();
			}
		}
		if (player.currentScreenHandler != null) {
			ItemStack cursor = player.currentScreenHandler.getCursorStack();
			if (matchesSession(cursor, boardPos, sessionUuid)) {
				total += cursor.getCount();
			}
		}
		if (player.playerScreenHandler != null && player.playerScreenHandler != player.currentScreenHandler) {
			ItemStack cursor = player.playerScreenHandler.getCursorStack();
			if (matchesSession(cursor, boardPos, sessionUuid)) {
				total += cursor.getCount();
			}
		}
		return total;
	}

	/**
	 * 清理玩家身上的比赛专用球（主背包、快捷栏、护甲、副手以及鼠标指针抓着的槽位），同步客户端防止残影。
	 *
	 * @param maxKeep 允许保留的最大同场有效球数（非本场回收传 0；维持单球发球上限传 1）
	 * @return 清除掉的总颗数
	 */
	public static int reclaimPlayerMatchBalls(ServerPlayerEntity player,
											  BlockPos filterBoardPos, UUID filterSessionUuid,
											  boolean removeOnlyInvalid, int maxKeep) {
		if (player == null) {
			return 0;
		}
		int removed = 0;
		int kept = 0;
		boolean changed = false;

		PlayerInventory inv = player.getInventory();
		for (int i = 0; i < inv.size(); i++) {
			ItemStack s = inv.getStack(i);
			if (!shouldCleanStack(player.getWorld(), player, s, filterBoardPos, filterSessionUuid, removeOnlyInvalid)) {
				continue;
			}
			if (maxKeep > 0 && kept < maxKeep) {
				int allow = Math.min(maxKeep - kept, s.getCount());
				if (s.getCount() > allow) {
					removed += s.getCount() - allow;
					s.setCount(allow);
					changed = true;
				}
				kept += allow;
			} else {
				removed += s.getCount();
				inv.setStack(i, ItemStack.EMPTY);
				changed = true;
			}
		}

		if (player.currentScreenHandler != null) {
			ItemStack cursor = player.currentScreenHandler.getCursorStack();
			if (shouldCleanStack(player.getWorld(), player, cursor, filterBoardPos, filterSessionUuid, removeOnlyInvalid)) {
				if (maxKeep > 0 && kept < maxKeep) {
					int allow = Math.min(maxKeep - kept, cursor.getCount());
					if (cursor.getCount() > allow) {
						removed += cursor.getCount() - allow;
						cursor.setCount(allow);
						changed = true;
					}
					kept += allow;
				} else {
					removed += cursor.getCount();
					player.currentScreenHandler.setCursorStack(ItemStack.EMPTY);
					changed = true;
				}
			}
		}

		if (player.playerScreenHandler != null && player.playerScreenHandler != player.currentScreenHandler) {
			ItemStack cursor = player.playerScreenHandler.getCursorStack();
			if (shouldCleanStack(player.getWorld(), player, cursor, filterBoardPos, filterSessionUuid, removeOnlyInvalid)) {
				removed += cursor.getCount();
				player.playerScreenHandler.setCursorStack(ItemStack.EMPTY);
				changed = true;
			}
		}

		if (changed) {
			inv.markDirty();
			player.playerScreenHandler.sendContentUpdates();
			if (player.currentScreenHandler != null) {
				player.currentScreenHandler.sendContentUpdates();
				player.currentScreenHandler.syncState();
			}
		}
		return removed;
	}

	private static boolean shouldCleanStack(World world, Entity holder, ItemStack stack,
											BlockPos filterBoardPos, UUID filterSessionUuid,
											boolean removeOnlyInvalid) {
		if (!isMatchBall(stack)) {
			return false;
		}
		if (removeOnlyInvalid) {
			return !isValidHeldMatchBall(world, holder, stack);
		}
		if (filterBoardPos == null && filterSessionUuid == null) {
			return true;
		}
		return matchesSession(stack, filterBoardPos, filterSessionUuid)
				|| !isValidHeldMatchBall(world, holder, stack);
	}

	public static boolean givePlayerMatchBall(ServerPlayerEntity player, ItemStack matchBall) {
		if (player == null || matchBall.isEmpty()) {
			return false;
		}
		if (player.getOffHandStack().isEmpty()) {
			player.setStackInHand(net.minecraft.util.Hand.OFF_HAND, matchBall);
			player.getInventory().markDirty();
			if (player.currentScreenHandler != null) {
				player.currentScreenHandler.sendContentUpdates();
			}
			return true;
		}
		boolean inserted = player.giveItemStack(matchBall);
		if (inserted) {
			player.getInventory().markDirty();
			if (player.currentScreenHandler != null) {
				player.currentScreenHandler.sendContentUpdates();
			}
		}
		return inserted;
	}

	/** 立即销毁世界中的比赛专用球掉落物。 */
	public static boolean discardIfMatchBallItemEntity(ItemEntity itemEntity) {
		if (itemEntity == null) {
			return false;
		}
		ItemStack stack = itemEntity.getStack();
		if (isMatchBall(stack)) {
			itemEntity.setStack(ItemStack.EMPTY);
			itemEntity.discard();
			return true;
		}
		return false;
	}
}
