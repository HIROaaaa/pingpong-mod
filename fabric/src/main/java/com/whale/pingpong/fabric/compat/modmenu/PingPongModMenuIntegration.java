package com.whale.pingpong.fabric.compat.modmenu;

import com.terraformersmc.modmenu.api.ConfigScreenFactory;
import com.terraformersmc.modmenu.api.ModMenuApi;
import com.whale.pingpong.client.PingPongSettingsScreen;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;

/**
 * Mod Menu 配置入口：点击模组列表中的配置按钮可直接打开乒乓球设置界面。
 */
@Environment(EnvType.CLIENT)
public class PingPongModMenuIntegration implements ModMenuApi {

	@Override
	public ConfigScreenFactory<?> getModConfigScreenFactory() {
		return PingPongSettingsScreen::new;
	}
}
