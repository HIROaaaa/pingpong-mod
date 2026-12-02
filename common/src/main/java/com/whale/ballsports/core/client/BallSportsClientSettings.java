package com.whale.ballsports.core.client;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.whale.ballsports.BallSportsMod;
import com.whale.ballsports.core.net.ModNetworking;
import com.whale.ballsports.core.platform.BallSportsServices;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * 模组客户端独立设置（保存在 config/ballsports-client.json，按每个玩家客户端独立生效）。
 */
public final class BallSportsClientSettings {

	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static final Path CONFIG_PATH = BallSportsServices.PLATFORM.configDir().resolve("ballsports-client.json");

	public static final class Data {
		public boolean serveMode = true;
		public boolean autoHandSwitch = true;
		public boolean autoTilt = true;
		public boolean autoSideStrafe = true;
		public boolean autoPower = false;
		public int paddleSpeedLevel = 1;
		public int badmintonSpeedLevel = 2;
		public boolean showStaminaHud = true;
	}

	private static Data data = new Data();

	private BallSportsClientSettings() {
	}

	public static void load() {
		if (Files.exists(CONFIG_PATH)) {
			try (BufferedReader reader = Files.newBufferedReader(CONFIG_PATH, StandardCharsets.UTF_8)) {
				Data loaded = GSON.fromJson(reader, Data.class);
				if (loaded != null) {
					data = loaded;
				}
			} catch (Exception e) {
				BallSportsMod.LOGGER.warn("[ballsports] 读取客户端配置失败，使用默认值", e);
			}
		} else {
			save();
		}
	}

	public static void save() {
		try {
			Files.createDirectories(CONFIG_PATH.getParent());
			try (BufferedWriter writer = Files.newBufferedWriter(CONFIG_PATH, StandardCharsets.UTF_8)) {
				GSON.toJson(data, writer);
			}
		} catch (Exception e) {
			BallSportsMod.LOGGER.warn("[ballsports] 保存客户端配置失败", e);
		}
	}

	public static void syncToServerIfConnected() {
		if (net.minecraft.client.MinecraftClient.getInstance().getNetworkHandler() != null) {
			ModNetworking.sendPlayerSettings(
					data.serveMode,
					data.autoHandSwitch,
					data.autoTilt,
					data.autoSideStrafe,
					data.autoPower,
					data.paddleSpeedLevel,
					data.showStaminaHud,
					data.badmintonSpeedLevel);
		}
	}

	public static boolean isServeMode() {
		return data.serveMode;
	}

	public static void toggleServeMode() {
		data.serveMode = !data.serveMode;
		save();
		syncToServerIfConnected();
	}

	public static boolean isAutoHandSwitch() {
		return data.autoHandSwitch;
	}

	public static void toggleAutoHandSwitch() {
		data.autoHandSwitch = !data.autoHandSwitch;
		save();
		syncToServerIfConnected();
	}

	public static boolean isAutoTilt() {
		return data.autoTilt;
	}

	public static void toggleAutoTilt() {
		data.autoTilt = !data.autoTilt;
		save();
		syncToServerIfConnected();
	}

	public static boolean isAutoSideStrafe() {
		return data.autoSideStrafe;
	}

	public static void toggleAutoSideStrafe() {
		data.autoSideStrafe = !data.autoSideStrafe;
		save();
		syncToServerIfConnected();
	}

	public static boolean isAutoPower() {
		return data.autoPower;
	}

	public static void toggleAutoPower() {
		data.autoPower = !data.autoPower;
		save();
		syncToServerIfConnected();
	}

	public static int getPaddleSpeedLevel() {
		return Math.max(0, Math.min(4, data.paddleSpeedLevel));
	}

	public static void cyclePaddleSpeedLevel() {
		data.paddleSpeedLevel = (getPaddleSpeedLevel() + 1) % 5;
		save();
		syncToServerIfConnected();
	}

	public static boolean isShowStaminaHud() {
		return data.showStaminaHud;
	}

	public static void toggleShowStaminaHud() {
		data.showStaminaHud = !data.showStaminaHud;
		save();
		syncToServerIfConnected();
	}

	public static int getBadmintonSpeedLevel() {
		return Math.max(0, Math.min(10, data.badmintonSpeedLevel));
	}

	public static void cycleBadmintonSpeedLevel() {
		data.badmintonSpeedLevel = (getBadmintonSpeedLevel() + 1) % 11;
		save();
		syncToServerIfConnected();
	}
}
