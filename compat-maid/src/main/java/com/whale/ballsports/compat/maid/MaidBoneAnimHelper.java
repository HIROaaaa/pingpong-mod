package com.whale.ballsports.compat.maid;

import com.github.tartaricacid.simplebedrockmodel.client.bedrock.model.BedrockPart;
import com.github.tartaricacid.touhoulittlemaid.client.model.bedrock.BedrockModel;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.geo.animated.AnimatedGeoBone;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.geo.animated.AnimatedGeoModel;
import com.whale.ballsports.core.client.EntityAnimCache;
import net.minecraft.entity.LivingEntity;

import java.util.HashMap;
import java.util.Map;

/**
 * 第 1 层车万女仆骨架驱动（客户端专用）：
 * 同时兼容 TLM 默认 Bedrock 模型（armLeft/armRight）与 GeckoLib 高精模型（酒狐/雪狐 winefox LeftArm/RightArm/LeftForeArm/RightForeArm/UpperBody），
 * 将挥拍发球/正反手/扣杀/低手兜捞与胜利高举双手庆祝写入实际手臂与上半身骨骼。
 */
public final class MaidBoneAnimHelper {

	private MaidBoneAnimHelper() {
	}

	public static void applyToBedrock(BedrockModel<?> model, LivingEntity entity) {
		if (model == null || entity == null) {
			return;
		}
		EntityAnimCache.BonePose pose = EntityAnimCache.sample(entity.getId());
		if (pose == null) {
			return;
		}
		BedrockPart rightArm = model.getRightArm();
		BedrockPart leftArm = model.getLeftArm();
		HashMap<String, BedrockPart> map = model.getModelMap();
		BedrockPart body = firstBedrock(map, "body", "upperBody", "waist", "torso");

		if (pose.celebrateActive) {
			if (rightArm != null) {
				rightArm.xRot = rightArm.getInitRotX() + pose.rightArmRotX;
				rightArm.yRot = rightArm.getInitRotY() + pose.rightArmRotY;
				rightArm.zRot = rightArm.getInitRotZ() + pose.rightArmRotZ;
			}
			if (leftArm != null) {
				leftArm.xRot = leftArm.getInitRotX() + pose.leftArmRotX;
				leftArm.yRot = leftArm.getInitRotY() + pose.leftArmRotY;
				leftArm.zRot = leftArm.getInitRotZ() + pose.leftArmRotZ;
			}
			if (body != null) {
				body.xRot += pose.bodyRotX;
				body.yRot += pose.bodyRotY;
				body.zRot += pose.bodyRotZ;
			}
			return;
		}

		// 挥拍/发球期间同样基于初始静态角权威覆盖，彻底屏蔽原版 walk/attackTime 摆臂冲突
		if (rightArm != null) {
			rightArm.xRot = rightArm.getInitRotX() + pose.rightArmRotX + 0.45F * pose.rightForeArmRotX;
			rightArm.yRot = rightArm.getInitRotY() + pose.rightArmRotY;
			rightArm.zRot = rightArm.getInitRotZ() + pose.rightArmRotZ;
		}
		if (leftArm != null) {
			leftArm.xRot = leftArm.getInitRotX() + pose.leftArmRotX + 0.35F * pose.leftForeArmRotX;
			leftArm.yRot = leftArm.getInitRotY() + pose.leftArmRotY;
			leftArm.zRot = leftArm.getInitRotZ() + pose.leftArmRotZ;
		}
		if (body != null) {
			body.xRot += pose.bodyRotX;
			body.yRot += pose.bodyRotY;
			body.zRot += pose.bodyRotZ;
		}
	}

	public static void applyToGecko(AnimatedGeoModel model, LivingEntity entity) {
		if (model == null || entity == null) {
			return;
		}
		EntityAnimCache.BonePose pose = EntityAnimCache.sample(entity.getId());
		if (pose == null) {
			return;
		}
		Map<String, AnimatedGeoBone> bones = model.bones();
		AnimatedGeoBone rightArm = firstGeo(bones, "RightArm", "armRight");
		if (rightArm == null) {
			rightArm = model.rightArm();
		}
		AnimatedGeoBone rightFore = firstGeo(bones, "RightForeArm", "armRightFore", "RightHand");
		AnimatedGeoBone leftArm = firstGeo(bones, "LeftArm", "armLeft");
		if (leftArm == null) {
			leftArm = model.leftArm();
		}
		AnimatedGeoBone leftFore = firstGeo(bones, "LeftForeArm", "armLeftFore", "LeftHand");
		AnimatedGeoBone body = firstGeo(bones, "UpperBody", "UpBody", "AllBody", "body", "Body");

		// 权威写入 initialSnapshot + pose，彻底不被 GeckoLib idle / swing_hand 动画控制器覆盖或抵消
		// 注意：TLM GeckoLib 的 RawBoneKeyFrame 与 GeoBuilder 对 X/Y 轴旋转取反、Z 轴保持不变（对应 LivingEntityRenderer scale(-1,-1,1)），
		// 因此将 Bedrock 规范角（-X 前抬，+Y 右转，+Z 右臂外展）映射至 GeoBone 须对 pose.rotX 与 pose.rotY 取反、pose.rotZ 保持正号。
		if (rightArm != null) {
			float initX = rightArm.getInitialSnapshot().rotationValueX;
			float initY = rightArm.getInitialSnapshot().rotationValueY;
			float initZ = rightArm.getInitialSnapshot().rotationValueZ;
			float extraPitch = (!pose.celebrateActive && rightFore == null) ? (0.45F * pose.rightForeArmRotX) : 0.0F;
			rightArm.setRotation(
					initX - (pose.rightArmRotX + extraPitch),
					initY - pose.rightArmRotY,
					initZ + pose.rightArmRotZ);
		}
		if (rightFore != null) {
			rightFore.setRotationX(rightFore.getInitialSnapshot().rotationValueX - pose.rightForeArmRotX);
		}
		if (leftArm != null) {
			float initX = leftArm.getInitialSnapshot().rotationValueX;
			float initY = leftArm.getInitialSnapshot().rotationValueY;
			float initZ = leftArm.getInitialSnapshot().rotationValueZ;
			float extraLeft = (!pose.celebrateActive && leftFore == null) ? (0.35F * pose.leftForeArmRotX) : 0.0F;
			leftArm.setRotation(
					initX - (pose.leftArmRotX + extraLeft),
					initY - pose.leftArmRotY,
					initZ + pose.leftArmRotZ);
		}
		if (leftFore != null) {
			leftFore.setRotationX(leftFore.getInitialSnapshot().rotationValueX - pose.leftForeArmRotX);
		}
		if (body != null) {
			body.addRotation(-pose.bodyRotX, -pose.bodyRotY, pose.bodyRotZ);
		}
	}

	private static BedrockPart firstBedrock(HashMap<String, BedrockPart> map, String... names) {
		if (map == null) {
			return null;
		}
		for (int i = 0; i < names.length; i++) {
			BedrockPart p = map.get(names[i]);
			if (p != null) {
				return p;
			}
		}
		return null;
	}

	private static AnimatedGeoBone firstGeo(Map<String, AnimatedGeoBone> map, String... names) {
		if (map == null) {
			return null;
		}
		for (int i = 0; i < names.length; i++) {
			AnimatedGeoBone b = map.get(names[i]);
			if (b != null) {
				return b;
			}
		}
		return null;
	}
}
