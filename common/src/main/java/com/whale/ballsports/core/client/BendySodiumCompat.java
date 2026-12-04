package com.whale.ballsports.core.client;

import com.whale.ballsports.BallSportsMod;
import com.whale.ballsports.mixin.ModelPartAccessor;
import com.whale.ballsports.core.platform.BallSportsServices;
import net.minecraft.client.model.ModelPart;

import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;

/**
 * Sodium（钠）与 bendy-lib 的兼容性桥接。
 *
 * <h2>为什么加上 Sodium 后平滑弯曲动作会消失</h2>
 * <p>bendy-lib 通过 mixin {@code ModelPart.render} 重定向 {@code renderCuboids}，再在
 * {@code ModelPart.Cuboid.renderCuboid} 中用 {@code BendableCuboid} 绘制弯曲后的顶点。
 * 而 Sodium 0.5+（以及 Iris 的 copyEntity 模块）在 {@code ModelPart.render} 的
 * {@code HEAD} 处注入并直接 {@code cancel()}，改为调用 {@code EntityRenderer.render}
 * 绘制构造期缓存的刚体 {@code ModelCuboid[]}，导致 bendy-lib 的注入点完全被跳过。</p>
 *
 * <h2>修复策略</h2>
 * <p>在 {@link com.whale.ballsports.mixin.ModelPartBendCompatMixin} 中以更高的优先级（1500，确保在
 * {@code @At("HEAD")} 上排在优先级 1000 的 Sodium / Iris 之前执行）拦截 {@code ModelPart.render}：
 * 仅当检测到 Sodium 且当前 {@code ModelPart} 树中存在已激活的 bendy-lib mutator 时，
 * 走原版逐 {@code Cuboid.renderCuboid} 路径（从而触发 {@code BendableCuboid} 渲染），
 * 其余所有未弯曲部件与生物继续走 Sodium 快速通道。</p>
 */
public final class BendySodiumCompat {

	private static final boolean SODIUM_LOADED =
			BallSportsServices.PLATFORM.isModLoaded("sodium")
			|| BallSportsServices.PLATFORM.isModLoaded("embeddium")
			|| BallSportsServices.PLATFORM.isModLoaded("rubidium");

	private static final boolean ACTIVE;
	private static final Class<?> MUTABLE_CUBOID_CLASS;
	private static final Method GET_ACTIVE_MUTATOR;

	private static long diagCompatRenders;

	static {
		boolean ok = false;
		Class<?> mutableClass = null;
		Method getter = null;
		if (SODIUM_LOADED && BallSportsModelPose.bendAvailable()) {
			try {
				mutableClass = Class.forName("io.github.kosmx.bendylib.MutableCuboid");
				getter = mutableClass.getMethod("getActiveMutator");
				ok = true;
				BallSportsMod.LOGGER.info("[ballsports] 检测到 Sodium 与 bendy-lib 共存：已启用模型关节弯曲渲染兼容。");
			} catch (Throwable error) {
				BallSportsMod.LOGGER.warn("[ballsports] 初始化 Sodium/bendy-lib 兼容桥接失败：{}", error.getMessage());
			}
		}
		ACTIVE = ok;
		MUTABLE_CUBOID_CLASS = mutableClass;
		GET_ACTIVE_MUTATOR = getter;
	}

	private BendySodiumCompat() {
	}

	public static boolean isSodiumLoaded() {
		return SODIUM_LOADED;
	}

	public static boolean isActive() {
		return ACTIVE;
	}

	public static long compatRenderCount() {
		return diagCompatRenders;
	}

	/**
	 * 判断当前 {@code ModelPart}（或其子部件）是否正处于 bendy-lib 弯曲状态。
	 *
	 * <p>仅在 Sodium 已加载且 bendy-lib 可用时才检测；返回 {@code true} 时由
	 * {@code ModelPartBendCompatMixin} 接管渲染并取消后续 Sodium 的刚体渲染路径。</p>
	 */
	public static boolean shouldRenderVanilla(ModelPart part) {
		if (!ACTIVE || part == null) {
			return false;
		}
		if (hasActiveMutatorInTree(part)) {
			diagCompatRenders++;
			return true;
		}
		return false;
	}

	private static boolean hasActiveMutatorInTree(ModelPart part) {
		ModelPartAccessor accessor = (ModelPartAccessor) (Object) part;
		List<ModelPart.Cuboid> cuboids = accessor.ballsports$getCuboids();
		if (cuboids != null) {
			for (int i = 0, n = cuboids.size(); i < n; i++) {
				ModelPart.Cuboid cuboid = cuboids.get(i);
				if (MUTABLE_CUBOID_CLASS.isInstance(cuboid)) {
					try {
						if (GET_ACTIVE_MUTATOR.invoke(cuboid, (Object[]) null) != null) {
							return true;
						}
					} catch (Throwable ignored) {
						return false;
					}
				}
			}
		}
		Map<String, ModelPart> children = accessor.ballsports$getChildren();
		if (children != null && !children.isEmpty()) {
			for (ModelPart child : children.values()) {
				if (child != null && hasActiveMutatorInTree(child)) {
					return true;
				}
			}
		}
		return false;
	}
}
