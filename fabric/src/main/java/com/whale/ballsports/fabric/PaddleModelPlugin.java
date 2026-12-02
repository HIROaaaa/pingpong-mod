package com.whale.ballsports.fabric;

import com.whale.ballsports.sport.pingpong.client.PaddleBakedModel;
import com.whale.ballsports.core.client.BallSportsClientState;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.model.loading.v1.ModelLoadingPlugin;
import net.fabricmc.fabric.api.client.model.loading.v1.ModelModifier;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.util.ModelIdentifier;
import net.minecraft.util.Identifier;

/**
 * 把球拍的物品模型**换成代码生成的自定义 3D 模型**（{@link PaddleBakedModel}）。
 *
 * <h2>做法</h2>
 * 用 Fabric 的 {@code ModelLoadingPlugin} + {@code modifyModelAfterBake}：
 * 资源重载烘焙完成后，如果这个模型正是球拍（{@code pingpong:pingpong_paddle#inventory}），
 * 就把烘焙结果**包一层** —— 外层是我们的自定义 3D 几何，其余设置（display 变换、粒子贴图、
 * 环境光、覆盖表）全部透传原模型。
 */
public final class PaddleModelPlugin implements ModelLoadingPlugin {

	/** 物品烘焙时的 ModelIdentifier 带有 #inventory 变体（普通 Identifier("pingpong", "item/pingpong_paddle") 不会命中） */
	private static final ModelIdentifier PADDLE_MODEL =
			new ModelIdentifier(new Identifier("pingpong", "pingpong_paddle"), "inventory");
	private static final ModelIdentifier MAID_PADDLE_MODEL =
			new ModelIdentifier(new Identifier("pingpong", "maid_pingpong_paddle"), "inventory");
	private static final ModelIdentifier GIANT_MAID_PADDLE_MODEL =
			new ModelIdentifier(new Identifier("pingpong", "giant_maid_pingpong_paddle"), "inventory");

	private static boolean loggedOnce;
	private static int tickCounter;
	private static boolean autoCheckDone;

	private PaddleModelPlugin() {
	}

	public static void register() {
		ModelLoadingPlugin.register(new PaddleModelPlugin());
		com.whale.ballsports.BallSportsMod.LOGGER.info("[ballsports] 已注册球拍模型替换插件（等待资源重载烘焙）");

		// 开发自检：进世界后自动拿到球拍并截图，供开发端核对渲染结果
		//
		// 【开关用标志文件 + 绝对路径】前面试过环境变量、系统属性、相对路径标志文件，
		// 都没稳定生效（Gradle 启的 Java 进程继承情况不一，相对路径还取决于工作目录）。
		// 现在用 Minecraft 自己的 runDirectory 拼绝对路径，最可靠。
		boolean autocheck = System.getenv("PINGPONG_AUTOCHECK") != null
				|| System.getProperty("pingpong.autocheck") != null
				|| new java.io.File(MinecraftClient.getInstance().runDirectory, "PINGPONG_AUTOCHECK").exists();
		if (autocheck) {
			com.whale.ballsports.BallSportsMod.LOGGER.info("[ballsports] 自检模式已开启（会给自己发球拍并截图）");
			ClientTickEvents.END_CLIENT_TICK.register(client -> {
				if (autoCheckDone || client.player == null || client.getNetworkHandler() == null) {
					return;
				}
				tickCounter++;
				// 先进世界并给玩家一个球拍（命令会被服务端立即执行，并回显结果）
				if (tickCounter == 40) {
					com.whale.ballsports.BallSportsMod.LOGGER.info("[ballsports] 自检：给自己球拍、球台与球");
					client.getNetworkHandler().sendChatCommand("clear @s");
					client.getNetworkHandler().sendChatCommand("fill ~-6 ~-2 ~-6 ~6 ~4 ~6 air replace pingpong:pingpong_table");
					client.getNetworkHandler().sendChatCommand("give @s pingpong:pingpong_paddle");
					client.getNetworkHandler().sendChatCommand("give @s pingpong:pingpong_table");
					client.getNetworkHandler().sendChatCommand("gamemode creative");
					client.getNetworkHandler().sendChatCommand("time set noon");
					if (client.player != null) {
						client.player.setPitch(25.0F);
					}
				} else if (tickCounter == 55 && client.player != null) {
					// 在玩家前方放一张真实的 3×4 球台并召唤一颗大球，用于校验建模与尺度
					client.player.getInventory().selectedSlot = 1;
				} else if (tickCounter == 57) {
					client.options.useKey.setPressed(true);
				} else if (tickCounter == 59 && client.player != null) {
					client.options.useKey.setPressed(false);
					client.player.getInventory().selectedSlot = 0;
					client.getNetworkHandler().sendChatCommand("summon pingpong:pingpong_ball ~ ~1.3 ~2");
				} else if (tickCounter == 65) {
					com.whale.ballsports.BallSportsMod.LOGGER.info("[ballsports] 自检：截图（第一人称球桌与球）");
					net.minecraft.client.util.ScreenshotRecorder.saveScreenshot(
							client.runDirectory, client.getFramebuffer(), text -> { });
				} else if (tickCounter == 70) {
					// 把视角转向空地一侧避免相机贴到身后的球台，再用第三人称正面平视拍清球拍
					if (client.player != null) {
						client.player.setYaw(client.player.getYaw() + 180.0F);
						client.player.setPitch(-10.0F);
					}
					client.options.setPerspective(net.minecraft.client.option.Perspective.THIRD_PERSON_FRONT);
				} else if (tickCounter == 80) {
					com.whale.ballsports.BallSportsMod.LOGGER.info("[ballsports] 自检：截图（第三人称正面待机）");
					net.minecraft.client.util.ScreenshotRecorder.saveScreenshot(
							client.runDirectory, client.getFramebuffer(), text -> { });
					client.options.setPerspective(net.minecraft.client.option.Perspective.THIRD_PERSON_BACK);
				} else if (tickCounter == 85) {
					com.whale.ballsports.BallSportsMod.LOGGER.info("[ballsports] 自检：截图（第三人称背面待机）");
					net.minecraft.client.util.ScreenshotRecorder.saveScreenshot(
							client.runDirectory, client.getFramebuffer(), text -> { });
					client.options.setPerspective(net.minecraft.client.option.Perspective.THIRD_PERSON_FRONT);
					client.options.useKey.setPressed(true);
				} else if (tickCounter == 106) {
					com.whale.ballsports.BallSportsMod.LOGGER.info("[ballsports] 自检：截图（第三人称削球蓄满力引拍）");
					net.minecraft.client.util.ScreenshotRecorder.saveScreenshot(
							client.runDirectory, client.getFramebuffer(), text -> { });
					client.options.useKey.setPressed(false);
				} else if (tickCounter == 110) {
					com.whale.ballsports.BallSportsMod.LOGGER.info("[ballsports] 自检：截图（第三人称削球下切）");
					net.minecraft.client.util.ScreenshotRecorder.saveScreenshot(
							client.runDirectory, client.getFramebuffer(), text -> { });
				} else if (tickCounter == 116) {
					if (BallSportsClientState.hand() == com.whale.ballsports.core.util.PlayerHand.FOREHAND) {
						BallSportsClientState.switchHand();
					}
				} else if (tickCounter == 124) {
					com.whale.ballsports.BallSportsMod.LOGGER.info("[ballsports] 自检：截图（第三人称反手待机）");
					net.minecraft.client.util.ScreenshotRecorder.saveScreenshot(
							client.runDirectory, client.getFramebuffer(), text -> { });
					client.options.useKey.setPressed(true);
				} else if (tickCounter == 144) {
					com.whale.ballsports.BallSportsMod.LOGGER.info("[ballsports] 自检：截图（第三人称反手削球蓄满力引拍）");
					net.minecraft.client.util.ScreenshotRecorder.saveScreenshot(
							client.runDirectory, client.getFramebuffer(), text -> { });
					client.options.useKey.setPressed(false);
				} else if (tickCounter > 152) {
					client.options.useKey.setPressed(false);
					autoCheckDone = true;
				}
			});
		}
	}

	@Override
	public void onInitializeModelLoader(Context pluginContext) {
		pluginContext.modifyModelAfterBake().register(ModelModifier.WRAP_PHASE, (model, context) -> {
			Identifier id = context.id();
			/*
			 * 【诊断为什么只认自己的命名空间】上一版把"第一次回调"打出来，结果收到的是
			 * `minecraft:block/vine`（主菜单先烘焙方块模型）—— 那是无关噪声。
			 * 现在只记录本模组的模型，于是"物品模型有没有被替换"一眼可判。
			 */
			if (id != null && "pingpong".equals(id.getNamespace())) {
				com.whale.ballsports.BallSportsMod.LOGGER.info(
						"[ballsports] 模型烘焙回调：收到 {}（期望 {}）", id, PADDLE_MODEL);
			}
			if (model == null || (!PADDLE_MODEL.equals(id) && !MAID_PADDLE_MODEL.equals(id) && !GIANT_MAID_PADDLE_MODEL.equals(id))) {
				return model;
			}
			boolean giant = GIANT_MAID_PADDLE_MODEL.equals(id);
			float scale = giant ? com.whale.ballsports.sport.pingpong.item.GiantMaidPingPongPaddleItem.MODEL_SCALE : 1.0F;
			com.whale.ballsports.BallSportsMod.LOGGER.info(
					"[ballsports] 球拍模型已换成代码生成的几何（scale={}）", scale);
			return new PaddleBakedModel(model, PADDLE_MODEL.equals(id), scale);
		});
	}
}
