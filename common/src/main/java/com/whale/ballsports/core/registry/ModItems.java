package com.whale.ballsports.core.registry;


import com.whale.ballsports.core.item.BallSportsGuidebookItem;
import com.whale.ballsports.sport.pingpong.item.GiantMaidPingPongPaddleItem;
import com.whale.ballsports.sport.pingpong.item.GiantPingPongHallBuilderItem;
import com.whale.ballsports.sport.pingpong.item.MaidPingPongPaddleItem;
import com.whale.ballsports.sport.pingpong.item.PingPongBallItem;
import com.whale.ballsports.sport.pingpong.item.PingPongHallBuilderItem;
import com.whale.ballsports.sport.pingpong.item.PingPongPaddleItem;
import com.whale.ballsports.core.registry.Registrar;
import net.minecraft.item.Item;

/** 物品注册表。 */
public final class ModItems {

	/** 乒乓球拍：主手持有，左键挥拍击球，右键搓/削。 */
	public static Item PINGPONG_PADDLE;

	/** 女仆专用乒乓球拍：交给车万女仆并在乒乓球模式下触发对战/陪练发球。 */
	public static Item MAID_PINGPONG_PADDLE;

	/** 大型女仆专用乒乓球拍：2.8x 放大模型，扩大扫拍范围并适配巨型球台。 */
	public static Item GIANT_MAID_PINGPONG_PADDLE;

	/** 乒乓球（物品形态）：右键按住蓄力上抛，可以被球拍击打。使用不消耗（用户需求 24）。 */
	public static Item PINGPONG_BALL;

	/** 乒乓球馆建造核心：右键一键搭建完整室内乒乓球馆与装备箱。 */
	public static Item PINGPONG_HALL_BUILDER;

	/** 巨型乒乓球馆建造核心：右键一键搭建 45×63×22 巨型赛事球馆与 19×31 巨型球台。 */
	public static Item GIANT_PINGPONG_HALL_BUILDER;

	/** 乒乓图鉴：匠魂风格双页精装教程手册（右键打开查阅全部机制、配方与女仆难度）。 */
	public static Item PINGPONG_GUIDEBOOK;

	private ModItems() {
	}

	public static void register() {
		// 注册走 Registrar（延迟构造，避免 Forge 注册表已冻结报错）
		Registrar.item("pingpong_paddle", () -> new PingPongPaddleItem(new Item.Settings().maxCount(1)), v -> PINGPONG_PADDLE = v);
		Registrar.item("maid_pingpong_paddle", () -> new MaidPingPongPaddleItem(new Item.Settings().maxCount(1)), v -> MAID_PINGPONG_PADDLE = v);
		Registrar.item("giant_maid_pingpong_paddle", () -> new GiantMaidPingPongPaddleItem(new Item.Settings().maxCount(1)), v -> GIANT_MAID_PINGPONG_PADDLE = v);
		Registrar.item("pingpong_ball", () -> new PingPongBallItem(new Item.Settings().maxCount(16)), v -> PINGPONG_BALL = v);
		Registrar.item("pingpong_hall_builder", () -> new PingPongHallBuilderItem(new Item.Settings().maxCount(1)), v -> PINGPONG_HALL_BUILDER = v);
		Registrar.item("giant_pingpong_hall_builder", () -> new GiantPingPongHallBuilderItem(new Item.Settings().maxCount(1)), v -> GIANT_PINGPONG_HALL_BUILDER = v);
		Registrar.item("pingpong_guidebook", () -> new BallSportsGuidebookItem(new Item.Settings().maxCount(1)), v -> PINGPONG_GUIDEBOOK = v);

		// 【物品栏归属】二期是把这两件塞进原版「战斗」页签（图省事），
		// 用户要求 6 改成独立的「乒乓球」页签 —— 见 {@link ModItemGroups}。
		// 这里**不再**往 ItemGroups.COMBAT 里加，否则物品会在两个页签里重复出现。
	}
}
