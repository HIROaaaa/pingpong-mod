package com.whale.ballsports.compat.maid;

import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

import java.util.List;
import java.util.Set;

/**
 * 车万女仆客户端骨骼动画 Mixin 守卫：
 * 仅在 classpath 存在 Touhou Little Maid 主类时才应用 Bedrock/GeckoLib 骨骼 Mixin，
 * 保证未安装车万女仆时零类加载异常、软依赖完全隔离。
 */
public final class MaidMixinPlugin implements IMixinConfigPlugin {

	private boolean tlmPresent;

	@Override
	public void onLoad(String mixinPackage) {
		ClassLoader cl = MaidMixinPlugin.class.getClassLoader();
		this.tlmPresent = cl != null
				&& cl.getResource("com/github/tartaricacid/touhoulittlemaid/TouhouLittleMaid.class") != null;
	}

	@Override
	public String getRefMapperConfig() {
		return null;
	}

	@Override
	public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
		return this.tlmPresent;
	}

	@Override
	public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {
	}

	@Override
	public List<String> getMixins() {
		return null;
	}

	@Override
	public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
	}

	@Override
	public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
	}
}
