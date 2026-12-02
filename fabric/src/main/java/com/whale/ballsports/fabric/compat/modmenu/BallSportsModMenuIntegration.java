package com.whale.ballsports.fabric.compat.modmenu;

import com.terraformersmc.modmenu.api.ConfigScreenFactory;
import com.terraformersmc.modmenu.api.ModMenuApi;
import com.whale.ballsports.core.client.BallSportsSettingsScreen;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;

/**
 * Mod Menu 配置入口：点击模组列表中的配置按钮可直接打开乒乓球设置界面。
 */
@Environment(EnvType.CLIENT)
public class BallSportsModMenuIntegration implements ModMenuApi {

	@Override
	public ConfigScreenFactory<?> getModConfigScreenFactory() {
		return BallSportsSettingsScreen::new;
	}
}
