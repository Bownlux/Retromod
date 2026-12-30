/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.RetromodTransformer;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;

import java.util.List;

import static org.objectweb.asm.Opcodes.*;

/** The last 26.3 world, worldgen, command and packet members 26.4 removed that mods built for 26.3 still name. */
public final class LegacyWorldCommands264 {

    static final String HELPER = "com/retromod/generated/LegacyWorldCommands264";
    static final String WORLD = RebuiltApiClasses.ROOT + "minecraft/world/level/LegacyWorldMembers264";
    static final String COMMANDS = RebuiltApiClasses.ROOT + "minecraft/commands/LegacyCommandMembers264";
    static final String PARSERS = RebuiltApiClasses.ROOT + "minecraft/commands/LegacyCommandParsers264";
    static final String CONSUME_SOUNDS = RebuiltApiClasses.ROOT + "minecraft/world/item/component/LegacyConsumeSounds264";
    static final String NOISE = RebuiltApiClasses.ROOT + "minecraft/world/level/levelgen/LegacyNoiseDefaults264";
    static final String DEBUG_LINES = RebuiltApiClasses.ROOT + "minecraft/world/level/biome/LegacyBiomeDebugLines";
    static final String PRIVATE_CALLS = RebuiltApiClasses.ROOT + "minecraft/LegacyPrivateCalls264";
    static final String RULES = RebuiltApiClasses.ROOT + "minecraft/world/level/levelgen/structure/templatesystem/";
    static final String RULE_TEST = "net/minecraft/world/level/levelgen/structure/templatesystem/RuleTest";
    static final String RULE_TEST_TYPE = "net/minecraft/world/level/levelgen/structure/templatesystem/RuleTestType";

    private static final String MC = "net/minecraft/";
    private static final String HOLDER = "Lnet/minecraft/core/Holder;";
    private static final String REFERENCE = "Lnet/minecraft/core/Holder$Reference;";
    private static final String OPTIONAL = "Ljava/util/Optional;";
    private static final String STRING = "Ljava/lang/String;";
    private static final String READER = "Lcom/mojang/brigadier/StringReader;";
    private static final String PARSE_RESULTS = "Lcom/mojang/brigadier/ParseResults;";
    private static final String KEY = "Lnet/minecraft/resources/ResourceKey;";

    // ServerLevel's constructor lost the debug flag and the biome zoom seed after the dimension.
    private static final String SERVER_LEVEL = MC + "server/level/ServerLevel";
    private static final String LEVEL_HEAD = "(Lnet/minecraft/server/MinecraftServer;Ljava/util/concurrent/Executor;"
            + "Lnet/minecraft/world/level/storage/LevelStorageSource$LevelStorageAccess;Lnet/minecraft/world/level/storage/ServerLevelData;"
            + KEY + "Lnet/minecraft/world/level/dimension/LevelStem;";
    static final String OLD_SERVER_LEVEL = LEVEL_HEAD + "ZJLjava/util/List;Z)";
    static final String NEW_SERVER_LEVEL = LEVEL_HEAD + "Ljava/util/List;Z)";
    // The bootstraps that filled a registry and returned an entry now fill a writable one and return nothing.
    static final String[][] BOOTSTRAPS = {
        {"world/entity/npc/villager/VillagerProfession", "Lnet/minecraft/world/entity/npc/villager/VillagerProfession;"},
        {"world/entity/npc/villager/VillagerType", "Lnet/minecraft/world/entity/npc/villager/VillagerType;"},
        {"world/level/biome/BiomeSources", "Lcom/mojang/serialization/MapCodec;"},
    };

    // NoiseChunk takes its context, final density and aquifer settings now, and no longer the beardifier and blender.
    private static final String NOISE_CHUNK = MC + "world/level/levelgen/NoiseChunk";
    private static final String LEVELGEN = "Lnet/minecraft/world/level/levelgen/";
    static final String OLD_NOISE_CHUNK = "(" + LEVELGEN + "RandomState;" + LEVELGEN + "Beardifier;" + LEVELGEN + "NoiseGeneratorSettings;"
            + LEVELGEN + "Aquifer$FluidPicker;" + LEVELGEN + "blending/Blender;" + LEVELGEN + "densityfunction/DensityVolume;)";
    static final String NEW_NOISE_CHUNK = "(" + LEVELGEN + "RandomState;" + LEVELGEN + "densityfunction/DensityVolume;"
            + "Lnet/minecraft/util/context/ContextMap;" + LEVELGEN + "densityfunction/DensityFunction;" + LEVELGEN + "Aquifer$Config;"
            + LEVELGEN + "Aquifer$FluidPicker;)";
    // InterpolatedFunction became the general UpscaleFunction, which interpolates linearly per axis.
    private static final String INTERPOLATED = MC + "world/level/levelgen/densityfunction/op/InterpolatedFunction";
    private static final String UPSCALE = MC + "world/level/levelgen/densityfunction/op/upscale/UpscaleFunction";
    private static final String DENSITY = LEVELGEN + "densityfunction/DensityFunction;";
    // The equipment predicate gained a saddle slot after the body slot.
    private static final String EQUIPMENT = MC + "advancements/predicates/entity/EntityEquipmentPredicate";
    static final String OLD_EQUIPMENT = "(" + OPTIONAL.repeat(7) + ")";

    // ClientboundExplodePacket lost the knockback and the sound switch, and made the particle and sound optional.
    private static final String EXPLODE = MC + "network/protocol/game/ClientboundExplodePacket";
    private static final String EXPLODE_HEAD = "(Lnet/minecraft/world/phys/Vec3;FI";
    private static final String BLOCK_PARTICLES = "Lnet/minecraft/util/random/WeightedList;";
    static final String OLD_EXPLODE = EXPLODE_HEAD + OPTIONAL + "Lnet/minecraft/core/particles/ParticleOptions;" + HOLDER + BLOCK_PARTICLES + "Z)";
    static final String NEW_EXPLODE = EXPLODE_HEAD + OPTIONAL + OPTIONAL + BLOCK_PARTICLES + ")";
    private static final String STATUS = MC + "network/protocol/status/ServerStatus";
    static final String OLD_STATUS = "(Lnet/minecraft/network/chat/Component;" + OPTIONAL + OPTIONAL + OPTIONAL + "Z)";
    private static final String POSITION_SYNC = MC + "network/protocol/game/ClientboundEntityPositionSyncPacket";
    static final String OLD_POSITION_SYNC = "(ILnet/minecraft/world/entity/PositionPath;FFZ)";
    private static final String DISCOVERY = "com/mojang/authlib/services/MinecraftServicesDiscoveryService";

    // The baby sounds 26.3 kept as fields, which 26.4 keeps in one sound set per animal: {field, set, accessor}.
    static final String[][] BABY_SOUNDS = babySounds();

    private LegacyWorldCommands264() {}

    /** Registers every repair; the 26.4 shim calls this inside its host-code window, so 26.3 and older hosts keep their members. */
    public static void register(RetromodTransformer t) {
        t.registerSyntheticClass(HELPER, generateHelper());
        RebuiltApiClasses.registerTree(t, WORLD);
        RebuiltApiClasses.registerTree(t, COMMANDS);
        RebuiltApiClasses.registerTree(t, PARSERS);
        RebuiltApiClasses.registerTree(t, PRIVATE_CALLS);
        RebuiltApiClasses.registerTree(t, NOISE);
        registerLevels(t);
        registerWorldgen(t);
        registerRuleTests(t);
        registerBlocksAndItems(t);
        registerEntities(t);
        // Old entity overrides and calls of fall damage, equip sounds and same-entity checks take 26.4's forms per class.
        t.enablePostProcess(LegacyEntityOverrides264Adapter.FLAG);
        registerCommands(t);
        registerPackets(t);
        registerSounds(t);
    }

    private static void registerLevels(RetromodTransformer t) {
        // A server level still answers; a client level reports as 26.3 did. A mod's own level keeps its own answer.
        for (String owner : new String[] {MC + "world/level/Level", MC + "client/multiplayer/ClientLevel"}) {
            t.registerMethodRedirect(owner, "gatherChunkSourceStats", "()" + STRING, WORLD, "gatherChunkSourceStats",
                    "(Ljava/lang/Object;)" + STRING, true);
        }
        // Also through a Level reference, as Iceberg calls it on its own level.
        t.routeOwnOverrides(WORLD, "gatherChunkSourceStats", "(Ljava/lang/Object;)" + STRING);
        String manager = MC + "world/level/entity/TransientEntitySectionManager";
        t.registerMethodRedirect(manager, "gatherStats", "()" + STRING, WORLD, "gatherStats", "(L" + manager + ";)" + STRING, true);
        // 26.4 reads biomes per block, so every attribute is full resolution and the old tuning flag has nothing to set.
        String attribute = MC + "world/attribute/EnvironmentAttribute";
        t.registerTypedFieldStaticBridge(attribute, "fullResolutionBiomes", "Z", WORLD, "fullResolutionBiomes", "(Ljava/lang/Object;)Z",
                "setFullResolutionBiomes", "(Ljava/lang/Object;Z)V");
        t.registerMethodRedirect(attribute, "isFullResolutionBiomes", "()Z", WORLD, "fullResolutionBiomes", "(Ljava/lang/Object;)Z", true);
        String level = "L" + SERVER_LEVEL + ";";
        t.registerConstructorRedirect(SERVER_LEVEL, OLD_SERVER_LEVEL + "V", HELPER, "newServerLevel", OLD_SERVER_LEVEL + level);
        // The server applies an explosion's knockback itself now, so no player is left for an old caller to push.
        t.registerMethodRedirect(MC + "world/level/ServerExplosion", "getHitPlayers", "()Ljava/util/Map;", HELPER, "hitPlayers",
                "(Ljava/lang/Object;)Ljava/util/Map;", true);
    }

    private static void registerWorldgen(RetromodTransformer t) {
        String settings = MC + "world/level/levelgen/NoiseGeneratorSettings";
        String state = "Lnet/minecraft/world/level/block/state/BlockState;";
        t.registerMethodRedirect(settings, "defaultBlock", "()" + state, NOISE, "defaultBlock", "(L" + settings + ";)" + state, true);
        t.registerStandInStaticFieldBridge(MC + "SharedConstants", "DEBUG_AQUIFERS", WORLD, "debugAquifers", "()Z");
        // Biome debug lines became name and value pairs; a mod's own biome source forwards through the same call.
        String source = MC + "world/level/biome/BiomeSource";
        String debugArgs = "Ljava/util/List;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/biome/Climate$Sampler;)V";
        t.registerInheritedMethodRedirect(source, "addDebugInfo", "(" + debugArgs, WORLD, "addDebugInfo", "(L" + source + ";" + debugArgs);
        t.registerMethodRedirect(source, "addDebugInfo", "(" + debugArgs, WORLD, "addDebugInfo", "(L" + source + ";" + debugArgs, true);
        // A call through BiomeSource on a mod's source, as lithostitched's delegating source makes, reaches that source's lines.
        t.routeOwnOverrides(WORLD, "addDebugInfo", "(L" + source + ";" + debugArgs);
        // A mixin handler on the new addDebugInfo appends its 26.3 lines to this list instead (MixinSuppliedArguments).
        RebuiltApiClasses.registerTree(t, DEBUG_LINES);
        String chunk = "L" + NOISE_CHUNK + ";";
        t.registerConstructorRedirect(NOISE_CHUNK, OLD_NOISE_CHUNK + "V", HELPER, "newNoiseChunk", OLD_NOISE_CHUNK + chunk);
        String upscale = "L" + UPSCALE + ";";
        t.registerClassRedirect(INTERPOLATED, UPSCALE);
        t.limitClassRedirectToModsBefore(INTERPOLATED, "26.4");
        for (String owner : new String[] {INTERPOLATED, UPSCALE}) {
            t.registerConstructorRedirect(owner, "(" + DENSITY + "II)V", HELPER, "interpolated", "(" + DENSITY + "II)" + upscale);
            t.registerMethodRedirect(owner, "cellSizeXz", "()I", HELPER, "cellSizeXz", "(" + upscale + ")I", true);
            t.registerMethodRedirect(owner, "cellSizeY", "()I", HELPER, "cellSizeY", "(" + upscale + ")I", true);
        }
        // Tree growers lost their names; the rebuilt codec names vanilla's growers by their fields, as 26.3 did.
        t.registerStandInStaticFieldBridge(MC + "world/level/block/grower/TreeGrower", "CODEC", WORLD, "treeGrowerCodec",
                "()Lcom/mojang/serialization/Codec;");
        String pieces = MC + "world/level/levelgen/structure/pieces/PiecesContainer";
        t.registerMethodRedirect(pieces, "isEmpty", "()Z", HELPER, "piecesEmpty", "(L" + pieces + ";)Z", true);
        for (String[] bootstrap : BOOTSTRAPS) {
            t.registerMethodRedirect(MC + bootstrap[0], "bootstrap", "(Lnet/minecraft/core/Registry;)" + bootstrap[1], HELPER,
                    "bootstrap" + bootstrap[0].substring(bootstrap[0].lastIndexOf('/') + 1), "(Lnet/minecraft/core/Registry;)" + bootstrap[1]);
        }
        // Private methods a mod widened in their 26.3 shape keep that shape here and reach 26.4's form reflectively.
        String jigsaw = "(Lnet/minecraft/world/level/levelgen/RandomState;IZLnet/minecraft/world/level/chunk/ChunkGenerator;"
                + "Lnet/minecraft/world/level/levelgen/structure/templatesystem/StructureTemplateManager;Lnet/minecraft/world/level/LevelHeightAccessor;"
                + "Lnet/minecraft/util/RandomSource;Lnet/minecraft/core/Registry;Lnet/minecraft/world/level/levelgen/structure/PoolElementStructurePiece;"
                + "Ljava/util/List;Lnet/minecraft/world/phys/shapes/VoxelShape;"
                + "Lnet/minecraft/world/level/levelgen/structure/pools/alias/PoolAliasLookup;"
                + "Lnet/minecraft/world/level/levelgen/structure/templatesystem/LiquidSettings;)V";
        t.registerMethodRedirect(MC + "world/level/levelgen/structure/pools/JigsawPlacement", "addPieces", jigsaw, PRIVATE_CALLS, "addPieces",
                "(Ljava/lang/Object;IZ" + "Ljava/lang/Object;".repeat(10) + ")V");
        String poi = "Lnet/minecraft/world/entity/ai/village/poi/PoiType;";
        // The type comes back as Object and is cast to the old return type at the call.
        t.registerMethodRedirect(MC + "world/entity/ai/village/poi/PoiTypes", "register",
                "(Lnet/minecraft/core/Registry;" + KEY + "Ljava/util/Set;II)" + poi, PRIVATE_CALLS, "registerPoi",
                "(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;II)Ljava/lang/Object;");
        String paintings = "(Lnet/minecraft/world/item/CreativeModeTab$Output;Lnet/minecraft/core/HolderLookup$Provider;"
                + "Lnet/minecraft/core/HolderLookup$RegistryLookup;Ljava/util/function/Predicate;Lnet/minecraft/world/item/CreativeModeTab$TabVisibility;)V";
        t.registerMethodRedirect(MC + "world/item/CreativeModeTabs", "generatePresetPaintings", paintings, PRIVATE_CALLS,
                "generatePresetPaintings", "(" + "Ljava/lang/Object;".repeat(5) + ")V");
        t.registerMethodRedirect(MC + "world/level/levelgen/structure/templatesystem/StructureTemplate", "setAuthor", "(" + STRING + ")V",
                PRIVATE_CALLS, "setTemplateAuthor", "(Ljava/lang/Object;" + STRING + ")V", true);
        // Value output contexts take the narrower holder getter provider, which every lookup provider is.
        String output = MC + "world/level/storage/TagValueOutput";
        String reporter = "Lnet/minecraft/util/ProblemReporter;";
        t.registerMethodRedirect(output, "createWithContext", "(" + reporter + "Lnet/minecraft/core/HolderLookup$Provider;)L" + output + ";",
                output, "createWithContext", "(" + reporter + "Lnet/minecraft/core/HolderGetter$Provider;)L" + output + ";");
        // A slot made directly, not only through a subclass, is a container slot.
        String slot = MC + "world/inventory/Slot";
        String slotArgs = "(Lnet/minecraft/world/Container;III)";
        t.registerConstructorRedirect(slot, slotArgs + "V", HELPER, "newSlot", slotArgs + "L" + slot + ";");
        // WoodType's name map went with its registry; the rebuilt registry answers it.
        t.registerStandInStaticFieldBridge(MC + "world/level/block/state/properties/WoodType", "TYPES",
                RebuiltApiClasses.ROOT + "minecraft/world/level/block/state/properties/LegacyWoodTypeRegistry", "types", "()Ljava/util/Map;");
        // The built-in registry loaders became a builder; their ids are the registries' ids.
        t.registerStandInStaticFieldBridge(MC + "core/registries/BuiltInRegistries", "LOADERS", WORLD, "registryLoaders", "()Ljava/util/Map;");
    }

    // Rule tests became an interface whose codec 26.4 registers in place of the type, the 26.3 placement modifier change again.
    private static void registerRuleTests(RetromodTransformer t) {
        String base = RULES + "LegacyRuleTest";
        String type = RULES + "LegacyRuleTestType";
        String types = RULES + "LegacyRuleTestTypes";
        for (String root : new String[] {base, type, types}) RebuiltApiClasses.registerTree(t, root);
        t.registerSuperclassRebase(RULE_TEST, base);
        t.registerClassRedirect(RULE_TEST_TYPE, type);
        t.limitClassRedirectToModsBefore(RULE_TEST_TYPE, "26.4");
        String mapCodec = "Lcom/mojang/serialization/MapCodec;";
        t.registerMethodRedirect(RULE_TEST_TYPE, "codec", "()" + mapCodec, types, "codec", "(Ljava/lang/Object;)" + mapCodec, true);
        t.registerMethodRedirect(RULE_TEST_TYPE, "register", "(" + STRING + mapCodec + ")L" + RULE_TEST_TYPE + ";", types, "register",
                "(" + STRING + mapCodec + ")L" + type + ";");
        // A type made as () -> CODEC becomes the codec 26.4 registers. The interface is read either way, since the class move may have run.
        RetromodTransformer.LambdaAdapter wrap = new RetromodTransformer.LambdaAdapter("java/util/function/Supplier", "get",
                "()Ljava/lang/Object;", types, "wrap", "(Ljava/util/function/Supplier;)L" + type + ";");
        for (String iface : new String[] {RULE_TEST_TYPE, type}) t.registerLambdaAdapter(iface, "codec", "()" + mapCodec, wrap);
        t.registerFieldRedirect(MC + "core/registries/Registries", "RULE_TEST", MC + "core/registries/Registries", "RULE_TEST_TYPE");
        t.registerFieldRedirect(MC + "core/registries/BuiltInRegistries", "RULE_TEST", MC + "core/registries/BuiltInRegistries", "RULE_TEST_TYPE");
    }

    private static void registerBlocksAndItems(RetromodTransformer t) {
        // Block properties keep a sound set key where the sound type was; the rebuilt sound type stands for it.
        String properties = MC + "world/level/block/state/BlockBehaviour$Properties";
        String legacySound = RebuiltApiClasses.ROOT + "minecraft/world/level/block/LegacySoundType";
        for (String desc : new String[] {"Lnet/minecraft/world/level/block/SoundType;", "L" + legacySound + ";"}) {
            t.registerTypedFieldStaticBridge(properties, "soundType", desc, WORLD, "soundType", "(L" + properties + ";)L" + legacySound + ";", null, null);
        }
        String itemProperties = MC + "world/item/Item$Properties";
        String initializer = "Lnet/minecraft/core/component/DataComponentInitializers$Initializer;";
        String nameAndModel = "Lnet/minecraft/network/chat/Component;Lnet/minecraft/resources/Identifier;";
        t.registerMethodRedirect(itemProperties, "finalizeInitializer", "(" + nameAndModel + ")" + initializer, WORLD, "finalizeInitializer",
                "(L" + itemProperties + ";" + nameAndModel + ")" + initializer, true);
        String blocks = MC + "world/item/component/BlocksAttacks";
        String damageArgs = "Lnet/minecraft/world/damagesource/DamageSource;FD";
        t.registerMethodRedirect(blocks, "resolveBlockedDamage", "(" + damageArgs + ")F", WORLD, "resolveBlockedDamage",
                "(L" + blocks + ";" + damageArgs + ")F", true);
        t.registerConstructorRedirect(EQUIPMENT, OLD_EQUIPMENT + "V", HELPER, "newEquipmentPredicate", OLD_EQUIPMENT + "L" + EQUIPMENT + ";");
        String builder = MC + "advancements/predicates/StatePropertiesPredicate$Builder";
        t.registerMethodRedirect(builder, "build", "()" + OPTIONAL, WORLD, "buildStateProperties", "(L" + builder + ";)" + OPTIONAL, true);
    }

    private static void registerEntities(RetromodTransformer t) {
        // Another look control's tuning lives on 26.4's standard control as protected fields a mod's own control cannot read there.
        String look = MC + "world/entity/ai/control/LookControl";
        for (String[] field : new String[][] {{"lookAtCooldown", "I"}, {"xMaxRotAngle", "F"}, {"yMaxRotSpeed", "F"}}) {
            t.registerExactTypedFieldStaticBridge(look, field[0], field[1], WORLD, field[0], "(Ljava/lang/Object;)" + field[1], null, null);
        }
        // The consume sound override moved from an interface onto LivingEntity; an old entity's override is bridged per class.
        RebuiltApiClasses.registerTree(t, LegacyEntityOverrides264Adapter.CONSUME_SOUND);
        String override = MC + "world/item/component/Consumable$OverrideConsumeSound";
        t.registerClassRedirect(override, LegacyEntityOverrides264Adapter.CONSUME_SOUND);
        t.limitClassRedirectToModsBefore(override, "26.4");
        // Vanilla's wandering trader no longer implements it, so old checks and calls on the interface go to helpers that ask 26.4.
        RebuiltApiClasses.registerTree(t, CONSUME_SOUNDS);
        t.registerInterfaceInstanceofHelper(LegacyEntityOverrides264Adapter.CONSUME_SOUND, CONSUME_SOUNDS, "isOverride");
        String getSound = "(Lnet/minecraft/world/item/ItemStack;)Lnet/minecraft/sounds/SoundEvent;";
        for (String owner : new String[] {override, LegacyEntityOverrides264Adapter.CONSUME_SOUND}) {
            t.registerMethodRedirect(owner, "getConsumeSound", getSound, CONSUME_SOUNDS, "getConsumeSound",
                    "(Ljava/lang/Object;" + getSound.substring(1), true);
            t.limitRedirectToModsBefore(owner, "getConsumeSound", getSound, "26.4");
        }
        // The fall location became FellFromLocation with the same values; a block's location is the block state's to answer now.
        String damage = MC + "world/damagesource/";
        t.registerClassRedirect(damage + "FallLocation", damage + "FellFromLocation");
        String living = "(Lnet/minecraft/world/entity/LivingEntity;)L";
        for (String owner : new String[] {damage + "FallLocation", damage + "FellFromLocation"}) {
            t.registerMethodRedirect(owner, "getCurrentFallLocation", living + owner + ";", damage + "FellFromLocation",
                    "getCurrentFellFromLocation", living + damage + "FellFromLocation;");
            t.registerMethodRedirect(damage + "CombatEntry", "fallLocation", "()L" + owner + ";", damage + "CombatEntry",
                    "fellFromLocation", "()L" + damage + "FellFromLocation;");
        }
    }

    private static void registerCommands(RetromodTransformer t) {
        // The build context lost its registries; a lookup taken from it reads the running ones when used.
        String buildContext = MC + "commands/CommandBuildContext";
        String lookup = "Lnet/minecraft/core/HolderLookup$RegistryLookup;";
        t.registerMethodRedirect(buildContext, "lookupOrThrow", "(" + KEY + ")" + lookup, COMMANDS, "lookupOrThrow",
                "(Ljava/lang/Object;" + KEY + ")" + lookup, true);
        t.registerMethodRedirect(buildContext, "getOrThrow", "(" + KEY + ")" + REFERENCE, COMMANDS, "getOrThrow",
                "(Ljava/lang/Object;" + KEY + ")" + REFERENCE, true);
        // Suggestion sources lost registryAccess(). The class move may already have renamed the old owner.
        for (String owner : new String[] {MC + "commands/SharedSuggestionProvider", MC + "commands/suggestions/SuggestionContext"}) {
            t.registerMethodRedirect(owner, "registryAccess", "()Lnet/minecraft/core/RegistryAccess;", COMMANDS, "registryAccess",
                    "(Ljava/lang/Object;)Lnet/minecraft/core/RegistryAccess;", true);
        }
        String sourceStack = MC + "commands/CommandSourceStack";
        String dispatcher = "Lcom/mojang/brigadier/CommandDispatcher;";
        t.registerMethodRedirect(sourceStack, "dispatcher", "()" + dispatcher, COMMANDS, "dispatcher", "(L" + sourceStack + ";)" + dispatcher, true);
        // Parse results run through 26.4's parse box; the old dispatcher view keeps the source they were parsed for.
        String commands = MC + "commands/Commands";
        String mapper = "Ljava/util/function/UnaryOperator;";
        t.registerMethodRedirect(commands, "mapSource", "(" + PARSE_RESULTS + mapper + ")" + PARSE_RESULTS, COMMANDS, "mapSource",
                "(" + PARSE_RESULTS + mapper + ")" + PARSE_RESULTS);
        t.registerMethodRedirect(commands, "performCommand", "(" + PARSE_RESULTS + STRING + ")V", COMMANDS, "performCommand",
                "(Ljava/lang/Object;" + PARSE_RESULTS + STRING + ")V", true);
        // Packrat parsers read a parser state now, and 26.4's codec parser casts it to one that carries registries.
        String parser = MC + "util/parsing/packrat/commands/CommandArgumentParser";
        String withCodec = "(Lcom/mojang/serialization/DynamicOps;L" + parser + ";Lcom/mojang/serialization/Codec;"
                + "Lcom/mojang/brigadier/exceptions/DynamicCommandExceptionType;)L" + parser + ";";
        for (String owner : new String[] {parser, MC + "util/parsing/packrat/commands/Grammar"}) {
            t.registerMethodRedirect(owner, "parseForCommands", "(" + READER + ")Ljava/lang/Object;", PARSERS, "parseForCommands",
                    "(L" + parser + ";" + READER + ")Ljava/lang/Object;", true);
            // withCodec became static with the same descriptor, so an old instance call finds no method.
            t.registerMethodRedirect(owner, "withCodec", withCodec, PARSERS, "withCodec", "(Ljava/lang/Object;" + withCodec.substring(1), true);
            t.limitRedirectToModsBefore(owner, "withCodec", withCodec, "26.4");
        }
        // An older mod may keep its build context as a registry provider, which 26.4's context is not. Only mods that name
        // the context, by its Mojang or intermediary name, take this, so other mods' saves keep the direct call.
        String ops = "(Lcom/mojang/serialization/DynamicOps;)Lnet/minecraft/resources/RegistryOps;";
        for (String owner : new String[] {MC + "core/HolderLookup$Provider", buildContext}) {
            t.registerMethodRedirect(owner, "createSerializationContext", ops, PARSERS, "createSerializationContext",
                    "(Ljava/lang/Object;" + ops.substring(1), true);
            t.limitRedirectToModsBefore(owner, "createSerializationContext", ops, "26.4");
            t.limitRedirectToModsNaming(owner, "createSerializationContext", ops, List.of(buildContext, "net/minecraft/class_7157"));
        }
        // Text parsed outside a command gets a context with every permission, as 26.3 parsed it with no source.
        String entityArgument = MC + "commands/arguments/EntityArgument";
        String selector = "Lnet/minecraft/commands/arguments/selector/EntitySelector;";
        t.registerMethodRedirect(entityArgument, "parse", "(" + READER + ")" + selector, COMMANDS, "parseEntity",
                "(Ljava/lang/Object;" + READER + ")" + selector, true);
        String arguments = MC + "commands/arguments/";
        t.registerMethodRedirect(arguments + "ResourceArgument", "parse", "(" + READER + ")" + REFERENCE, COMMANDS, "parseResource",
                "(Ljava/lang/Object;" + READER + ")Ljava/lang/Object;", true);
        String profiles = "L" + arguments + "GameProfileArgument$Result;";
        t.registerMethodRedirect(arguments + "GameProfileArgument", "parse", "(" + READER + ")" + profiles, COMMANDS, "parseProfiles",
                "(Ljava/lang/Object;" + READER + ")Ljava/lang/Object;", true);
        // IdentifierArgument.id() hands out 26.4's argument wrapper, which old callers pass on as an argument type.
        t.registerUncastReturnRedirect(arguments + "IdentifierArgument", "id", "()L" + arguments + "IdentifierArgument;",
                "()Lcom/mojang/brigadier/arguments/ArgumentType;");
        // The coordinate errors moved to WorldCoordinates with the same messages.
        String coordinates = arguments + "coordinates/";
        String[][] errors = {
            {"Vec3Argument", "ERROR_NOT_COMPLETE", "ERROR_NOT_COMPLETE_3D"}, {"Vec3Argument", "ERROR_MIXED_TYPE", "ERROR_MIXED_TYPE"},
            {"Vec2Argument", "ERROR_NOT_COMPLETE", "ERROR_NOT_COMPLETE_2D"}, {"ColumnPosArgument", "ERROR_NOT_COMPLETE", "ERROR_NOT_COMPLETE_2D"},
        };
        for (String[] error : errors) {
            t.registerFieldRedirect(coordinates + error[0], error[1], coordinates + "WorldCoordinates", error[2]);
        }
        // An item parser reads through the narrower holder getter provider, which every lookup provider is.
        String itemParser = arguments + "item/ItemParser";
        String lookups = "Lnet/minecraft/core/HolderLookup$Provider;";
        t.registerConstructorRedirect(itemParser, "(" + lookups + ")V", HELPER, "newItemParser", "(" + lookups + ")L" + itemParser + ";");
        String particles = "(" + READER + "Lnet/minecraft/core/HolderLookup$Provider;)Lnet/minecraft/core/particles/ParticleOptions;";
        t.registerMethodRedirect(MC + "commands/arguments/ParticleArgument", "readParticle", particles, COMMANDS, "readParticle", particles);
    }

    private static void registerPackets(RetromodTransformer t) {
        String packet = "L" + EXPLODE + ";";
        t.registerConstructorRedirect(EXPLODE, OLD_EXPLODE + "V", HELPER, "newExplodePacket", OLD_EXPLODE + packet);
        String[][] reads = {
            {"explosionParticle", "Lnet/minecraft/core/particles/ParticleOptions;"}, {"explosionSound", HOLDER},
            {"playSound", "Z"}, {"playerKnockback", OPTIONAL},
        };
        for (String[] read : reads) {
            t.registerMethodRedirect(EXPLODE, read[0], "()" + read[1], HELPER, read[0], "(" + packet + ")" + read[1], true);
        }
        t.registerConstructorRedirect(STATUS, OLD_STATUS + "V", HELPER, "newServerStatus", OLD_STATUS + "L" + STATUS + ";");
        t.registerConstructorRedirect(POSITION_SYNC, OLD_POSITION_SYNC + "V", HELPER, "newPositionSync", OLD_POSITION_SYNC + "L" + POSITION_SYNC + ";");
        // Authlib 13 asks which game version a discovery service is for.
        String service = "L" + DISCOVERY + ";";
        t.registerMethodRedirect(DISCOVERY, "create", "(Ljava/net/Proxy;Z)" + service, HELPER, "discovery", "(Ljava/net/Proxy;Z)" + service);
        t.registerMethodRedirect(DISCOVERY, "create", "(Ljava/net/Proxy;)" + service, HELPER, "discovery", "(Ljava/net/Proxy;)" + service);
    }

    private static void registerSounds(RetromodTransformer t) {
        for (String[] sound : BABY_SOUNDS) {
            t.registerStandInStaticFieldBridge(MC + "sounds/SoundEvents", sound[0], HELPER, sound[0], "()" + REFERENCE);
        }
    }

    /** The bodies behind the packet, explosion, authlib and baby sound redirects. */
    public static byte[] generateHelper() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V17, ACC_PUBLIC | ACC_FINAL | ACC_SUPER, HELPER, null, "java/lang/Object", null);
        generateExplodePacket(cw);
        generatePackets(cw);
        generateDiscovery(cw);
        for (String[] sound : BABY_SOUNDS) {
            MethodVisitor mv = method(cw, sound[0], "()" + REFERENCE);
            mv.visitFieldInsn(GETSTATIC, MC + "sounds/SoundEvents", sound[1], "L" + sound[2] + ";");
            mv.visitMethodInsn(INVOKEVIRTUAL, sound[2], sound[3], "()" + OPTIONAL, false);
            mv.visitMethodInsn(INVOKEVIRTUAL, "java/util/Optional", "orElseThrow", "()Ljava/lang/Object;", false);
            mv.visitTypeInsn(CHECKCAST, "net/minecraft/core/Holder$Reference");
            end(mv, ARETURN);
        }
        generateWorld(cw);
        MethodVisitor hit = method(cw, "hitPlayers", "(Ljava/lang/Object;)Ljava/util/Map;");
        hit.visitMethodInsn(INVOKESTATIC, "java/util/Map", "of", "()Ljava/util/Map;", true);
        end(hit, ARETURN);
        cw.visitEnd();
        return cw.toByteArray();
    }

    // Slots: center 0, radius 1, blocks 2, knockback 3, particle 4, sound 5, block particles 6, play sound 7, new sound 8.
    private static void generateExplodePacket(ClassWriter cw) {
        String packet = "L" + EXPLODE + ";";
        MethodVisitor create = method(cw, "newExplodePacket", OLD_EXPLODE + packet);
        // A silenced explosion has no sound in 26.4's packet, so the sound is worked out first into slot 8.
        org.objectweb.asm.Label silent = new org.objectweb.asm.Label();
        org.objectweb.asm.Label sound = new org.objectweb.asm.Label();
        create.visitVarInsn(ILOAD, 7);
        create.visitJumpInsn(IFEQ, silent);
        create.visitVarInsn(ALOAD, 5);
        create.visitMethodInsn(INVOKESTATIC, "java/util/Optional", "ofNullable", "(Ljava/lang/Object;)" + OPTIONAL, false);
        create.visitJumpInsn(GOTO, sound);
        create.visitLabel(silent);
        create.visitFrame(F_SAME, 0, null, 0, null);
        create.visitMethodInsn(INVOKESTATIC, "java/util/Optional", "empty", "()" + OPTIONAL, false);
        create.visitLabel(sound);
        create.visitFrame(F_SAME1, 0, null, 1, new Object[] {"java/util/Optional"});
        create.visitVarInsn(ASTORE, 8);
        // The knockback travels apart from the packet now.
        create.visitTypeInsn(NEW, EXPLODE);
        create.visitInsn(DUP);
        create.visitVarInsn(ALOAD, 0);
        create.visitVarInsn(FLOAD, 1);
        create.visitVarInsn(ILOAD, 2);
        create.visitVarInsn(ALOAD, 4);
        create.visitMethodInsn(INVOKESTATIC, "java/util/Optional", "ofNullable", "(Ljava/lang/Object;)" + OPTIONAL, false);
        create.visitVarInsn(ALOAD, 8);
        create.visitVarInsn(ALOAD, 6);
        create.visitMethodInsn(INVOKESPECIAL, EXPLODE, "<init>", NEW_EXPLODE + "V", false);
        end(create, ARETURN);
        // An old reader always found a particle and a sound; an absent one reads as vanilla's explosion default.
        MethodVisitor particle = method(cw, "explosionParticle", "(" + packet + ")Lnet/minecraft/core/particles/ParticleOptions;");
        particle.visitVarInsn(ALOAD, 0);
        particle.visitMethodInsn(INVOKEVIRTUAL, EXPLODE, "explosionParticle", "()" + OPTIONAL, false);
        particle.visitFieldInsn(GETSTATIC, "net/minecraft/core/particles/ParticleTypes", "EXPLOSION", "Lnet/minecraft/core/particles/SimpleParticleType;");
        particle.visitMethodInsn(INVOKEVIRTUAL, "java/util/Optional", "orElse", "(Ljava/lang/Object;)Ljava/lang/Object;", false);
        particle.visitTypeInsn(CHECKCAST, "net/minecraft/core/particles/ParticleOptions");
        end(particle, ARETURN);
        MethodVisitor soundRead = method(cw, "explosionSound", "(" + packet + ")" + HOLDER);
        soundRead.visitVarInsn(ALOAD, 0);
        soundRead.visitMethodInsn(INVOKEVIRTUAL, EXPLODE, "explosionSound", "()" + OPTIONAL, false);
        soundRead.visitFieldInsn(GETSTATIC, MC + "sounds/SoundEvents", "GENERIC_EXPLODE", HOLDER);
        soundRead.visitMethodInsn(INVOKEVIRTUAL, "java/util/Optional", "orElse", "(Ljava/lang/Object;)Ljava/lang/Object;", false);
        soundRead.visitTypeInsn(CHECKCAST, "net/minecraft/core/Holder");
        end(soundRead, ARETURN);
        MethodVisitor plays = method(cw, "playSound", "(" + packet + ")Z");
        plays.visitVarInsn(ALOAD, 0);
        plays.visitMethodInsn(INVOKEVIRTUAL, EXPLODE, "explosionSound", "()" + OPTIONAL, false);
        plays.visitMethodInsn(INVOKEVIRTUAL, "java/util/Optional", "isPresent", "()Z", false);
        end(plays, IRETURN);
        MethodVisitor knockback = method(cw, "playerKnockback", "(" + packet + ")" + OPTIONAL);
        knockback.visitMethodInsn(INVOKESTATIC, "java/util/Optional", "empty", "()" + OPTIONAL, false);
        end(knockback, ARETURN);
    }

    private static void generateWorld(ClassWriter cw) {
        // Slots: server 0, executor 1, storage 2, data 3, key 4, stem 5, debug 6, seed 7 and 8, spawners 9, ticks time 10.
        MethodVisitor level = method(cw, "newServerLevel", OLD_SERVER_LEVEL + "L" + SERVER_LEVEL + ";");
        level.visitTypeInsn(NEW, SERVER_LEVEL);
        level.visitInsn(DUP);
        for (int slot = 0; slot <= 5; slot++) level.visitVarInsn(ALOAD, slot);
        level.visitVarInsn(ALOAD, 9);
        level.visitVarInsn(ILOAD, 10);
        level.visitMethodInsn(INVOKESPECIAL, SERVER_LEVEL, "<init>", NEW_SERVER_LEVEL + "V", false);
        end(level, ARETURN);
        String pieces = MC + "world/level/levelgen/structure/pieces/PiecesContainer";
        MethodVisitor empty = method(cw, "piecesEmpty", "(L" + pieces + ";)Z");
        // 26.4's builder answers null for no pieces, where 26.3 built an empty container.
        org.objectweb.asm.Label some = new org.objectweb.asm.Label();
        empty.visitVarInsn(ALOAD, 0);
        empty.visitJumpInsn(IFNONNULL, some);
        empty.visitInsn(ICONST_1);
        empty.visitInsn(IRETURN);
        empty.visitLabel(some);
        empty.visitFrame(F_SAME, 0, null, 0, null);
        empty.visitVarInsn(ALOAD, 0);
        empty.visitMethodInsn(INVOKEVIRTUAL, pieces, "pieces", "()Ljava/util/List;", false);
        empty.visitMethodInsn(INVOKEINTERFACE, "java/util/List", "isEmpty", "()Z", true);
        end(empty, IRETURN);
        // An old noise chunk is built as 26.4's base column is: no structure context, the settings' density and aquifers.
        MethodVisitor noise = method(cw, "newNoiseChunk", OLD_NOISE_CHUNK + "L" + NOISE_CHUNK + ";");
        String settings = MC + "world/level/levelgen/NoiseGeneratorSettings";
        noise.visitTypeInsn(NEW, NOISE_CHUNK);
        noise.visitInsn(DUP);
        noise.visitVarInsn(ALOAD, 0);
        noise.visitVarInsn(ALOAD, 5);
        noise.visitFieldInsn(GETSTATIC, "net/minecraft/util/context/ContextMap", "EMPTY", "Lnet/minecraft/util/context/ContextMap;");
        noise.visitVarInsn(ALOAD, 2);
        noise.visitMethodInsn(INVOKEVIRTUAL, settings, "noiseRouter", "()" + LEVELGEN + "NoiseRouter;", false);
        noise.visitMethodInsn(INVOKEVIRTUAL, MC + "world/level/levelgen/NoiseRouter", "finalDensity", "()" + DENSITY, false);
        noise.visitVarInsn(ALOAD, 2);
        noise.visitMethodInsn(INVOKEVIRTUAL, settings, "aquifers", "()" + OPTIONAL, false);
        noise.visitInsn(ACONST_NULL);
        noise.visitMethodInsn(INVOKEVIRTUAL, "java/util/Optional", "orElse", "(Ljava/lang/Object;)Ljava/lang/Object;", false);
        noise.visitTypeInsn(CHECKCAST, MC + "world/level/levelgen/Aquifer$Config");
        noise.visitVarInsn(ALOAD, 3);
        noise.visitMethodInsn(INVOKESPECIAL, NOISE_CHUNK, "<init>", NEW_NOISE_CHUNK + "V", false);
        end(noise, ARETURN);
        generateUpscale(cw);
        MethodVisitor parser = method(cw, "newItemParser", "(Lnet/minecraft/core/HolderLookup$Provider;)Lnet/minecraft/commands/arguments/item/ItemParser;");
        parser.visitTypeInsn(NEW, MC + "commands/arguments/item/ItemParser");
        parser.visitInsn(DUP);
        parser.visitVarInsn(ALOAD, 0);
        parser.visitMethodInsn(INVOKESPECIAL, MC + "commands/arguments/item/ItemParser", "<init>", "(Lnet/minecraft/core/HolderGetter$Provider;)V", false);
        end(parser, ARETURN);
        String slot = MC + "world/inventory/Slot";
        MethodVisitor newSlot = method(cw, "newSlot", "(Lnet/minecraft/world/Container;III)L" + slot + ";");
        newSlot.visitTypeInsn(NEW, slot);
        newSlot.visitInsn(DUP);
        newSlot.visitVarInsn(ALOAD, 0);
        for (int index = 1; index <= 3; index++) newSlot.visitVarInsn(ILOAD, index);
        newSlot.visitFieldInsn(GETSTATIC, slot + "$Section", "CONTAINER", "L" + slot + "$Section;");
        newSlot.visitMethodInsn(INVOKESPECIAL, slot, "<init>", "(Lnet/minecraft/world/Container;IIIL" + slot + "$Section;)V", false);
        end(newSlot, ARETURN);
        // Slots 0 to 6 are head, chest, legs, feet, body, main hand and off hand; the saddle goes between body and main hand.
        MethodVisitor equipment = method(cw, "newEquipmentPredicate", OLD_EQUIPMENT + "L" + EQUIPMENT + ";");
        equipment.visitTypeInsn(NEW, EQUIPMENT);
        equipment.visitInsn(DUP);
        for (int index = 0; index <= 4; index++) equipment.visitVarInsn(ALOAD, index);
        equipment.visitMethodInsn(INVOKESTATIC, "java/util/Optional", "empty", "()" + OPTIONAL, false);
        equipment.visitVarInsn(ALOAD, 5);
        equipment.visitVarInsn(ALOAD, 6);
        equipment.visitMethodInsn(INVOKESPECIAL, EQUIPMENT, "<init>", "(" + OPTIONAL.repeat(8) + ")V", false);
        end(equipment, ARETURN);
        // A bootstrap's old return value was the last entry it made; callers that fill a fresh registry ignore it.
        for (String[] bootstrap : BOOTSTRAPS) {
            String owner = MC + bootstrap[0];
            MethodVisitor fill = method(cw, "bootstrap" + owner.substring(owner.lastIndexOf('/') + 1), "(Lnet/minecraft/core/Registry;)" + bootstrap[1]);
            fill.visitVarInsn(ALOAD, 0);
            fill.visitTypeInsn(CHECKCAST, "net/minecraft/core/WritableRegistry");
            fill.visitMethodInsn(INVOKESTATIC, owner, "bootstrap", "(Lnet/minecraft/core/WritableRegistry;)V", false);
            fill.visitInsn(ACONST_NULL);
            end(fill, ARETURN);
        }
    }

    // An interpolated function is an upscale that interpolates linearly, with the horizontal cell size on x and z.
    private static void generateUpscale(ClassWriter cw) {
        String upscale = "L" + UPSCALE + ";";
        String axis = UPSCALE + "$Axis";
        String mode = UPSCALE + "$Mode";
        MethodVisitor create = method(cw, "interpolated", "(" + DENSITY + "II)" + upscale);
        create.visitTypeInsn(NEW, UPSCALE);
        create.visitInsn(DUP);
        create.visitVarInsn(ALOAD, 0);
        for (int slot : new int[] {1, 2, 1}) {
            create.visitTypeInsn(NEW, axis);
            create.visitInsn(DUP);
            create.visitFieldInsn(GETSTATIC, mode, "INTERPOLATE_LINEAR", "L" + mode + ";");
            create.visitVarInsn(ILOAD, slot);
            create.visitMethodInsn(INVOKESPECIAL, axis, "<init>", "(L" + mode + ";I)V", false);
        }
        create.visitMethodInsn(INVOKESPECIAL, UPSCALE, "<init>", "(" + DENSITY + ("L" + axis + ";").repeat(3) + ")V", false);
        end(create, ARETURN);
        for (String[] size : new String[][] {{"cellSizeXz", "x"}, {"cellSizeY", "y"}}) {
            MethodVisitor read = method(cw, size[0], "(" + upscale + ")I");
            read.visitVarInsn(ALOAD, 0);
            read.visitMethodInsn(INVOKEVIRTUAL, UPSCALE, size[1], "()L" + axis + ";", false);
            read.visitMethodInsn(INVOKEVIRTUAL, axis, "cellSize", "()I", false);
            end(read, IRETURN);
        }
    }

    private static void generatePackets(ClassWriter cw) {
        // A server status gained the server's contact, which an old one never had.
        MethodVisitor status = method(cw, "newServerStatus", OLD_STATUS + "L" + STATUS + ";");
        status.visitTypeInsn(NEW, STATUS);
        status.visitInsn(DUP);
        for (int slot = 0; slot < 4; slot++) status.visitVarInsn(ALOAD, slot);
        status.visitVarInsn(ILOAD, 4);
        status.visitMethodInsn(INVOKESTATIC, "java/util/Optional", "empty", "()" + OPTIONAL, false);
        status.visitMethodInsn(INVOKESPECIAL, STATUS, "<init>", OLD_STATUS.replace("Z)", "Z" + OPTIONAL + ")") + "V", false);
        end(status, ARETURN);
        // A position sync gained the head turn; an old one turned the head with the body.
        MethodVisitor sync = method(cw, "newPositionSync", OLD_POSITION_SYNC + "L" + POSITION_SYNC + ";");
        sync.visitTypeInsn(NEW, POSITION_SYNC);
        sync.visitInsn(DUP);
        sync.visitVarInsn(ILOAD, 0);
        sync.visitVarInsn(ALOAD, 1);
        sync.visitVarInsn(FLOAD, 2);
        sync.visitVarInsn(FLOAD, 3);
        sync.visitVarInsn(FLOAD, 2);
        sync.visitVarInsn(ILOAD, 4);
        sync.visitMethodInsn(INVOKESPECIAL, POSITION_SYNC, "<init>", "(ILnet/minecraft/world/entity/PositionPath;FFFZ)V", false);
        end(sync, ARETURN);
    }

    private static void generateDiscovery(ClassWriter cw) {
        String service = "L" + DISCOVERY + ";";
        for (String desc : new String[] {"(Ljava/net/Proxy;Z)", "(Ljava/net/Proxy;)"}) {
            MethodVisitor mv = method(cw, "discovery", desc + service);
            mv.visitVarInsn(ALOAD, 0);
            if (desc.contains("Z")) mv.visitVarInsn(ILOAD, 1);
            mv.visitMethodInsn(INVOKESTATIC, MC + "SharedConstants", "getCurrentVersion", "()Lnet/minecraft/WorldVersion;", false);
            mv.visitMethodInsn(INVOKEINTERFACE, "net/minecraft/WorldVersion", "id", "()" + STRING, true);
            mv.visitMethodInsn(INVOKESTATIC, DISCOVERY, "create", desc.replace(")", STRING + ")") + service, false);
            end(mv, ARETURN);
        }
    }

    // ANIMAL_KIND_BABY is the baby set's kindSound(), as read from the 26.3 and 26.4 jars.
    private static String[][] babySounds() {
        String[][] animals = {
            {"CAT", "BABY_CAT_SOUND_SET", "world/entity/animal/feline/CatSoundVariant$CatSoundSet",
                "AMBIENT STRAY_AMBIENT HISS HURT DEATH EAT BEG_FOR_FOOD PURR PURREOW"},
            {"CHICKEN", "BABY_CHICKEN_SOUND_SET", "world/entity/animal/chicken/ChickenSoundVariant$ChickenSoundSet", "AMBIENT HURT DEATH STEP"},
            {"PIG", "BABY_PIG_SOUND_SET", "world/entity/animal/pig/PigSoundVariant$PigSoundSet", "AMBIENT HURT DEATH STEP EAT"},
            {"WOLF", "BABY_WOLF_SOUND_SET", "world/entity/animal/wolf/WolfSoundVariant$WolfSoundSet", "AMBIENT DEATH GROWL HURT PANT WHINE STEP"},
        };
        java.util.List<String[]> sounds = new java.util.ArrayList<>();
        for (String[] animal : animals) {
            for (String kind : animal[3].split(" ")) {
                sounds.add(new String[] {animal[0] + "_" + kind + "_BABY", animal[1], MC + animal[2], accessorOf(kind)});
            }
        }
        return sounds.toArray(new String[0][]);
    }

    // STRAY_AMBIENT is strayAmbientSound.
    static String accessorOf(String kind) {
        StringBuilder name = new StringBuilder();
        for (String word : kind.toLowerCase(java.util.Locale.ROOT).split("_")) {
            name.append(name.length() == 0 ? word : Character.toUpperCase(word.charAt(0)) + word.substring(1));
        }
        return name.append("Sound").toString();
    }

    private static MethodVisitor method(ClassWriter cw, String name, String desc) {
        MethodVisitor mv = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, name, desc, null, null);
        mv.visitCode();
        return mv;
    }

    private static void end(MethodVisitor mv, int returnOpcode) {
        mv.visitInsn(returnOpcode);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }
}
