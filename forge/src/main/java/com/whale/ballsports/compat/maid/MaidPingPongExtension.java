package com.whale.ballsports.compat.maid;

import com.github.tartaricacid.touhoulittlemaid.api.ILittleMaid;
import com.github.tartaricacid.touhoulittlemaid.api.LittleMaidExtension;
import com.github.tartaricacid.touhoulittlemaid.api.entity.data.TaskDataKey;
import com.github.tartaricacid.touhoulittlemaid.entity.data.TaskDataRegister;
import com.github.tartaricacid.touhoulittlemaid.entity.task.TaskManager;
import com.whale.ballsports.BallSportsMod;

/**
 * 车万女仆（Forge 官方版）扩展入口：通过 @LittleMaidExtension 自动被主模组扫描注册。
 */
@LittleMaidExtension
public class MaidPingPongExtension implements ILittleMaid {

	public static TaskDataKey<MaidPingPongData> PINGPONG_DATA;

	@Override
	public void registerTaskData(TaskDataRegister register) {
		PINGPONG_DATA = register.register(BallSportsMod.id("pingpong_difficulty"), MaidPingPongData.CODEC);
	}

	@Override
	public void addMaidTask(TaskManager manager) {
		manager.add(new MaidPingPongTask());
		manager.add(new MaidBadmintonTask());
	}
}
