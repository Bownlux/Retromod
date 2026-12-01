/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux
 */
package com.retromod.shim.forge;

import com.retromod.core.ClassResourceInspector;
import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import com.retromod.core.SyntheticEmbedder;
import com.retromod.core.VersionShim;
import com.retromod.shim.common.RebuiltApiClasses;
import com.retromod.util.McReflect;
import org.objectweb.asm.tree.ClassNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Moves Forge 1.20 mods onto NeoForge 1.21. */
public class Forge_1_20_to_NeoForge_1_21 implements VersionShim {

    private static final Logger LOGGER = LoggerFactory.getLogger("Retromod-ForgeNeoMig");
    /** The first Forge version with the rebuilt networking API. */
    static final String NETWORK_REWRITE = "1.20.2";

    @Override
    public String getShimName() {
        return "Forge 1.20 to NeoForge 1.21";
    }
    
    @Override
    public String getSourceVersion() {
        return "1.20";
    }
    
    @Override
    public String getTargetVersion() {
        return "1.21";
    }
    
    @Override
    public String getModLoaderType() {
        return "forge";
    }
    
    @Override
    public void registerRedirects(RetromodTransformer transformer) {
        // 1.20.5 split Properties.copy into ofFullCopy and ofLegacyCopy; the legacy one copies what copy did.
        com.retromod.shim.common.LegacyBlockPropertiesBridge.register(transformer);
        // Forge's ModConfig.getConfigData() and save() are NeoForge's getLoadedConfig().config() and save().
        String modConfig = "net/neoforged/fml/config/ModConfig";
        String loaded = "net/neoforged/fml/config/IConfigSpec$ILoadedConfig";
        String commented = "()Lcom/electronwill/nightconfig/core/CommentedConfig;";
        transformer.registerReturnUnwrapRedirect(modConfig, "getConfigData", commented, "getLoadedConfig",
                "()L" + loaded + ";", loaded, "config", commented, true);
        transformer.registerReturnUnwrapRedirect(modConfig, "save", "()V", "getLoadedConfig",
                "()L" + loaded + ";", loaded, "save", "()V", true);
        // NeoForge registers a point of interest's block states with the type, which Forge left to
        // the mod, so the mod's own registration skips states a type already claims.
        String poiHelper = "com/retromod/shim/forge/embedded/LegacyPoiTypes";
        com.retromod.core.SyntheticEmbedder.registerClassResource(transformer, poiHelper,
                com.retromod.shim.forge.embedded.LegacyPoiTypes.class);
        transformer.registerMethodRedirect("net/minecraft/world/entity/ai/village/poi/PoiTypes", "registerBlockStates",
                "(Lnet/minecraft/core/Holder;Ljava/util/Set;)V", poiHelper, "registerBlockStates",
                "(Ljava/lang/Object;Ljava/util/Set;)V");
        // Forge kept the vanilla registries open until loading finished; NeoForge freezes them after
        // the registration events, so a mod's late Registry.register reopens them while loading.
        String late = "com/retromod/shim/forge/embedded/LateVanillaRegistration";
        com.retromod.core.SyntheticEmbedder.registerClassResource(transformer, late,
                com.retromod.shim.forge.embedded.LateVanillaRegistration.class);
        String registry = "net/minecraft/core/Registry";
        String lateDesc = "(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;";
        for (String id : new String[]{"Ljava/lang/String;", "Lnet/minecraft/resources/ResourceLocation;",
                "Lnet/minecraft/resources/ResourceKey;"}) {
            transformer.registerMethodRedirect(registry, "register",
                    "(Lnet/minecraft/core/Registry;" + id + "Ljava/lang/Object;)Ljava/lang/Object;", late, "register", lateDesc);
        }
        for (String id : new String[]{"Lnet/minecraft/resources/ResourceLocation;", "Lnet/minecraft/resources/ResourceKey;"}) {
            transformer.registerMethodRedirect(registry, "registerForHolder",
                    "(Lnet/minecraft/core/Registry;" + id + "Ljava/lang/Object;)Lnet/minecraft/core/Holder$Reference;",
                    late, "registerForHolder", lateDesc);
        }
        LegacyTabContentsBridge.register(transformer);
        LegacyEntityTemplateAdapter.register(transformer);
        LegacyFlowerBlockBridge.register(transformer);
        LegacyStairBlockBridge.register(transformer);
        // Rarity.create became a NeoForge enum extension, and Forge 26.x dropped it.
        LegacyRarityBridge.register(transformer);
        // RecipeBookType.create went the same way on NeoForge; an old call gets an existing book type.
        LegacyRecipeBookTypeBridge.registerNeoForge(transformer);
        // ArmPose.create too, and NeoForge has no Forge arm pose transformer; an old call gets the item pose.
        LegacyArmPoseBridge.registerNeoForge(transformer);
        // A vanilla rename, so Forge needs it as much as NeoForge does.
        ForgeNeoForgeApiBridge.registerAttributeOperationRenames(transformer);
        // DropExperienceBlock, AmethystClusterBlock and cauldron constructors from 1.20.3.
        com.retromod.shim.common.LegacyBlockConstructorBridge.register(transformer);
        // The same release put doors, trapdoors, fence gates and pressure plates' type ahead of their properties.
        com.retromod.shim.common.LegacyBlockSetTypeBridge.register(transformer);
        // Block methods later made protected, called through the state's public delegate.
        com.retromod.shim.common.LegacyProtectedBlockCallBridge.register(transformer);
        // 1.21 made painting variants data; the 26.1 chain registers the same bridge for its package.
        com.retromod.shim.common.LegacyPaintingVariantBridge.register(transformer);
        // 1.20.2 renamed the last-recipe interface that furnace-like block entities implement.
        com.retromod.shim.common.LegacyRecipeHolderApi.register(transformer);
        LegacyTierBridge.register(transformer);
        LegacyDungeonHooksBridge.register(transformer);
        // RegisterHelper.register(String, value): Forge named it in the active mod's namespace.
        SyntheticEmbedder.registerClassResource(transformer, "com/retromod/shim/forge/embedded/LegacyRegisterHelper",
                com.retromod.shim.forge.embedded.LegacyRegisterHelper.class);
        for (String helper : new String[] {"net/minecraftforge/registries/RegisterEvent$RegisterHelper",
                "net/neoforged/neoforge/registries/RegisterEvent$RegisterHelper"}) {
            transformer.registerMethodRedirect(helper, "register", "(Ljava/lang/String;Ljava/lang/Object;)V",
                    "com/retromod/shim/forge/embedded/LegacyRegisterHelper", "register",
                    "(Ljava/lang/Object;Ljava/lang/String;Ljava/lang/Object;)V", true);
        }
        // DFU 8 (1.20.5) removed DataResult.get(); its Either is rebuilt from the result.
        transformer.registerMethodRedirect("com/mojang/serialization/DataResult", "get",
                "()Lcom/mojang/datafixers/util/Either;",
                "com/retromod/polyfill/minecraft/DataResultPolyfill", "get", "(Ljava/lang/Object;)Ljava/lang/Object;", true);
        // 1.21 made enchantments data and Enchantment a final record (code-defined enchantments).
        com.retromod.shim.common.LegacyEnchantmentBridge.register(transformer);
        if (!McReflect.isNeoForge()
                && supportsForgeOfficialNetworkBridge(
                        RetromodVersion.TARGET_MC_VERSION)) {
            registerForgeOfficialNetworkBridge(transformer);
        }

        // Vanilla, so it applies on Forge too: RecordItem was removed in 1.21.
        com.retromod.shim.common.RemovedItemBaseBridge.registerRemovedIn(transformer, "1.21");
        com.retromod.shim.common.LegacySpawnPlacementTypeBridge.register(transformer);
        com.retromod.shim.common.LegacyMobTypeBridge.register(transformer);
        com.retromod.shim.common.LegacyAttributeApiBridge.register(transformer);
        // 1.20.2 moved the server brand from the player to the connection.
        com.retromod.shim.common.LegacyClientConnectionBridge.registerServerBrand(transformer);
        com.retromod.shim.common.LegacyItemAttributeOverrideAdapter.register(transformer);
        com.retromod.shim.common.LegacyDispenserBridge.register(transformer);
        com.retromod.shim.common.LegacyDyeColorBridge.register(transformer);
        // 1.21 renamed ChunkAccess.getStatus() to getPersistedStatus(). Lootr asks for it in its chunk
        // load handler; Fabric's intermediary id stayed the same, so only Mojang names need this.
        com.retromod.shim.common.Legacy1205MemberBridge.registerChunkStatusRename(transformer);
        // 1.21 replaced Minecraft.getFrameTime() with the delta tracker, which models and arm poses read.
        com.retromod.shim.common.LegacyFrameTimeBridge.register(transformer);
        // 1.21 replaced the VertexConsumer builder chain (vertex, color, uv, endVertex) with addVertex and setters.
        com.retromod.shim.common.LegacyVertexApiBridge.register(transformer);
        // The same release made the tesselator begin its builders, so the old getBuilder, begin and end flow is rebuilt on it.
        com.retromod.shim.common.LegacyImmediateBuilderBridge.register(transformer);
        // 1.20.5 made the model-view stack a Matrix4fStack; old code gets a PoseStack over it.
        com.retromod.shim.common.LegacyRenderAccessBridge.registerOldModelView(transformer);
        // 1.20.5 removed a few core shaders and the position_color_tex format; 1.21 keeps a shader for the same data.
        com.retromod.shim.common.LegacyRenderAccessBridge.registerRemovedCoreShaders(transformer);
        // The debug switch, the edit box tick, sprite coordinates and the Realms check, rebuilt on this host's own shapes.
        com.retromod.shim.common.Legacy1201MemberBridge.registerOlderClient(transformer);
        // Client drawing and screen code that still names a member this host lacks skips itself, logged once, instead of crashing.
        com.retromod.shim.common.LegacyMissingMemberGuard.register(transformer);
        // It also took a model's and a part's color as one int, which an old entity model never draws with (#404).
        com.retromod.shim.common.LegacyModelDrawBridge.register(transformer);
        // 1.20.3 made Entity.getTeam() return PlayerTeam, and the Forge chain reaches it from here.
        com.retromod.shim.common.LegacyEntityTeamBridge.register(transformer);
        // Item.getShareTag went with stack NBT. Sophisticated Backpacks saves a placed backpack through it.
        registerShareTag(transformer);
        // A mod built on Forge 46 for 1.20 still names Entity.getLevel(), which 1.20 renamed to level().
        // Lootr reads the player's level that way while a chest is open.
        registerEntityGetLevelRename(transformer);
        // 1.20.3 renamed short grass and the block property that turns off break particles; Penumbra Phantasm uses both (#415).
        com.retromod.shim.common.Legacy1203RenameBridge.register(transformer);
        // 1.20.3 also gave a new scoreboard objective its display settings; MCreator procedures add objectives (#406).
        com.retromod.shim.common.LegacyScoreboardBridge.register(transformer);
        com.retromod.shim.common.LegacyFoodPropertiesBridge.register(transformer);
        com.retromod.shim.common.LegacyToolItemBridge.register(transformer);
        com.retromod.shim.common.Legacy1205MemberBridge.register(transformer);
        // 1.20.5 priced trades in item costs, so the old item stack trade constructors are gone.
        com.retromod.shim.common.LegacyMerchantOfferBridge.register(transformer);
        // 1.20.5 also replaced the Gson loot serializers that custom loot functions and conditions used.
        com.retromod.shim.common.LegacyLootSerializerBridge.register(transformer);
        // It also removed LootDataManager; a mod's loot table lookups by id go to a stand-in.
        com.retromod.shim.common.LegacyLootDataBridge.register(transformer);
        // Loot tables became registry keys; old reads and calls keep getting the table's id.
        com.retromod.shim.common.LegacyLootTableKeyBridge.register(transformer);
        // An old mob's own getDefaultLootTable() id, which the host stopped asking for, picks its death drops again.
        com.retromod.shim.common.LegacyMobLootBridge.register(transformer);
        // 1.20.2 split Advancement into its data and an AdvancementHolder.
        com.retromod.shim.common.LegacyAdvancementBridge.register(transformer);
        // The same release read advancement triggers with codecs instead of a mod's JSON reader.
        com.retromod.shim.common.LegacyCriterionTriggerBridge.register(transformer);
        // Recipe serializers became codecs, and recipe lookups return holders, from 1.20.2 to 1.21.
        com.retromod.shim.common.LegacyRecipeApiBridge.register(transformer);
        com.retromod.shim.common.LegacyCodecTypeBridge.register(transformer);
        // KeyDispatchDataCodec moved to map codecs in the same release.
        com.retromod.shim.common.LegacyKeyDispatchCodecBridge.register(transformer);
        // So did the modifier serializer, chunk generator, biome source and surface rule registries.
        com.retromod.shim.common.LegacyRegistryMapCodecBridge.register(transformer);
        com.retromod.shim.common.LegacyRegistryNbtBridge.register(transformer);
        com.retromod.shim.common.LegacyTreeGrowerBridge.register(transformer);
        com.retromod.shim.common.LegacySynchedDataBridge.register(transformer);
        com.retromod.shim.common.LegacyFallingBlockBridge.register(transformer);
        com.retromod.shim.fabric.Pre1_20_5MojangArmorMaterialBridge.register(transformer);
        com.retromod.shim.fabric.Pre1_20_5MojangParticleTypeBridge.register(transformer);
        com.retromod.shim.api.common.LegacyFrameworkNetworkBridge.register(transformer);
        com.retromod.shim.common.LegacyPotionUtilsBridge.register(transformer);
        com.retromod.shim.common.LegacyHolderConstantBridge.register(transformer);
        com.retromod.shim.common.RemovedItemBaseBridge.registerRemovedIn(transformer, "1.20.5");
        // 1.20.2 made image buttons draw GUI sprites, so until 1.21.2 a texture region is rebuilt on the old blit.
        com.retromod.shim.common.LegacyTextureImageButtonBridge.register(transformer);
        // 1.21 dropped the pet follow goal's flying flag and the two curse checks.
        com.retromod.shim.common.Legacy121MembersBridge.register(transformer);
        // Single vanilla members 1.20.5 and later removed, each rebuilt where the host lacks it.
        com.retromod.shim.common.LegacyVanillaGapsOlderHosts.register(transformer);

        // The rest only applies on a NeoForge runtime. On Forge it would rewrite a mod's @Mod to the
        // NeoForge one, and Forge then reports "has mods that were not found".
        if (!McReflect.isNeoForge()) {
            // Forge 26.2 removed ForgeChunkManager, so the level's own forced chunks take its place.
            LegacyForgeChunkManagerBridge.registerForge(transformer);
            LOGGER.debug("Skipping Forge → NeoForge migration redirects (runtime is not NeoForge)");
            return;
        }

        ForgeNeoForgeSameShapeMoves.register(transformer);
        LegacyBrewingRegistryBridge.register(transformer);
        LegacyForgeEventFactoryBridge.register(transformer, com.retromod.core.ClassResourceInspector::exists);
        LegacyModLoaderBridge.register(transformer, com.retromod.core.ClassResourceInspector::exists);
        // FMLEnvironment's dist and production became getters, and NeoForge has no naming.
        LegacyFmlEnvironmentBridge.register(transformer);
        LegacyTeleporterBridge.register(transformer, com.retromod.core.ClassResourceInspector::exists);
        LegacyTradeBridge.register(transformer);
        LegacyBrewingBridge.register(transformer);
        LegacyDespawnEventBridge.register(transformer, com.retromod.core.ClassResourceInspector::exists);
        transformer.registerClassRedirect(
            "net/minecraftforge/common/MinecraftForge",
            "net/neoforged/neoforge/common/NeoForge"
        );
        transformer.registerClassRedirect(
            "net/minecraftforge/fml/common/Mod",
            "net/neoforged/fml/common/Mod"
        );
        transformer.registerClassRedirect(
            "net/minecraftforge/eventbus/api/SubscribeEvent",
            "net/neoforged/bus/api/SubscribeEvent"
        );
        transformer.registerClassRedirect(
            "net/minecraftforge/eventbus/api/IEventBus",
            "net/neoforged/bus/api/IEventBus"
        );
        transformer.registerClassRedirect(
            "net/minecraftforge/eventbus/api/Event",
            "net/neoforged/bus/api/Event"
        );
        
        // ForgeRegistries and IForgeRegistry are handled by ForgeRegistryApiShim (field redirects to
        // vanilla Registries ResourceKeys), not class-redirected here: a class redirect would rewrite
        // the GETSTATIC owner before those field redirects could match, and NeoForgeRegistries lacks
        // the BLOCKS/ITEMS/... fields anyway (NoSuchFieldError).
        transformer.registerClassRedirect(
            "net/minecraftforge/registries/DeferredRegister",
            "net/neoforged/neoforge/registries/DeferredRegister"
        );
        transformer.registerClassRedirect(
            "net/minecraftforge/registries/RegistryObject",
            "net/neoforged/neoforge/registries/DeferredHolder"
        );
        // RegistryObject.isPresent() is DeferredHolder.isBound(); the call may name either owner.
        for (String holder : new String[]{"net/minecraftforge/registries/RegistryObject",
                "net/neoforged/neoforge/registries/DeferredHolder"}) {
            transformer.registerMethodRedirect(holder, "isPresent", "()Z",
                    "net/neoforged/neoforge/registries/DeferredHolder", "isBound", "()Z");
        }
        // An addon's library has its own NeoForge port, which declares the fields Forge typed
        // RegistryObject as Supplier, Holder or DeferredHolder, so they are read by name instead.
        String libraryFields = "com/retromod/shim/forge/embedded/LibraryRegistryFields";
        SyntheticEmbedder.registerClassResource(transformer, libraryFields, Forge_1_20_to_NeoForge_1_21.class);
        transformer.registerLibraryStaticFieldReader("Lnet/neoforged/neoforge/registries/DeferredHolder;",
                libraryFields, "read");

        // Dist markers: the Dist enum moved from the Forge package to NeoForge. AnnotationPolyfill
        // maps these but doesn't run on the NeoForge path (Fabric + CLI only), so without this a Forge
        // mod using Dist in code hits NoClassDefFoundError. @OnlyIn was deleted; map it to a no-op
        // annotation (metadata only). DistExecutor is supplied as a synthetic by ForgeNeoForgeSynthetics.
        transformer.registerClassRedirect(
            "net/minecraftforge/api/distmarker/Dist",
            "net/neoforged/api/distmarker/Dist"
        );
        transformer.registerClassRedirect(
            "net/minecraftforge/api/distmarker/OnlyIn",
            "java/lang/annotation/Retention"
        );
        transformer.registerClassRedirect(
            "net/minecraftforge/api/distmarker/OnlyIns",
            "java/lang/annotation/Retention"
        );

        // Capabilities are supplied whole by LegacyCapabilitySynthetics (ForgeNeoForgeApiBridge).
        // A class redirect here would rename the mod's references before those synthetics apply.
        
        // ForgeConfigSpec renamed to ModConfigSpec
        transformer.registerClassRedirect(
            "net/minecraftforge/common/ForgeConfigSpec",
            "net/neoforged/neoforge/common/ModConfigSpec"
        );
        transformer.registerClassRedirect(
            "net/minecraftforge/common/ForgeConfigSpec$Builder",
            "net/neoforged/neoforge/common/ModConfigSpec$Builder"
        );
        transformer.registerClassRedirect(
            "net/minecraftforge/common/ForgeConfigSpec$ConfigValue",
            "net/neoforged/neoforge/common/ModConfigSpec$ConfigValue"
        );
        transformer.registerClassRedirect(
            "net/minecraftforge/common/ForgeConfigSpec$BooleanValue",
            "net/neoforged/neoforge/common/ModConfigSpec$BooleanValue"
        );
        transformer.registerClassRedirect(
            "net/minecraftforge/common/ForgeConfigSpec$IntValue",
            "net/neoforged/neoforge/common/ModConfigSpec$IntValue"
        );
        transformer.registerClassRedirect(
            "net/minecraftforge/common/ForgeConfigSpec$DoubleValue",
            "net/neoforged/neoforge/common/ModConfigSpec$DoubleValue"
        );
        transformer.registerClassRedirect(
            "net/minecraftforge/common/ForgeConfigSpec$LongValue",
            "net/neoforged/neoforge/common/ModConfigSpec$LongValue"
        );
        transformer.registerClassRedirect(
            "net/minecraftforge/common/ForgeConfigSpec$EnumValue",
            "net/neoforged/neoforge/common/ModConfigSpec$EnumValue"
        );

        // FML
        transformer.registerClassRedirect(
            "net/minecraftforge/fml/ModLoadingContext",
            "net/neoforged/fml/ModLoadingContext"
        );
        transformer.registerClassRedirect(
            "net/minecraftforge/fml/loading/FMLPaths",
            "net/neoforged/fml/loading/FMLPaths"
        );
        transformer.registerClassRedirect(
            "net/minecraftforge/fml/loading/FMLEnvironment",
            "net/neoforged/fml/loading/FMLEnvironment"
        );
        transformer.registerClassRedirect(
            "net/minecraftforge/fml/LogicalSide",
            "net/neoforged/fml/LogicalSide"
        );
        transformer.registerClassRedirect(
            "net/minecraftforge/fml/util/thread/SidedThreadGroup",
            "net/neoforged/fml/util/thread/SidedThreadGroup"
        );
        transformer.registerClassRedirect(
            "net/minecraftforge/fml/util/thread/SidedThreadGroups",
            "net/neoforged/fml/util/thread/SidedThreadGroups"
        );
        transformer.registerClassRedirect(
            "net/minecraftforge/forgespi/language/IModInfo",
            "net/neoforged/neoforgespi/language/IModInfo"
        );
        // Mods cast their container to reach getEventBus(), which NeoForge's class of the same name keeps.
        transformer.registerClassRedirect(
            "net/minecraftforge/fml/javafmlmod/FMLModContainer",
            NeoForgeModConstructorArgs.FML_MOD_CONTAINER
        );
        // FMLEnvironment.dist stays a field read here. getDist() only exists from NeoForge 1.21.9,
        // and redirecting on every host broke each migrated mod that checked its side on 1.21.1
        // through 1.21.8 with NoSuchMethodError. LegacyFmlEnvironmentBridge redirects it where only
        // the getter exists.

        // ForgeSpawnEggItem's constructor has the same supplier and color shape as the removed
        // DeferredSpawnEggItem API. The embedded replacement moves the entity type onto the modern
        // item properties before calling SpawnEggItem, so generated Forge content can still bind.
        transformer.registerClassRedirect(
            "net/minecraftforge/common/ForgeSpawnEggItem",
            "net/neoforged/neoforge/common/DeferredSpawnEggItem"
        );
        // FMLJavaModLoadingContext (the get().getModEventBus() entry point NeoForge deleted) is
        // redirected to the B4 synthetic's name in ForgeEventApiShim, an API shim that runs on BOTH
        // the offline CLI/AOT batch and the live runtime. This migration shim only runs at runtime
        // (ServiceLoader), so the redirect lives there, not here, to keep the two paths consistent.

        registerNetworkBridge(transformer);
        // Forge 1.20.2 rebuilt networking around ChannelBuilder, which the same shim carries.
        LegacyForgeChannelBridge.register(transformer);
        // NeoForge reads a display test from the mods toml and has no DisplayTest class.
        LegacyDisplayTestBridge.register(transformer);
        // Forge's config screen factory, which NeoForge finds as an IConfigScreenFactory.
        LegacyConfigScreenFactoryBridge.register(transformer);
        // Forge's folder pack, which NeoForge never had, moves onto the vanilla one as on Forge 26.2.
        LegacyPathPackResourcesBridge.registerOnNeoForge(transformer);
        // NeoForge kept Forge's reflection helper under its own package, with the same members and exceptions.
        String reflection = "net/minecraftforge/fml/util/ObfuscationReflectionHelper";
        transformer.registerClassRedirect(reflection, "net/neoforged/fml/util/ObfuscationReflectionHelper");
        for (String failure : new String[]{"$UnableToAccessFieldException", "$UnableToFindFieldException",
                "$UnableToFindMethodException", "$UnknownConstructorException"}) {
            transformer.registerClassRedirect(reflection + failure, "net/neoforged/fml/util/ObfuscationReflectionHelper" + failure);
        }
        ForgeMenuBridge.register(transformer);
        LegacyMenuScreensBridge.register(transformer);
        ForgeNeoForgeApiBridge.register(transformer);
        com.retromod.shim.forge.capability.LegacyGenericListenerBridge.register(transformer);
        
        // client events
        // The NeoForge members later releases moved reach a Forge mod's calls once they name NeoForge's events. The
        // game registers them from the NeoForge chain for every mod; a Forge mod's offline chain has only this shim.
        // They include the HUD event's window and float partial tick (#410) and the target event's getters (#406, #415).
        com.retromod.shim.neoforge.NeoForgeMovedMembers.register(transformer);
        // Forge 1.20.1's getScrollDelta is the vertical scroll, which NeoForge reports beside the horizontal one.
        String scrolled = "net/neoforged/neoforge/client/event/ScreenEvent$MouseScrolled";
        for (String event : new String[] {scrolled, scrolled + "$Pre", scrolled + "$Post",
                "net/neoforged/neoforge/client/event/InputEvent$MouseScrollingEvent"}) {
            transformer.registerMethodRedirect(event, "getScrollDelta", "()D", event, "getScrollDeltaY", "()D");
        }
        transformer.registerClassRedirect(
            "net/minecraftforge/client/event/RenderGuiOverlayEvent",
            "net/neoforged/neoforge/client/event/RenderGuiLayerEvent"
        );
        // Forge's HUD overlays and their events run on NeoForge's GUI layers.
        com.retromod.shim.neoforge.LegacyNeoForgeGuiOverlayBridge.register(transformer);
        // Forge's ShieldBlockEvent is NeoForge's LivingShieldBlockEvent, with the shield damage and cancel renamed (#415).
        LegacyShieldBlockEventBridge.register(transformer);
        // The datapack registry event kept its members. Moved even where 26.3 renamed it again, so that rename follows.
        for (String event : new String[]{"DataPackRegistryEvent", "DataPackRegistryEvent$NewRegistry"}) {
            transformer.registerClassRedirect("net/minecraftforge/registries/" + event, "net/neoforged/neoforge/registries/" + event);
        }
        transformer.registerClassRedirect(
            "net/minecraftforge/client/event/EntityRenderersEvent",
            "net/neoforged/neoforge/client/event/EntityRenderersEvent"
        );
        
        // data generation
        transformer.registerClassRedirect(
            "net/minecraftforge/data/event/GatherDataEvent",
            "net/neoforged/neoforge/data/event/GatherDataEvent"
        );

        // Mod lifecycle + server events (verified against NeoForge 26.2; used by the
        // snapshot.7 acceptance set Macaw's Roofs/Trapdoors/Bridges). FML lifecycle events
        // stay under net.neoforged.fml; server events move to the neoforge package.
        transformer.registerClassRedirect(
            "net/minecraftforge/fml/event/lifecycle/FMLCommonSetupEvent",
            "net/neoforged/fml/event/lifecycle/FMLCommonSetupEvent"
        );
        transformer.registerClassRedirect(
            "net/minecraftforge/fml/event/lifecycle/FMLClientSetupEvent",
            "net/neoforged/fml/event/lifecycle/FMLClientSetupEvent"
        );
        transformer.registerClassRedirect(
            "net/minecraftforge/event/server/ServerStartingEvent",
            "net/neoforged/neoforge/event/server/ServerStartingEvent"
        );
        // Forge extension interfaces (the IForgeItem/IForgeBlock/... a mod's custom Item/Block/
        // Entity/BlockEntity implements) were renamed on NeoForge to I<Type>Extension. Verified
        // present in neoforge-26.2.0.0-beta-universal.jar. A Forge mod's custom Item implements
        // IForgeItem, so without these it dies at construct with NoClassDefFoundError (Macaw's on
        // NeoForge 26.2). NOTE: Forge_1_21_11_to_26_1 has the FORGE-host counterpart (drop just the
        // "I", stay forge-packaged) gated OFF on NeoForge so it can't clobber these.
        transformer.registerClassRedirect(
            "net/minecraftforge/common/extensions/IForgeItem",
            "net/neoforged/neoforge/common/extensions/IItemExtension"
        );
        transformer.registerClassRedirect(
            "net/minecraftforge/common/extensions/IForgeBlock",
            "net/neoforged/neoforge/common/extensions/IBlockExtension"
        );
        transformer.registerClassRedirect(
            "net/minecraftforge/common/extensions/IForgeEntity",
            "net/neoforged/neoforge/common/extensions/IEntityExtension"
        );
        transformer.registerClassRedirect(
            "net/minecraftforge/common/extensions/IForgeBlockEntity",
            "net/neoforged/neoforge/common/extensions/IBlockEntityExtension"
        );
        // A level mixin implements IForgeLevel to hand out multipart entities (#308, More
        // Hitboxes). Both keep their shape on NeoForge 1.21.1 through 26.3.
        transformer.registerClassRedirect(
            "net/minecraftforge/common/extensions/IForgeLevel",
            "net/neoforged/neoforge/common/extensions/ILevelExtension"
        );
        transformer.registerClassRedirect(
            "net/minecraftforge/entity/PartEntity",
            "net/neoforged/neoforge/entity/PartEntity"
        );

        transformer.registerFieldRedirect(
            "net/minecraftforge/common/MinecraftForge",
            "EVENT_BUS",
            "net/neoforged/neoforge/common/NeoForge",
            "EVENT_BUS"
        );
    }

    /** True where Forge still exposes the event-channel object-registration bridge. */
    static boolean supportsForgeOfficialNetworkBridge(String targetVersion) {
        return RetromodVersion.compareMcVersions(targetVersion, "1.20.6") >= 0
                && RetromodVersion.compareMcVersions(targetVersion, "26.1") < 0;
    }

    /** Bridges Forge 1.20.1 networking to the Forge 1.20.6 through 1.21.x surface. */
    static void registerForgeOfficialNetworkBridge(RetromodTransformer transformer) {
        String builder = "com/retromod/shim/forge/embedded/LegacyForgeChannelBuilder";
        String eventAdapter = "com/retromod/shim/forge/embedded/LegacyForgeNetworkEventAdapter";
        String oldBuilder = "net/minecraftforge/network/NetworkRegistry$ChannelBuilder";
        String oldEventChannel = "net/minecraftforge/network/event/EventNetworkChannel";
        String eventChannel = "net/minecraftforge/network/EventNetworkChannel";
        String oldClientPayload =
                "net/minecraftforge/network/NetworkEvent$ClientCustomPayloadEvent";
        String oldServerPayload =
                "net/minecraftforge/network/NetworkEvent$ServerCustomPayloadEvent";
        String payload = "net/minecraftforge/event/network/CustomPayloadEvent";
        String oldContext = "net/minecraftforge/network/NetworkEvent$Context";
        String context = "net/minecraftforge/event/network/CustomPayloadEvent$Context";

        SyntheticEmbedder.registerClassResource(transformer, builder,
                com.retromod.shim.forge.embedded.LegacyForgeChannelBuilder.class);
        SyntheticEmbedder.registerClassResource(transformer, eventAdapter,
                com.retromod.shim.forge.embedded.LegacyForgeNetworkEventAdapter.class);

        transformer.registerClassRedirect(oldBuilder, builder);
        transformer.registerClassRedirect(oldEventChannel, eventChannel);
        transformer.registerClassRedirect(oldClientPayload, payload);
        transformer.registerClassRedirect(oldServerPayload, payload);
        transformer.registerClassRedirect(oldContext, context);

        for (String resourceId : new String[]{
                "Lnet/minecraft/resources/ResourceLocation;",
                "Lnet/minecraft/resources/Identifier;"}) {
            transformer.registerMethodRedirect(
                    builder, "named", "(" + resourceId + ")L" + builder + ";",
                    builder, "named", "(Ljava/lang/Object;)L" + builder + ";");
        }
        transformer.registerMethodRedirect(
                builder, "eventNetworkChannel", "()L" + eventChannel + ";",
                builder, "eventNetworkChannel", "()Ljava/lang/Object;");
        transformer.registerMethodRedirect(
                builder, "simpleChannel",
                "()Lnet/minecraftforge/network/simple/SimpleChannel;",
                builder, "simpleChannel", "()Ljava/lang/Object;");

        transformer.registerConvertingRedirect(
                eventChannel, "registerObject", "(Ljava/lang/Object;)V",
                eventChannel, "registerObject", "(Ljava/lang/Object;)L" + eventChannel + ";",
                0, org.objectweb.asm.Opcodes.POP);
        transformer.registerConvertingRedirect(
                eventChannel, "addListener", "(Ljava/util/function/Consumer;)V",
                eventChannel, "addListener", "(Ljava/util/function/Consumer;)L" + eventChannel + ";",
                0, org.objectweb.asm.Opcodes.POP);

        transformer.registerMethodRedirect(
                payload, "getSource", "()Ljava/util/function/Supplier;",
                eventAdapter, "getSource",
                "(Ljava/lang/Object;)Ljava/util/function/Supplier;", true);
        transformer.registerMethodRedirect(
                context, "getNetworkManager", "()Lnet/minecraft/network/Connection;",
                context, "getConnection", "()Lnet/minecraft/network/Connection;");
    }

    /**
     * The SimpleChannel surface bridge (#156); package-visible so the transform-shape test
     * can exercise it without the NeoForge-host gate.
     */
    static void registerNetworkBridge(RetromodTransformer transformer) {
        // network: the old bare class redirects (NetworkRegistry -> PayloadRegistrar, SimpleChannel
        // -> IPayloadHandler) were actively harmful: NeoForge's PayloadRegistrar has never had
        // newSimpleChannel, so every MCreator-style 1.20.1 mod died NoSuchMethodError in <clinit>
        // (#156, Wonderland). Route the whole SimpleChannel surface onto the embedded NetworkShim
        // instead: the mod loads, its registrations are collected, and NetworkShim registers each
        // channel as a NeoForge payload when NeoForge locks its network registry.
        String netShim = "com/retromod/shim/forge/embedded/NetworkShim";
        String wrapper = netShim + "$SimpleChannelWrapper";
        String builder = netShim + "$MessageBuilder";
        transformer.registerClassRedirect("net/minecraftforge/network/NetworkRegistry", netShim);
        transformer.registerClassRedirect("net/minecraftforge/network/simple/SimpleChannel", wrapper);
        transformer.registerClassRedirect(
            "net/minecraftforge/network/simple/SimpleChannel$MessageBuilder", builder);
        transformer.registerClassRedirect(
            "net/minecraftforge/network/simple/SimpleChannel$MessageBuilder$ToBooleanBiFunction",
            netShim + "$ToBooleanBiFunction");
        transformer.registerClassRedirect(
            "net/minecraftforge/network/NetworkDirection", netShim + "$NetworkDirection");
        // Forge's login handlers took the handshake first; NetworkShim's task sends their messages while a client configures.
        transformer.registerClassRedirect("net/minecraftforge/network/HandshakeHandler", netShim + "$HandshakeHandler");
        transformer.registerClassRedirect("net/minecraftforge/network/HandshakeHandler$HandshakeConsumer",
            netShim + "$HandshakeConsumer");
        // Forge 1.20.2 rebuilt networking and kept these two names for new classes, which Forge
        // 26.x still has, so only a mod written against the old API takes the shim there. NeoForge
        // has neither, so a mod of any version takes it.
        if (!McReflect.isNeoForge()) {
            transformer.limitClassRedirectToModsBefore("net/minecraftforge/network/NetworkRegistry", NETWORK_REWRITE);
            transformer.limitClassRedirectToModsBefore("net/minecraftforge/network/NetworkDirection", NETWORK_REWRITE);
        }
        // newSimpleChannel: the mod's Forge-typed descriptor must erase to the shim's Object form
        // (keyed on both the pre- and post-class-redirect spellings; the return CHECKCASTs back).
        // Class remapping runs first on 26.1, so register both spellings of the resource ID.
        for (String owner : new String[]{"net/minecraftforge/network/NetworkRegistry", netShim}) {
            for (String resourceIdDescriptor : new String[]{
                    "Lnet/minecraft/resources/ResourceLocation;",
                    "Lnet/minecraft/resources/Identifier;"}) {
                for (String ret : new String[]{"Lnet/minecraftforge/network/simple/SimpleChannel;",
                                               "L" + wrapper + ";"}) {
                    transformer.registerMethodRedirect(
                        owner, "newSimpleChannel",
                        "(" + resourceIdDescriptor + "Ljava/util/function/Supplier;"
                            + "Ljava/util/function/Predicate;Ljava/util/function/Predicate;)" + ret,
                        netShim, "newSimpleChannel",
                        "(Ljava/lang/Object;Ljava/util/function/Supplier;Ljava/util/function/Predicate;"
                            + "Ljava/util/function/Predicate;)Ljava/lang/Object;");
                }
            }
        }
        // The direction-qualified messageBuilder: NetworkDirection erases to the shim's Object.
        for (String ret : new String[]{
                "Lnet/minecraftforge/network/simple/SimpleChannel$MessageBuilder;",
                "L" + builder + ";"}) {
            transformer.registerMethodRedirect(
                wrapper, "messageBuilder",
                "(Ljava/lang/Class;ILnet/minecraftforge/network/NetworkDirection;)" + ret,
                wrapper, "messageBuilder",
                "(Ljava/lang/Class;ILjava/lang/Object;)L" + builder + ";");
        }
        registerNetworkDeliveryBridge(transformer, netShim, wrapper);

        // The nested channel builder opens the same channel as newSimpleChannel.
        String channelBuilder = netShim + "$ChannelBuilder";
        transformer.registerClassRedirect("net/minecraftforge/network/NetworkRegistry$ChannelBuilder", channelBuilder);
        for (String owner : new String[]{"net/minecraftforge/network/NetworkRegistry$ChannelBuilder", channelBuilder}) {
            for (String resourceId : new String[]{"Lnet/minecraft/resources/ResourceLocation;",
                    "Lnet/minecraft/resources/Identifier;"}) {
                for (String ret : new String[]{"Lnet/minecraftforge/network/NetworkRegistry$ChannelBuilder;",
                        "L" + channelBuilder + ";"}) {
                    transformer.registerMethodRedirect(owner, "named", "(" + resourceId + ")" + ret,
                            channelBuilder, "named", "(Ljava/lang/Object;)L" + channelBuilder + ";");
                }
            }
            for (String ret : new String[]{"Lnet/minecraftforge/network/simple/SimpleChannel;", "L" + wrapper + ";"}) {
                transformer.registerMethodRedirect(owner, "simpleChannel", "()" + ret,
                        channelBuilder, "simpleChannel", "()L" + wrapper + ";");
            }
        }

        // Forge 47 returns an IndexedMessageCodec.MessageHandler even when callers only discard
        // it. That class no longer exists on NeoForge. Retype the call to the wrapper's erased
        // Object result so the registration is collected without retaining the deleted class.
        String handlerArgs = "ILjava/lang/Class;Ljava/util/function/BiConsumer;"
                + "Ljava/util/function/Function;Ljava/util/function/BiConsumer;";
        String oldHandler = "Lnet/minecraftforge/network/simple/IndexedMessageCodec$MessageHandler;";
        // The second form adds an Optional<NetworkDirection>, which erases to Optional.
        for (String registrationArgs : new String[]{
                "(" + handlerArgs + ")", "(" + handlerArgs + "Ljava/util/Optional;)"}) {
            for (String owner : new String[]{
                    "net/minecraftforge/network/simple/SimpleChannel", wrapper}) {
                transformer.registerConvertingRedirect(
                        owner, "registerMessage", registrationArgs + oldHandler,
                        wrapper, "registerMessage", registrationArgs + "Ljava/lang/Object;", 0, 0);
            }
        }
        registerEventChannelBridge(transformer, netShim);
    }

    /** Forge 1.20.1's event channels, whose listeners read raw payloads, go to LegacyEventChannel. */
    static void registerEventChannelBridge(RetromodTransformer transformer, String netShim) {
        String forge = "net/minecraftforge/network/";
        String channel = "com/retromod/shim/forge/embedded/LegacyEventChannel";
        String oldChannel = forge + "event/EventNetworkChannel";
        String[][] types = {
                {oldChannel, channel},
                {forge + "NetworkEvent", channel + "$NetworkEvent"},
                {forge + "NetworkEvent$ServerCustomPayloadEvent", channel + "$ServerCustomPayloadEvent"},
                {forge + "NetworkEvent$ClientCustomPayloadEvent", channel + "$ClientCustomPayloadEvent"},
                {forge + "ICustomPacket", channel + "$CustomPacket"}};
        for (String[] type : types) {
            transformer.registerClassRedirect(type[0], type[1]);
            // Forge 1.20.2 rebuilt networking, so only a mod written before it takes these.
            transformer.limitClassRedirectToModsBefore(type[0], NETWORK_REWRITE);
        }

        // The channel id erases to Object; the call is keyed on both spellings of it, before and after the redirects.
        String open = "(Ljava/lang/Object;Ljava/util/function/Supplier;Ljava/util/function/Predicate;"
                + "Ljava/util/function/Predicate;)L" + channel + ";";
        for (String owner : new String[]{forge + "NetworkRegistry", netShim}) {
            for (String id : new String[]{"Lnet/minecraft/resources/ResourceLocation;", "Lnet/minecraft/resources/Identifier;"}) {
                for (String ret : new String[]{"L" + oldChannel + ";", "L" + channel + ";"}) {
                    transformer.registerMethodRedirect(owner, "newEventChannel", "(" + id
                            + "Ljava/util/function/Supplier;Ljava/util/function/Predicate;Ljava/util/function/Predicate;)"
                            + ret, channel, "open", open);
                }
            }
        }
        for (String owner : new String[]{oldChannel, channel}) {
            transformer.registerMethodRedirect(owner, "isRemotePresent", "(Lnet/minecraft/network/Connection;)Z",
                    channel, "isRemotePresent", "(Ljava/lang/Object;)Z");
        }

        // Members that name Minecraft types return Object, cast back at the mod's call site.
        for (String[] type : types) {
            if (type[0].equals(oldChannel) || type[0].endsWith("ICustomPacket")) continue;
            for (String owner : type) {
                transformer.registerMethodRedirect(owner, "getPayload", "()Lnet/minecraft/network/FriendlyByteBuf;",
                        channel + "$NetworkEvent", "getPayload", "()Ljava/lang/Object;");
            }
        }
        for (String owner : new String[]{forge + "ICustomPacket", channel + "$CustomPacket"}) {
            transformer.registerMethodRedirect(owner, "getThis", "()Lnet/minecraft/network/protocol/Packet;",
                    channel + "$CustomPacket", "getThis", "()Ljava/lang/Object;");
        }
        // The direction builds the packet on the channel opened under that id.
        for (String owner : new String[]{forge + "NetworkDirection", netShim + "$NetworkDirection"}) {
            for (String id : new String[]{"Lnet/minecraft/resources/ResourceLocation;", "Lnet/minecraft/resources/Identifier;"}) {
                for (String ret : new String[]{"L" + forge + "ICustomPacket;", "L" + channel + "$CustomPacket;"}) {
                    transformer.registerMethodRedirect(owner, "buildPacket",
                            "(Lorg/apache/commons/lang3/tuple/Pair;" + id + ")" + ret,
                            channel, "buildPacket", "(L" + netShim + "$NetworkDirection;Ljava/lang/Object;"
                                    + "Ljava/lang/Object;)L" + channel + "$CustomPacket;", true);
                }
            }
        }
    }

    /**
     * The parts of Forge's networking surface that NetworkShim delivers through NeoForge payloads:
     * the handler context, the packet targets, and the send variants that name Minecraft types.
     * Retromod cannot name those types, so each is erased to Object here and cast back at the
     * mod's call site.
     */
    private static void registerNetworkDeliveryBridge(RetromodTransformer transformer,
            String netShim, String wrapper) {
        String forgeContext = "net/minecraftforge/network/NetworkEvent$Context";
        String context = netShim + "$Context";
        String forgeDistributor = "net/minecraftforge/network/PacketDistributor";
        String distributor = netShim + "$PacketDistributor";
        String forgeTargetPoint = forgeDistributor + "$TargetPoint";
        String targetPoint = distributor + "$TargetPoint";
        String forgeTarget = "Lnet/minecraftforge/network/PacketDistributor$PacketTarget;";
        String forgeDirection = "Lnet/minecraftforge/network/NetworkDirection;";
        String direction = "L" + netShim + "$NetworkDirection;";
        String resourceKey = "Lnet/minecraft/resources/ResourceKey;";

        transformer.registerClassRedirect(forgeContext, context);
        transformer.registerClassRedirect(forgeDistributor, distributor);
        transformer.registerClassRedirect(forgeDistributor + "$PacketTarget", distributor + "$PacketTarget");
        transformer.registerClassRedirect(forgeTargetPoint, targetPoint);
        // The 1.20.2 PacketDistributor and its nested types reuse these names, so on Forge a newer
        // mod's sends keep the host's classes, as do the constructor and method redirects keyed on
        // them. NeoForge has none of them, so there every mod's sends take the shim.
        if (!McReflect.isNeoForge()) {
            for (String shared : new String[]{forgeDistributor, forgeDistributor + "$PacketTarget", forgeTargetPoint}) {
                transformer.limitClassRedirectToModsBefore(shared, NETWORK_REWRITE);
            }
        }

        for (String owner : new String[]{forgeContext, context}) {
            transformer.registerMethodRedirect(owner, "getSender",
                    "()Lnet/minecraft/server/level/ServerPlayer;", context, "getSender", "()Ljava/lang/Object;");
            transformer.registerMethodRedirect(owner, "getNetworkManager",
                    "()Lnet/minecraft/network/Connection;", context, "getNetworkManager", "()Ljava/lang/Object;");
        }

        for (String owner : new String[]{"net/minecraftforge/network/simple/SimpleChannel", wrapper}) {
            for (String target : new String[]{forgeTarget, "L" + distributor + "$PacketTarget;"}) {
                transformer.registerMethodRedirect(owner, "send",
                        "(" + target + "Ljava/lang/Object;)V",
                        wrapper, "send", "(Ljava/lang/Object;Ljava/lang/Object;)V");
            }
            for (String sendDirection : new String[]{forgeDirection, direction}) {
                transformer.registerMethodRedirect(owner, "sendTo",
                        "(Ljava/lang/Object;Lnet/minecraft/network/Connection;" + sendDirection + ")V",
                        wrapper, "sendTo", "(Ljava/lang/Object;Ljava/lang/Object;" + direction + ")V");
            }
            transformer.registerMethodRedirect(owner, "isRemotePresent",
                    "(Lnet/minecraft/network/Connection;)Z", wrapper, "isRemotePresent", "(Ljava/lang/Object;)Z");
            for (String packetDirection : new String[]{forgeDirection, direction}) {
                transformer.registerMethodRedirect(owner, "toVanillaPacket",
                        "(Ljava/lang/Object;" + packetDirection + ")Lnet/minecraft/network/protocol/Packet;",
                        wrapper, "toVanillaPacket", "(Ljava/lang/Object;" + direction + ")Ljava/lang/Object;");
            }
        }
        // A target's send takes a built packet, and a direction answers with the loader's LogicalSide.
        for (String target : new String[]{forgeDistributor + "$PacketTarget", distributor + "$PacketTarget"}) {
            transformer.registerMethodRedirect(target, "send", "(Lnet/minecraft/network/protocol/Packet;)V",
                    distributor + "$PacketTarget", "send", "(Ljava/lang/Object;)V");
        }
        for (String owner : new String[]{"net/minecraftforge/network/NetworkDirection", netShim + "$NetworkDirection"}) {
            for (String side : new String[]{"Lnet/minecraftforge/fml/LogicalSide;", "Lnet/neoforged/fml/LogicalSide;"}) {
                for (String name : new String[]{"getReceptionSide", "getOriginationSide"}) {
                    transformer.registerMethodRedirect(owner, name, "()" + side,
                            netShim + "$NetworkDirection", name, "()Ljava/lang/Object;");
                }
            }
        }

        String pointFactory = "(Ljava/lang/Object;DDDDLjava/lang/Object;)L" + targetPoint + ";";
        String pointFactoryNoExclusion = "(DDDDLjava/lang/Object;)L" + targetPoint + ";";
        for (String owner : new String[]{forgeTargetPoint, targetPoint}) {
            transformer.registerConstructorRedirect(owner,
                    "(Lnet/minecraft/server/level/ServerPlayer;DDDD" + resourceKey + ")V",
                    targetPoint, "of", pointFactory);
            transformer.registerConstructorRedirect(owner, "(DDDD" + resourceKey + ")V",
                    targetPoint, "of", pointFactoryNoExclusion);
            transformer.registerMethodRedirect(owner, "p",
                    "(DDDD" + resourceKey + ")Ljava/util/function/Supplier;",
                    targetPoint, "p", "(DDDDLjava/lang/Object;)Ljava/util/function/Supplier;");
        }
    }

    @Override
    public String[] getShimClasses() {
        // Inner classes must be listed explicitly: the embed loaders resolve exactly these
        // resource names (no glob), and the SimpleChannel bridge redirects point AT the inners
        // (NetworkShim$SimpleChannelWrapper etc.), so an outer-only list left them unresolvable
        // in the mod's module (#156).
        return new String[] {
            "com.retromod.shim.forge.embedded.ForgeRegistriesShim",
            "com.retromod.shim.forge.embedded.CapabilityShim",
            "com.retromod.shim.forge.embedded.CapabilityShim$LazyOptionalWrapper",
            "com.retromod.shim.forge.embedded.CapabilityShim$Tokens",
            "com.retromod.shim.forge.embedded.NetworkShim",
            "com.retromod.shim.forge.embedded.NetworkShim$SimpleChannelWrapper",
            "com.retromod.shim.forge.embedded.NetworkShim$MessageBuilder",
            "com.retromod.shim.forge.embedded.NetworkShim$ToBooleanBiFunction",
            "com.retromod.shim.forge.embedded.NetworkShim$PacketRegistration",
            "com.retromod.shim.forge.embedded.NetworkShim$PacketDistributor",
            "com.retromod.shim.forge.embedded.NetworkShim$PacketDistributor$PacketTarget",
            "com.retromod.shim.forge.embedded.NetworkShim$PacketDistributor$TargetPoint",
            "com.retromod.shim.forge.embedded.NetworkShim$PacketDistributor$Custom",
            "com.retromod.shim.forge.embedded.NetworkShim$NetworkDirection",
            "com.retromod.shim.forge.embedded.NetworkShim$Context",
            "com.retromod.shim.forge.embedded.NetworkShim$PayloadBridge",
            "com.retromod.shim.forge.embedded.NetworkShim$Payload",
            "com.retromod.shim.forge.embedded.NetworkShim$CodecHandler",
            "com.retromod.shim.forge.embedded.NetworkShim$HandlerHandler",
            "com.retromod.shim.forge.embedded.NetworkShim$ChannelBuilder",
            "com.retromod.shim.forge.embedded.NetworkShim$ForgeChannels",
            "com.retromod.shim.forge.embedded.NetworkShim$VanillaTargets",
            "com.retromod.shim.forge.embedded.NetworkShim$LoginMessages",
            "com.retromod.shim.forge.embedded.NetworkShim$HandshakeHandler",
            "com.retromod.shim.forge.embedded.NetworkShim$HandshakeConsumer",
            "com.retromod.shim.forge.embedded.LegacyEventChannel",
            "com.retromod.shim.forge.embedded.LegacyEventChannel$NetworkEvent",
            "com.retromod.shim.forge.embedded.LegacyEventChannel$ServerCustomPayloadEvent",
            "com.retromod.shim.forge.embedded.LegacyEventChannel$ClientCustomPayloadEvent",
            "com.retromod.shim.forge.embedded.LegacyEventChannel$CustomPacket"
        };
    }

    /** Points a call to the removed {@code Entity.getLevel()} at {@code level()}, unless the mod's own class declares it. */
    static void registerEntityGetLevelRename(RetromodTransformer transformer) {
        String entity = "net/minecraft/world/entity/Entity";
        String desc = "()Lnet/minecraft/world/level/Level;";
        ClassNode host = ClassResourceInspector.read(entity);
        if (host != null && host.methods.stream().anyMatch(m -> m.name.equals("getLevel") && m.desc.equals(desc))) {
            return;
        }
        // Calls name the mod's own entity or Player, so the redirect follows the hierarchy.
        transformer.registerInheritedMethodRedirect(entity, "getLevel", desc, entity, "level", desc);
    }

    /** Answers the removed {@code Item.getShareTag(stack)} with the item's own override, else the stack's custom data. */
    static void registerShareTag(RetromodTransformer transformer) {
        String item = "net/minecraft/world/item/Item";
        String desc = "(Lnet/minecraft/world/item/ItemStack;)Lnet/minecraft/nbt/CompoundTag;";
        String helperDesc = "(Ljava/lang/Object;Lnet/minecraft/world/item/ItemStack;)Lnet/minecraft/nbt/CompoundTag;";
        String[] extensions = {"net/minecraftforge/common/extensions/IForgeItem",
                "net/neoforged/neoforge/common/extensions/IItemExtension"};
        for (String extension : extensions) {
            ClassNode host = ClassResourceInspector.read(extension);
            if (host != null && host.methods.stream().anyMatch(m -> m.name.equals("getShareTag") && m.desc.equals(desc))) {
                return;
            }
        }
        // Offline, stacks lost their NBT in 1.20.5.
        if (ClassResourceInspector.read(item) == null
                && RetromodVersion.compareMcVersions(RetromodVersion.TARGET_MC_VERSION, "1.20.5") < 0) {
            return;
        }
        String shareTag = RebuiltApiClasses.ROOT + "forge/common/LegacyShareTag";
        RebuiltApiClasses.registerTree(transformer, shareTag);
        transformer.registerInheritedMethodRedirect(item, "getShareTag", desc, shareTag, "shareTag", helperDesc);
        for (String extension : extensions) {
            transformer.registerMethodRedirect(extension, "getShareTag", desc, shareTag, "shareTag", helperDesc, true);
        }
        // An override's own super call takes Forge's default, so the override does not run again.
        transformer.registerSuperCallHelper(shareTag, "shareTag", helperDesc, "hostShareTag");
    }
}
