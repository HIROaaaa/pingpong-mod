package com.whale.ballsports.compat.maid;

import com.github.tartaricacid.touhoulittlemaid.api.task.IMaidTask;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.github.tartaricacid.touhoulittlemaid.util.SoundUtil;
import com.google.common.collect.Lists;
import com.mojang.datafixers.util.Pair;
import com.whale.ballsports.BallSportsMod;
import com.whale.ballsports.sport.pingpong.item.MaidPingPongPaddleItem;
import com.whale.ballsports.core.registry.ModItems;
import net.minecraft.entity.ai.brain.task.Task;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.screen.NamedScreenHandlerFactory;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.sound.SoundEvent;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;

import java.util.List;
import java.util.function.Predicate;

/**
 * 车万女仆「乒乓球对战」专属工作模式。
 */
public class MaidPingPongTask implements IMaidTask {

	public static final Identifier UID = BallSportsMod.id("ping_pong");

	@Override
	public Identifier getUid() {
		return UID;
	}

	@Override
	public ItemStack getIcon() {
		return ModItems.MAID_PINGPONG_PADDLE.getDefaultStack();
	}

	@Override
	public SoundEvent getAmbientSound(EntityMaid maid) {
		return SoundUtil.environmentSound(maid, MaidPingPongCompat.idleSound(), 0.45F);
	}

	@Override
	public List<Pair<String, Predicate<EntityMaid>>> getConditionDescription(EntityMaid maid) {
		return Lists.newArrayList(
				Pair.of("hold_maid_paddle", m -> m != null && MaidPingPongPaddleItem.isAnyMaidPaddle(m.getMainHandStack()))
		);
	}

	@Override
	public boolean enableLookAndRandomWalk(EntityMaid maid) {
		return false;
	}

	@Override
	public List<Pair<Integer, Task<? super EntityMaid>>> createBrainTasks(EntityMaid maid) {
		return Lists.newArrayList(Pair.of(5, new MaidPingPongBehavior()));
	}

	@Override
	public NamedScreenHandlerFactory getTaskConfigGuiProvider(final EntityMaid maid) {
		return MaidPingPongCompat.createTaskConfigProvider(maid);
	}

	@Override
	public String getMaidActionSummary() {
		return "Play ping pong against the player with adjustable difficulty";
	}
}
