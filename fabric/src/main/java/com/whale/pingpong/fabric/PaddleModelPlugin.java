package com.whale.pingpong.fabric;

import com.whale.pingpong.PingPongMod;
import com.whale.pingpong.client.PaddleBakedModel;
import net.fabricmc.fabric.api.client.model.loading.v1.ModelLoadingPlugin;
import net.fabricmc.fabric.api.client.model.loading.v1.ModelModifier;
import net.minecraft.client.util.ModelIdentifier;

/**
 * 把球拍物品模型替换为代码生成的真 3D 烘焙模型（MC 1.21.1 Fabric）。
 */
public final class PaddleModelPlugin implements ModelLoadingPlugin {

	private static final ModelIdentifier PADDLE_MODEL =
			ModelIdentifier.ofInventoryVariant(PingPongMod.id("pingpong_paddle"));
	private static final ModelIdentifier MAID_PADDLE_MODEL =
			ModelIdentifier.ofInventoryVariant(PingPongMod.id("maid_pingpong_paddle"));

	private PaddleModelPlugin() {
	}

	public static void register() {
		ModelLoadingPlugin.register(new PaddleModelPlugin());
		PingPongMod.LOGGER.info("[pingpong] 已注册 Fabric 1.21.1 球拍 3D 模型替换插件");
	}

	@Override
	public void onInitializeModelLoader(Context pluginContext) {
		pluginContext.modifyModelAfterBake().register(ModelModifier.WRAP_PHASE, (model, context) -> {
			ModelIdentifier topId = context.topLevelId();
			if (model == null || topId == null) {
				return model;
			}
			if (PADDLE_MODEL.equals(topId)) {
				return new PaddleBakedModel(model, true);
			}
			if (MAID_PADDLE_MODEL.equals(topId)) {
				return new PaddleBakedModel(model, false);
			}
			return model;
		});
	}
}
