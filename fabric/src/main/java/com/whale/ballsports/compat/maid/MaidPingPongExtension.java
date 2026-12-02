package com.whale.ballsports.compat.maid;

import com.github.tartaricacid.touhoulittlemaid.api.ILittleMaid;
import com.github.tartaricacid.touhoulittlemaid.api.entity.data.TaskDataKey;
import com.github.tartaricacid.touhoulittlemaid.entity.data.TaskDataRegister;
import com.github.tartaricacid.touhoulittlemaid.entity.task.TaskManager;
import com.whale.ballsports.BallSportsMod;

/**
 * 车万女仆（Fabric Orihime）扩展入口：注册乒乓球对战模式与难度持久化 Key。
 */
public class MaidPingPongExtension implements ILittleMaid {

	public static TaskDataKey<MaidPingPongData> PINGPONG_DATA;

	@Override
	public void registerTaskData(TaskDataRegister register) {
		PINGPONG_DATA = register.register(BallSportsMod.id("pingpong_difficulty"), MaidPingPongData.CODEC);
	}

	@Override
	public void addMaidTask(TaskManager manager) {
		manager.add(new MaidPingPongTask());
	}
}
