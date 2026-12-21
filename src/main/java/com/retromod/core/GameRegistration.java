/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. MIT License.
 */
package com.retromod.core;

import com.retromod.shim.ShimRegistry;
import com.retromod.util.RetromodLog;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ServiceLoader;

/** Registers what each loader's entry point transforms mods with, so an offline run can give a jar the game's set. */
public final class GameRegistration {

    private static final Logger LOGGER = LoggerFactory.getLogger("Retromod");

    private GameRegistration() {}

    /** Registers what the entry point of {@code hostLoader} registers before it translates mods. */
    public static void register(RetromodTransformer transformer, String hostLoader, String hostVersion) {
        switch (hostLoader == null ? "" : hostLoader.toLowerCase(java.util.Locale.ROOT)) {
            case "fabric", "quilt" -> registerFabric(hostVersion);
            case "neoforge" -> RetromodNeoForge.registerTransformRedirects(transformer);
            default -> RetromodForge.registerTransformRedirects(transformer);
        }
    }

    /** The Fabric pre-launch registration: version shims and polyfills, before any mod is transformed. */
    static void registerFabric(String hostVersion) {
        try {
            RetromodTransformer transformer = RetromodTransformer.getInstance();

            ServiceLoader<VersionShim> shims = ServiceLoader.load(VersionShim.class);
            int shimCount = 0;
            int skippedNewer = 0;
            int skippedOtherLoader = 0;
            java.util.Iterator<VersionShim> shimIt = shims.iterator();
            while (shimIt.hasNext()) {
                VersionShim shim;
                try {
                    shim = shimIt.next();
                } catch (java.util.ServiceConfigurationError e) {
                    // missing class, expected in lite builds
                    continue;
                }
                try {
                    // Only fabric and common shims, as the other entry points filter theirs: a NeoForge shim's
                    // Mojang-named redirect would rewrite a Fabric mod after the intermediary remap (#119).
                    String loaderType = shim.getModLoaderType();
                    if (!"fabric".equals(loaderType) && !"common".equals(loaderType)) {
                        skippedOtherLoader++;
                        continue;
                    }
                    // Minecraft-versioned providers must not target a newer host. Library API
                    // providers use their own version domain and remain independent of this gate.
                    if (!ShimRegistry.isAvailableOnHost(shim, hostVersion)) {
                        skippedNewer++;
                        continue;
                    }
                    // A mod whose version this shim's step already reaches skips what it registers, as in the CLI.
                    try (var step = transformer.registeringStep(shim)) {
                        shim.registerRedirects(transformer);
                    }
                    shimCount++;
                } catch (Exception e) {
                    LOGGER.warn("Could not register the {} shim", shim.getShimName(), e);
                }
            }
            LOGGER.debug(RetromodLog.DETAIL, "Registered {} version shims for transformation "
                    + "({} skipped as newer than host MC {}, {} skipped as non-Fabric)",
                shimCount, skippedNewer, hostVersion, skippedOtherLoader);

            // What the entry point adds after its shims reaches every mod, as the CLI registers it for each mod.
            try (var everyMod = transformer.registeringForEveryMod()) {
                registerFabricPasses(transformer, hostVersion);
            }
        } catch (Exception e) {
            LOGGER.warn("Could not register shims for pre-launch transform: {}", e.getMessage());
        }
    }

    /** What the Fabric entry point registers after its version shims, which reaches every mod. */
    static void registerFabricPasses(RetromodTransformer transformer, String hostVersion) {
        // A newer mod's Yarn selectors are refmap keys, so the class moves keyed on Yarn names stay out of them.
        com.retromod.shim.common.YarnSelectorNames.register(transformer);
        // Pre-26.1 hosts only: these bridges work in intermediary names, which a 26.x runtime lacks (#55).
        // Each probes the host and does nothing where the old shape still exists.
        if (!isUnobfuscatedTarget(hostVersion)) {
            // ModelPart self-construction kept its names but changed owners and signatures in the 1.17 model rewrite.
            try {
                com.retromod.shim.fabric.Pre1_17ModelBridge.register(transformer);
                LOGGER.debug(RetromodLog.DETAIL, "Registered pre-1.17 entity-model bridge (ModelPart construction layer)");
            } catch (Exception e) {
                LOGGER.warn("Could not register pre-1.17 model bridge: {}", e.getMessage());
            }
            // 1.19 replaced the TranslatableText and LiteralText constructors with Text factories.
            try {
                com.retromod.shim.fabric.Pre1_19TextBridge.register(transformer);
            } catch (Exception e) {
                LOGGER.warn("Could not register pre-1.19 Text bridge: {}", e.getMessage());
            }

            // Entity.onGround became non-public in 1.17, so direct access goes through isOnGround and setOnGround.
            try {
                com.retromod.shim.fabric.Pre1_17EntityFieldBridge.register(transformer);
            } catch (Exception e) {
                LOGGER.warn("Could not register pre-1.17 Entity field bridge: {}",
                        e.getMessage());
            }

            // 1.20 deleted the Material system (class_3614); references move to the shipped MaterialPolyfill.
            try {
                com.retromod.shim.fabric.Pre1_20MaterialBridge.register(transformer);
            } catch (Exception e) {
                LOGGER.warn("Could not register pre-1.20 Material bridge: {}",
                        e.getMessage());
            }

            // InteractionResult (class_1269) became a sealed interface in 1.21.2; its old static fields are bridged.
            try {
                com.retromod.shim.fabric.Pre1_21_2InteractionResultBridge.register(transformer);
            } catch (Exception e) {
                LOGGER.warn("Could not register pre-1.21.2 InteractionResult bridge: {}", e.getMessage());
            }

            // EntityType$Builder.build(String) became build(ResourceKey) in 1.21.2 (#162).
            try {
                com.retromod.shim.fabric.Pre1_21_2EntityTypeBuildBridge.register(transformer);
            } catch (Exception e) {
                LOGGER.warn("Could not register pre-1.21.2 EntityType build bridge: {}", e.getMessage());
            }

            // The Identifier constructors removed in 1.20.5, by the host's intermediary factory names; RegistryPolyfill
            // covers the Mojang-named ones.
            try {
                com.retromod.shim.fabric.Pre1_20_5IdentifierCtorBridge.register(transformer);
            } catch (Exception e) {
                LOGGER.warn("Could not register pre-1.20.5 Identifier ctor bridge: {}", e.getMessage());
            }

            // Biome.Category (class_1959$class_1961) was deleted in 1.18.2; a synthetic enum stands in.
            try {
                com.retromod.shim.fabric.Pre1_18_2BiomeCategoryBridge.register(transformer);
            } catch (Exception e) {
                LOGGER.warn("Could not register pre-1.18.2 Biome.Category bridge: {}", e.getMessage());
            }

            // APIs 1.20.2 to 1.20.5 reshaped that a 1.20.1 mod calls while registering content. They are
            // independent, so one failing to register must not cost the others.
            java.util.List<java.util.function.Consumer<RetromodTransformer>> contentBridges = java.util.List.of(
                    com.retromod.shim.fabric.Pre1_20_5ParticleTypeBridge::register,
                    com.retromod.shim.fabric.Pre1_20_3BlockConstructorBridge::register,
                    com.retromod.shim.common.LegacyProtectedBlockCallBridge::registerIntermediary,
                    com.retromod.shim.fabric.Pre1_20_5PackApiBridge::register,
                    com.retromod.shim.fabric.Pre1_20_5RegistryHolderBridge::register,
                    com.retromod.shim.fabric.Pre1_20_5ArmorMaterialBridge::register,
                    com.retromod.shim.fabric.FabricModNioResourcePackBridge::register,
                    com.retromod.shim.fabric.Pre1_20_5ScreenHandlerBridge::register,
                    com.retromod.shim.fabric.Pre1_20_5ServerNetworkingBridge::register,
                    com.retromod.shim.fabric.Pre1_20_5AttributeModifierBridge::register,
                    // The text stand-in first: where it registers, the registry-passing helper stands aside.
                    com.retromod.shim.common.LegacyComponentJsonBridge::registerIntermediary,
                    com.retromod.shim.fabric.Pre1_20_5ComponentJsonBridge::register,
                    com.retromod.shim.fabric.Pre1_20_5ResourceConditionBridge::register,
                    com.retromod.shim.fabric.Pre1_20_5LootTableEventsBridge::register,
                    com.retromod.shim.common.LegacyLootTableKeyBridge::registerIntermediary,
                    com.retromod.shim.common.LegacyMobLootBridge::registerIntermediary,
                    com.retromod.shim.fabric.Pre1_20_5LootDeserializersBridge::register,
                    com.retromod.shim.fabric.Pre1_20_5EntitySelectorBridge::register,
                    com.retromod.shim.fabric.Pre1_20_5ItemStackTagBridge::register,
                    com.retromod.shim.fabric.Pre1_20_5SavedDataBridge::register,
                    com.retromod.shim.fabric.Pre1_20_5EntityMembersBridge::register,
                    t -> com.retromod.shim.common.LegacyDefaultedRegistryCalls.register(t,
                            com.retromod.shim.common.LegacyDefaultedRegistryCalls.INTERMEDIARY),
                    com.retromod.shim.common.LegacyKeyDispatchCodecBridge::registerIntermediary);
            for (java.util.function.Consumer<RetromodTransformer> bridge : contentBridges) {
                try {
                    bridge.accept(transformer);
                } catch (Exception e) {
                    LOGGER.warn("Could not register a pre-1.20.5 content API bridge: {}", e.getMessage());
                }
            }
        }

        // 26.1+ only: an older Fabric runtime uses the intermediary names a pre-26.1 mod already has (#21).
        try {
            com.retromod.mapping.IntermediaryToMojangMapper mapper =
                com.retromod.mapping.IntermediaryToMojangMapper.getInstance();
            if (!mapper.isLoaded()) {
                LOGGER.warn("IntermediaryToMojangMapper not loaded - bytecode class remapping disabled");
            } else if (!isUnobfuscatedTarget(hostVersion)) {
                LOGGER.debug(RetromodLog.DETAIL, "Host MC {} is pre-26.1 (Fabric runtime uses intermediary "
                    + "names) - skipping intermediary→Mojang remap and 26.1 class moves "
                    + "so mods keep their working names (#21/#29)", hostVersion);
            } else {
                // The call the offline paths make: the class map composed with the 26.1 moves, since ClassRemapper is
                // single-pass, and the member names with ambiguous ids resolved by descriptor.
                int classRedirects = com.retromod.mapping.IntermediaryToMojangMapper.applyTo(transformer);
                // 26.1 ctor→factory redirects: ResourceLocation(String) → Identifier.parse, etc.
                com.retromod.mapping.IntermediaryToMojangMapper.registerIdentifierCtorRedirects(transformer);
                LOGGER.debug(RetromodLog.DETAIL, "Registered {} intermediary→Mojang class redirects + 2 constructor redirects",
                    classRedirects);
            }
        } catch (Exception e) {
            LOGGER.warn("Could not register intermediary→Mojang mappings: {}", e.getMessage());
        }

        if (!RetromodConfig.getBoolean("polyfills_enabled", true)) {
            LOGGER.debug(RetromodLog.DETAIL, "Polyfills are disabled in config");
        } else try {
            ServiceLoader<com.retromod.polyfill.PolyfillProvider> polyfills =
                ServiceLoader.load(com.retromod.polyfill.PolyfillProvider.class);
            int polyfillCount = 0;
            java.util.Iterator<com.retromod.polyfill.PolyfillProvider> polyfillIt = polyfills.iterator();
            while (polyfillIt.hasNext()) {
                com.retromod.polyfill.PolyfillProvider provider;
                try {
                    provider = polyfillIt.next();
                } catch (java.util.ServiceConfigurationError e) {
                    // missing class, expected in lite builds
                    continue;
                }
                try {
                    provider.registerPolyfills(transformer);
                    polyfillCount++;
                } catch (Exception e) {
                    LOGGER.warn("Could not load the {} polyfill", provider.getName(), e);
                }
            }
            if (polyfillCount > 0) {
                LOGGER.debug(RetromodLog.DETAIL, "Registered {} polyfill providers for transformation", polyfillCount);
            }
        } catch (Exception e) {
            LOGGER.debug("No polyfill providers found");
        }
        // Fallback for unresolved references; detects the MC jar from the
        // classpath (Fabric Loader always has it loaded).
        try {
            transformer.initFuzzyResolver(null);
        } catch (Exception e) {
            LOGGER.debug("Could not initialize fuzzy resolver: {}", e.getMessage());
        }
    }

    private static boolean isUnobfuscatedTarget(String hostVersion) {
        return RetromodVersion.isUnobfuscatedTarget(hostVersion);
    }
}
