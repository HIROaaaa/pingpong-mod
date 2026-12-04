package com.whale.ballsports.sport.badminton.item;

import com.whale.ballsports.core.util.BallSportsAdvancements;
import com.whale.ballsports.sport.badminton.block.BadmintonCourtBlock;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.BlockItem;
import net.minecraft.item.ItemPlacementContext;
import net.minecraft.item.ItemStack;
import net.minecraft.item.ItemUsageContext;
import net.minecraft.item.tooltip.TooltipType;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Formatting;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.World;

import java.util.List;

/**
 * 标准羽毛球场物品：手持对准空地顶面右键，沿玩家面朝方向直接铺设完整 13×25 标准羽毛球场（含界线与 1.80 格镂空球网）；
 * 放置前校验整片占地与球网空间是否被阻挡或越界，也可作为核心材料合成「羽毛球馆建造核心」。
 */
public class BadmintonCourtItem extends BlockItem {

	public BadmintonCourtItem(Block block, Settings settings) {
		super(block, settings);
	}

	@Override
	public void appendTooltip(ItemStack stack, TooltipContext context, List<Text> tooltip, TooltipType type) {
		tooltip.add(Text.translatable("item.ballsports.badminton_court.tip1").formatted(Formatting.AQUA));
		tooltip.add(Text.translatable("item.ballsports.badminton_court.tip2").formatted(Formatting.GRAY));
		super.appendTooltip(stack, context, tooltip, type);
	}

	@Override
	public ActionResult useOnBlock(ItemUsageContext context) {
		World world = context.getWorld();
		PlayerEntity player = context.getPlayer();
		ItemPlacementContext placementCtx = new ItemPlacementContext(context);
		if (!placementCtx.canPlace()) {
			if (!world.isClient && player != null) {
				BlockPos p = placementCtx.getBlockPos();
				player.sendMessage(Text.translatable("message.ballsports.badminton_court.blocked",
						BadmintonCourtBlock.WIDTH, BadmintonCourtBlock.LENGTH,
						p.getX(), p.getY(), p.getZ()).formatted(Formatting.RED), true);
			}
			return ActionResult.FAIL;
		}

		BlockPos anchorPos = placementCtx.getBlockPos();
		Direction forward = context.getHorizontalPlayerFacing();
		boolean alongX = forward.getAxis() == Direction.Axis.X;
		BlockPos corePos = anchorPos.offset(forward, BadmintonCourtBlock.CENTER_U);
		BlockPos origin = BadmintonCourtBlock.originFromCenter(corePos, alongX);

		for (int u = 0; u < BadmintonCourtBlock.LENGTH; u++) {
			for (int v = 0; v < BadmintonCourtBlock.WIDTH; v++) {
				BlockPos floorPos = BadmintonCourtBlock.posFor(origin, alongX, u, v);
				if (!world.isInBuildLimit(floorPos)) {
					if (!world.isClient && player != null) {
						player.sendMessage(Text.translatable("message.ballsports.badminton_court.out_of_bounds")
								.formatted(Formatting.RED), true);
					}
					return ActionResult.FAIL;
				}
				BlockState floorState = world.getBlockState(floorPos);
				if (!floorState.isReplaceable() || !floorState.getFluidState().isEmpty()) {
					if (!world.isClient && player != null) {
						player.sendMessage(Text.translatable("message.ballsports.badminton_court.blocked",
								BadmintonCourtBlock.WIDTH, BadmintonCourtBlock.LENGTH,
								floorPos.getX(), floorPos.getY(), floorPos.getZ()).formatted(Formatting.RED), true);
					}
					return ActionResult.FAIL;
				}
				if (u == BadmintonCourtBlock.CENTER_U) {
					for (int dy = 1; dy <= 2; dy++) {
						BlockPos netPos = floorPos.up(dy);
						if (!world.isInBuildLimit(netPos)) {
							if (!world.isClient && player != null) {
								player.sendMessage(Text.translatable("message.ballsports.badminton_court.out_of_bounds")
										.formatted(Formatting.RED), true);
							}
							return ActionResult.FAIL;
						}
						BlockState netState = world.getBlockState(netPos);
						if (!netState.isReplaceable() || !netState.getFluidState().isEmpty()) {
							if (!world.isClient && player != null) {
								player.sendMessage(Text.translatable("message.ballsports.badminton_court.blocked",
										BadmintonCourtBlock.WIDTH, BadmintonCourtBlock.LENGTH,
										netPos.getX(), netPos.getY(), netPos.getZ()).formatted(Formatting.RED), true);
							}
							return ActionResult.FAIL;
						}
					}
				}
			}
		}

		if (!world.isClient) {
			BadmintonCourtBlock.placeWholeCourt(world, corePos, alongX, Block.NOTIFY_ALL);

			// 若玩家刚好站在铺设区域边缘内，轻托至球场顶面上方避免卡脚
			if (player != null) {
				int sizeX = alongX ? BadmintonCourtBlock.LENGTH : BadmintonCourtBlock.WIDTH;
				int sizeZ = alongX ? BadmintonCourtBlock.WIDTH : BadmintonCourtBlock.LENGTH;
				if (player.getX() >= origin.getX() - 0.35 && player.getX() <= origin.getX() + sizeX + 0.35
						&& player.getZ() >= origin.getZ() - 0.35 && player.getZ() <= origin.getZ() + sizeZ + 0.35
						&& player.getY() >= origin.getY() - 0.15 && player.getY() < origin.getY() + 1.0) {
					player.requestTeleport(player.getX(), origin.getY() + 1.02, player.getZ());
				}
			}

			world.playSound(null, anchorPos, SoundEvents.BLOCK_WOOL_PLACE, SoundCategory.BLOCKS, 1.0F, 1.0F);
			world.playSound(null, anchorPos, SoundEvents.BLOCK_WOOD_PLACE, SoundCategory.BLOCKS, 0.55F, 1.15F);

			if (player instanceof ServerPlayerEntity) {
				BallSportsAdvancements.grant((ServerPlayerEntity) player, "place_table");
				player.sendMessage(Text.translatable("message.ballsports.badminton_court.placed")
						.formatted(Formatting.GREEN), true);
			}
			if (player == null || !player.getAbilities().creativeMode) {
				context.getStack().decrement(1);
			}
		}

		return ActionResult.success(world.isClient);
	}
}
