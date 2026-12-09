/*
 * Retromod Test Mod (NeoForge)
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testmod.neoforge.mixin;

import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;
import org.spongepowered.asm.service.MixinService;

import java.util.List;
import java.util.Set;

/** Applies the submit collector mixins only on hosts that have it, and the grown-shadow mixins only where Retromod translates. */
public final class SubmitCollectorHostsOnly implements IMixinConfigPlugin {

    // Joined at run time, so no constant names a class for a remapper to rewrite.
    private static final String COLLECTOR = String.join("/", "net", "minecraft", "client", "renderer", "SubmitNodeCollector");
    // A class 1.21.2 added on both sides; this 1.21.1 test mod is translated only on such a host.
    private static final String SERVER_EXPLOSION = String.join("/", "net", "minecraft", "world", "level", "ServerExplosion");

    private boolean hostHasCollector;
    private boolean hostTranslates;

    @Override
    public void onLoad(String mixinPackage) {
        try {
            MixinService.getService().getBytecodeProvider().getClassNode(COLLECTOR);
            hostHasCollector = true;
        } catch (Exception absent) {
            // A host before 1.21.9.
        }
        try {
            MixinService.getService().getBytecodeProvider().getClassNode(SERVER_EXPLOSION);
            hostTranslates = true;
        } catch (Exception absent) {
            // 1.21.1 itself, where the old shapes these shadows name cannot be found.
        }
    }

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        if (mixinClassName.endsWith("LegacyPlayerAboveGroundMixin") || mixinClassName.endsWith("LegacyThrownGravityMixin")) {
            return hostTranslates;
        }
        return hostHasCollector || !mixinClassName.endsWith("LegacyFirstPersonArmMixin");
    }

    @Override
    public String getRefMapperConfig() {
        return null;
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
