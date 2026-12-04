package com.whale.ballsports.core.platform;

import java.util.Iterator;
import java.util.ServiceLoader;

/**
 * 通过 Java SPI 懒加载当前加载器对应的平台服务实现。
 */
public final class BallSportsServices {

	public static final PlatformHelper PLATFORM = load(PlatformHelper.class);
	private static volatile ClientPlatformHelper clientInstance;

	private BallSportsServices() {
	}

	/** 仅在客户端侧调用，避免专用服务端触碰任何客户端类。 */
	public static ClientPlatformHelper client() {
		ClientPlatformHelper cached = clientInstance;
		if (cached == null) {
			cached = load(ClientPlatformHelper.class);
			clientInstance = cached;
		}
		return cached;
	}

	private static <T> T load(Class<T> serviceClass) {
		ServiceLoader<T> loader = ServiceLoader.load(serviceClass, serviceClass.getClassLoader());
		Iterator<T> it = loader.iterator();
		if (!it.hasNext()) {
			throw new IllegalStateException("找不到平台服务实现：" + serviceClass.getName());
		}
		return it.next();
	}
}
