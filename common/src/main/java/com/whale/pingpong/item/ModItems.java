package com.whale.pingpong.item;

import com.whale.pingpong.util.Registrar;
import net.minecraft.item.Item;

/** 物品注册表。 */
public final class ModItems {

	/** 乒乓球拍：主手持有，左键挥拍击球，右键搓/削。 */
	public static final Item PINGPONG_PADDLE = new PingPongPaddleItem(new Item.Settings().maxCount(1));

	/** 女仆专用乒乓球拍：交给车万女仆并在乒乓球模式下触发对战/陪练发球。 */
	public static final Item MAID_PINGPONG_PADDLE = new MaidPingPongPaddleItem(new Item.Settings().maxCount(1));

	/** 乒乓球（物品形态）：右键按住蓄力上抛，可以被球拍击打。使用不消耗（用户需求 24）。 */
	public static final Item PINGPONG_BALL = new PingPongBallItem(new Item.Settings().maxCount(16));

	/** 乒乓球馆建造核心：右键一键搭建完整室内乒乓球馆与装备箱。 */
	public static final Item PINGPONG_HALL_BUILDER = new PingPongHallBuilderItem(new Item.Settings().maxCount(1));

	/** 乒乓图鉴：匠魂风格双页精装教程手册（右键打开查阅全部机制、配方与女仆难度）。 */
	public static final Item PINGPONG_GUIDEBOOK = new PingPongGuidebookItem(new Item.Settings().maxCount(1));

	private ModItems() {
	}

	public static void register() {
		// 注册走 Registrar（M5 版本适配层）：多版本时只需改那一处
		Registrar.item("pingpong_paddle", PINGPONG_PADDLE);
		Registrar.item("maid_pingpong_paddle", MAID_PINGPONG_PADDLE);
		Registrar.item("pingpong_ball", PINGPONG_BALL);
		Registrar.item("pingpong_hall_builder", PINGPONG_HALL_BUILDER);
		Registrar.item("pingpong_guidebook", PINGPONG_GUIDEBOOK);

		// 【物品栏归属】二期是把这两件塞进原版「战斗」页签（图省事），
		// 用户要求 6 改成独立的「乒乓球」页签 —— 见 {@link ModItemGroups}。
		// 这里**不再**往 ItemGroups.COMBAT 里加，否则物品会在两个页签里重复出现。
	}
}
