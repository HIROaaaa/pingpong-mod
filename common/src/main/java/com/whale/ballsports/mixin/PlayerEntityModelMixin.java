package com.whale.ballsports.mixin;

import com.whale.ballsports.core.client.BallSportsModelPose;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.client.render.entity.model.PlayerEntityModel;
import net.minecraft.entity.LivingEntity;
import net.minecraft.util.Arm;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 把乒乓球动作写进**玩家模型骨骼**（自己与别人、第一/第三人称的玩家模型都走这里）。
 *
 * <h2>2026-11-28 回归修复：动作又由我们自己来加</h2>
 * 11/26 曾把玩家动作改成「注册 playerAnimator 的 {@code IAnimation} 层、由它调
 * {@code get3DTransform} 驱动」——用户实测「玩家的平滑弯曲动作渲染没了」。
 * 现在改回 1.9.16 里验证过的那条路，每帧在这里：
 * <ol>
 *   <li>推进一次平滑状态（{@link BallSportsModelPose#updateAndStep}）；</li>
 *   <li>把旋转**加法**到模型骨骼，并直接调 {@code IBendHelper.initBend/bend}
 *       做肘部 / 腰胯 / 膝盖的顶点弯曲（{@link BallSportsModelPose#applyToModel}）；</li>
 *   <li>再把内层骨骼的变换复制到外层皮肤（袖子 / 外套 / 裤腿），否则第二层皮肤不跟着动。</li>
 * </ol>
 *
 * <h2>为什么注入在 setAngles 的末尾</h2>
 * 原版每帧先用 {@code setAngles} 把走路摆动、手臂姿态算进 {@code ModelPart.pitch/yaw/roll}，
 * 我们在它算完之后**叠加**乒乓球动作 —— 于是「走路摆手」和「打球挥拍」能共存。
 * 用 RETURN 而不是 TAIL：这里做的是加法，TAIL 在方法提前 return 时可能命中两次，导致每帧累加。
 */
@Mixin(value = PlayerEntityModel.class, priority = 1500)
public class PlayerEntityModelMixin {

	@Inject(method = "setAngles(Lnet/minecraft/entity/LivingEntity;FFFFF)V", at = @At("RETURN"))
	private void ballsports$applyPaddlePose(LivingEntity entity, float limbAngle, float limbDistance,
										  float animationProgress, float headYaw, float headPitch,
										  CallbackInfo ci) {
		if (!(entity instanceof AbstractClientPlayerEntity)) {
			return;
		}
		AbstractClientPlayerEntity player = (AbstractClientPlayerEntity) entity;
		// 计数：这是「Mixin 到底有没有跑」的唯一直接证据（日志里看不出来，/ballsports diag 里能看）
		BallSportsModelPose.noteMixinHit();

		BallSportsModelPose.PoseState st = BallSportsModelPose.stateFor(player.getUuid());
		BallSportsModelPose.updateAndStep(st, player, MinecraftClient.getInstance().getRenderTickCounter().getTickDelta(false));
		PlayerEntityModel<?> model = (PlayerEntityModel<?>) (Object) this;
		if (st.isRest()) {
			if (BallSportsModelPose.clearModelBendsIfNeeded(st,
					model.rightArm, model.leftArm, model.body, model.rightLeg, model.leftLeg)) {
				model.rightSleeve.copyTransform(model.rightArm);
				model.leftSleeve.copyTransform(model.leftArm);
				model.jacket.copyTransform(model.body);
				model.rightPants.copyTransform(model.rightLeg);
				model.leftPants.copyTransform(model.leftLeg);
			}
			return;   // 完全回到原版姿态后就不再碰模型（空手走路保持原样，并让 Sodium 重新走快速通道）
		}

		boolean leftMain = player.getMainArm() == Arm.LEFT;
		BallSportsModelPose.applyToModel(st,
				model.rightArm, model.leftArm, model.body, model.head, model.hat,
				model.rightLeg, model.leftLeg, leftMain);

		// 【第二层皮肤】原版 setAngles 末尾只复制了一次外层，而我们在那之后又改了内层，
		// 不补这一下袖子/外套/裤腿就会和内层肢体错位
		// （bendy 已 hook copyTransform，弯曲状态也会一起拷过去）。
		model.rightSleeve.copyTransform(model.rightArm);
		model.leftSleeve.copyTransform(model.leftArm);
		model.jacket.copyTransform(model.body);
		model.rightPants.copyTransform(model.rightLeg);
		model.leftPants.copyTransform(model.leftLeg);
	}
}
