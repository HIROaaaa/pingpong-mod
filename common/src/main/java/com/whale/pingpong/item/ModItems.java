package com.whale.pingpong.item;

import com.whale.pingpong.PingPongMod;
import com.whale.pingpong.util.Registrar;
import net.minecraft.item.Item;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;

/** 物品注册表（MC 1.21.4+ 需先绑定 RegistryKey）。 */
public final class ModItems {

	private static Item.Settings itemSettings(String path) {
		return new Item.Settings().registryKey(RegistryKey.of(RegistryKeys.ITEM, PingPongMod.id(path)));
	}

	/** 乒乓球拍：主手持有，左键挥拍击球，右键搓/削。 */
	public static Item PINGPONG_PADDLE;

	/** 女仆专用乒乓球拍：保留物品与配方（联动在对应支持版本生效）。 */
	public static Item MAID_PINGPONG_PADDLE;

	/** 乒乓球（物品形态）：右键按住蓄力上抛，可以被球拍击打。 */
	public static Item PINGPONG_BALL;

	/** 乒乓球馆建造核心：右键一键搭建完整室内乒乓球馆与装备箱。 */
	public static Item PINGPONG_HALL_BUILDER;

	/** 乒乓图鉴：匠魂风格双页精装教程手册（右键打开查阅全部机制、配方与女仆难度）。 */
	public static Item PINGPONG_GUIDEBOOK;

	private ModItems() {
	}

	public static void register() {
		Registrar.item("pingpong_paddle", () -> new PingPongPaddleItem(itemSettings("pingpong_paddle").maxCount(1)), v -> PINGPONG_PADDLE = v);
		Registrar.item("maid_pingpong_paddle", () -> new MaidPingPongPaddleItem(itemSettings("maid_pingpong_paddle").maxCount(1)), v -> MAID_PINGPONG_PADDLE = v);
		Registrar.item("pingpong_ball", () -> new PingPongBallItem(itemSettings("pingpong_ball").maxCount(16)), v -> PINGPONG_BALL = v);
		Registrar.item("pingpong_hall_builder", () -> new PingPongHallBuilderItem(itemSettings("pingpong_hall_builder").maxCount(1)), v -> PINGPONG_HALL_BUILDER = v);
		Registrar.item("pingpong_guidebook", () -> new PingPongGuidebookItem(itemSettings("pingpong_guidebook").maxCount(1)), v -> PINGPONG_GUIDEBOOK = v);
	}
}
