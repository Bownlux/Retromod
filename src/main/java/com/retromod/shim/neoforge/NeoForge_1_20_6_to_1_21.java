/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux
 */
package com.retromod.shim.neoforge;

import com.retromod.core.RetromodTransformer;
import com.retromod.core.VersionShim;

/** Enchantments went data-driven (rarity/level methods removed) and event APIs were restructured. */
public class NeoForge_1_20_6_to_1_21 implements VersionShim {

    @Override public String getShimName() { return "NeoForge 1.20.6 to 1.21"; }
    @Override public String getSourceVersion() { return "1.20.6"; }
    @Override public String getTargetVersion() { return "1.21"; }
    @Override public String getModLoaderType() { return "neoforge"; }

    @Override
    public void registerRedirects(RetromodTransformer transformer) {
        // The same vanilla members, for a mod whose chain starts at this version.
        com.retromod.shim.common.LegacyVanillaGapsOlderHosts.register(transformer);
        // 1.21 made enchantments data and Enchantment a final record (code-defined enchantments).
        com.retromod.shim.common.LegacyEnchantmentBridge.register(transformer);
        // Vanilla item bases removed in 1.21, rebased only on hosts that lost them.
        com.retromod.shim.common.RemovedItemBaseBridge.registerRemovedIn(transformer, "1.21");
        com.retromod.shim.common.LegacyDyeColorBridge.register(transformer);
        // 1.21 renamed ChunkAccess.getStatus() to getPersistedStatus(). Lootr asks for it in its chunk
        // load handler; Fabric's intermediary id stayed the same, so only Mojang names need this.
        com.retromod.shim.common.Legacy1205MemberBridge.registerChunkStatusRename(transformer);
        // 1.21 replaced Minecraft.getFrameTime() with the delta tracker.
        com.retromod.shim.common.LegacyFrameTimeBridge.register(transformer);
        // The HUD event lost its window and float partial tick the same way. The drift pass adds them only from 1.21.2.
        LegacyNeoForgeEventDrift.registerGuiReads(transformer);
        // 1.21 replaced the VertexConsumer builder chain (vertex, color, uv, endVertex) with addVertex and setters.
        com.retromod.shim.common.LegacyVertexApiBridge.register(transformer);
        // The same release made the tesselator begin its builders, so the old getBuilder, begin and end flow is rebuilt on it.
        com.retromod.shim.common.LegacyImmediateBuilderBridge.register(transformer);
        // 1.20.5 removed a few core shaders and the position_color_tex format; 1.21 keeps a shader for the same data.
        com.retromod.shim.common.LegacyRenderAccessBridge.registerRemovedCoreShaders(transformer);
        // Client drawing and screen code that still names a member this host lacks skips itself, logged once, instead of crashing.
        com.retromod.shim.common.LegacyMissingMemberGuard.register(transformer);
        // It also took a model's and a part's color as one int.
        com.retromod.shim.common.LegacyModelDrawBridge.register(transformer);
        // 1.21 also dropped the pet follow goal's flying flag and the two curse checks.
        com.retromod.shim.common.Legacy121MembersBridge.register(transformer);
        // The Forge-era StairBlock(Supplier, Properties) that NeoForge 1.21 dropped.
        com.retromod.shim.forge.LegacyStairBlockBridge.register(transformer);
        // Rarity.create became an enum extension declared in the mod's metadata.
        com.retromod.shim.forge.LegacyRarityBridge.register(transformer);
        // RecipeBookType.create went the same way; an old call gets an existing book type.
        com.retromod.shim.forge.LegacyRecipeBookTypeBridge.registerNeoForge(transformer);
        // 1.21 made painting variants data.
        com.retromod.shim.common.LegacyPaintingVariantBridge.register(transformer);
        // ResourceLocation(namespace, path) ctor went private in 1.21; point it at the static factory (#92)
        transformer.registerConstructorRedirect(
            "net/minecraft/resources/ResourceLocation",
            "(Ljava/lang/String;Ljava/lang/String;)V",
            "net/minecraft/resources/ResourceLocation", "fromNamespaceAndPath",
            "(Ljava/lang/String;Ljava/lang/String;)Lnet/minecraft/resources/ResourceLocation;"
        );

        // NOTE (#119): the Enchantment.getRarity/getMaxLevel/getMinLevel redirects here
        // targeted a "com/retromod/shim/neoforge/embedded/EnchantmentShim" that was never
        // written (phantom target). This shim (typed "neoforge") was ALSO firing on Fabric
        // hosts via the previously-unfiltered RetromodPreLaunch transform path: after the
        // intermediary→Mojang harvest a Fabric mod's Enchantment.getMaxLevel matched this
        // key and got rewritten to the nonexistent shim → NoClassDefFoundError the first
        // time Apollo's Enchantment Rebalance ran the anvil. Both faults are fixed: the
        // loader filter in RetromodPreLaunch stops the cross-loader bite, and these three
        // redirects are deleted because getMaxLevel()I / getMinLevel()I never left the API
        // (present 1.21 through 26.2, data-driven definition) and getRarity can't be bridged
        // by a call-site redirect alone (its Rarity return TYPE is gone too).
        // EventShim (EntityJoinLevelEvent.getLevel) was likewise a phantom target; removed.
    }

    @Override
    public String[] getShimClasses() {
        return new String[0];
    }
}
