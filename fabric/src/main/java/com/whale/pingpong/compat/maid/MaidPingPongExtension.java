package com.whale.pingpong.compat.maid;

import com.github.tartaricacid.touhoulittlemaid.api.ILittleMaid;
import com.github.tartaricacid.touhoulittlemaid.api.entity.data.TaskDataKey;
import com.github.tartaricacid.touhoulittlemaid.entity.data.TaskDataRegister;
import com.github.tartaricacid.touhoulittlemaid.entity.task.TaskManager;
import com.whale.pingpong.PingPongMod;

/**
 * 车万女仆（Fabric Orihime 1.21.1）扩展入口：通过 fabric.mod.json 的 little_maid_extension 注册。
 */
public class MaidPingPongExtension implements ILittleMaid {

	public static TaskDataKey<MaidPingPongData> PINGPONG_DATA;

	@Override
	public void registerTaskData(TaskDataRegister register) {
		PINGPONG_DATA = register.register(PingPongMod.id("pingpong_difficulty"), MaidPingPongData.CODEC);
	}

	@Override
	public void addMaidTask(TaskManager manager) {
		manager.add(new MaidPingPongTask());
	}
}
