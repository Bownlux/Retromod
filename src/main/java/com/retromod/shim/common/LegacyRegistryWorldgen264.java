/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.RetromodTransformer;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.commons.ClassRemapper;
import org.objectweb.asm.commons.SimpleRemapper;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Set;

/** Registry lookups and worldgen members 26.4 reshaped, for mods and Retromod's own rebuilt classes. */
public final class LegacyRegistryWorldgen264 {

    static final String FIRST_HOST = "26.4";
    static final String VALUE_INPUT = "net/minecraft/world/level/storage/ValueInput";
    static final String LOOKUP_PROVIDER = "Lnet/minecraft/core/HolderLookup$Provider;";
    static final String GETTER_PROVIDER = "Lnet/minecraft/core/HolderGetter$Provider;";
    static final String REGISTRY_ACCESS = "Lnet/minecraft/core/RegistryAccess;";
    // The rebuilt helper that turns 26.4's input registries back into the lookup provider an old caller expects.
    static final String VALUE_INPUT_LOOKUP = "valueInputLookup";
    static final String VALUE_INPUT_LOOKUP_DESC = "(" + GETTER_PROVIDER + ")" + LOOKUP_PROVIDER;
    static final String DENSITY_FUNCTIONS = "net/minecraft/world/level/levelgen/densityfunction/DensityFunctions";
    static final String UPSCALE_DESC = "(Lnet/minecraft/world/level/levelgen/densityfunction/DensityFunction;II)"
            + "Lnet/minecraft/world/level/levelgen/densityfunction/DensityFunction;";
    static final String RANDOM_STATE = "net/minecraft/world/level/levelgen/RandomState";
    static final String RANDOM_STATE_DESC = "(Lnet/minecraft/core/HolderGetter;J"
            + "Lnet/minecraft/world/level/levelgen/NoiseGeneratorSettings;)L" + RANDOM_STATE + ";";
    static final String BIOME_RESOLVER = "net/minecraft/world/level/biome/BiomeResolver";
    static final String NOISE_BIOME_RESOLVER = "net/minecraft/world/level/biome/NoiseBiomeResolver";
    static final String NOISE_RESOLVER_ADAPTER = "noise-biome-resolver-264";
    static final String GENERATION_CONTEXT = "net/minecraft/world/level/levelgen/structure/Structure$GenerationContext";
    static final String CONTEXT_HELPER = RebuiltApiClasses.ROOT + "minecraft/world/level/levelgen/structure/LegacyGenerationContext";
    // The context's full constructor; %R is its registry parameter and the resolver is already the renamed one.
    static final String FULL_CONTEXT_CTOR = "(%RLnet/minecraft/world/level/chunk/ChunkGenerator;"
            + "Lnet/minecraft/world/level/biome/BiomeSource;Lnet/minecraft/world/level/biome/Climate$Sampler;L" + NOISE_BIOME_RESOLVER
            + ";Lnet/minecraft/world/level/levelgen/RandomState;"
            + "Lnet/minecraft/world/level/levelgen/structure/templatesystem/StructureTemplateManager;"
            + "Lnet/minecraft/world/level/levelgen/WorldgenRandom;JLnet/minecraft/world/level/ChunkPos;"
            + "Lnet/minecraft/world/level/LevelHeightAccessor;Ljava/util/function/Predicate;)V";
    static final String LEVEL = "net/minecraft/world/level/Level";
    static final String LEVEL_ARGS = "(Lnet/minecraft/world/level/storage/WritableLevelData;Lnet/minecraft/resources/ResourceKey;"
            + "Lnet/minecraft/core/RegistryAccess;Lnet/minecraft/core/Holder;";
    static final String OLD_LEVEL_CTOR = LEVEL_ARGS + "ZZJI)V";
    // Before 1.21.2 the level also took a profiler supplier.
    static final String PROFILED_LEVEL_CTOR = LEVEL_ARGS + "Ljava/util/function/Supplier;ZZJI)V";
    static final String LEVEL_CTOR = LEVEL_ARGS + "ZI)V";

    // Retromod's own classes written against 26.3's noise resolver, which 26.4 renamed; nothing else is renamed.
    static final Set<String> OLD_RESOLVER_CLASSES = Set.of(
            RebuiltApiClasses.ROOT + "minecraft/world/level/levelgen/LegacyWorldgenMembers263",
            RebuiltApiClasses.ROOT + "minecraft/world/level/biome/LegacyNoiseBiomeResolver",
            RebuiltApiClasses.ROOT + "minecraft/world/level/biome/LegacyBiomeSource");

    // Members whose RegistryAccess parameter 26.4 widened to HolderLookup.Provider, read from the 26.3 and 26.4 jars.
    // RegistryAccess is still a HolderLookup.Provider, so only the descriptor changes. %R is the parameter.
    private static final String[][] WIDENED_TO_LOOKUP = {
        {"net/minecraft/gametest/framework/GameTestServer", "getTestsForSelection", "(%RLjava/lang/String;)Ljava/util/stream/Stream;"},
        {"net/minecraft/util/worldupdate/WorldUpgrader", "<init>",
                "(Lnet/minecraft/world/level/storage/LevelStorageSource$LevelStorageAccess;Lcom/mojang/datafixers/DataFixer;%RZZ)V"},
        {"net/minecraft/world/item/enchantment/EnchantmentHelper", "enchantItem", "(Lnet/minecraft/util/RandomSource;"
                + "Lnet/minecraft/world/item/ItemStack;I%RLjava/util/Optional;)Lnet/minecraft/world/item/ItemStack;"},
        {"net/minecraft/world/level/levelgen/WorldGenSettings", "of", "(Lnet/minecraft/world/level/levelgen/WorldOptions;%R)"
                + "Lnet/minecraft/world/level/levelgen/WorldGenSettings;"},
    };

    private static final SimpleRemapper NOISE_RESOLVER_NAME = new SimpleRemapper(Map.of(BIOME_RESOLVER, NOISE_BIOME_RESOLVER));

    private LegacyRegistryWorldgen264() {}

    /** Registers each repair; the 26.4 shim calls this inside its host-code window. */
    public static void register(RetromodTransformer t) {
        // An input's registries widened to the getter provider. As for TagValueInput, the helper hands the old caller
        // a lookup provider, even from an input made with a provider that cannot list registries, where a cast fails.
        RebuiltApiClasses.registerTree(t, LegacyProviderOverride264Adapter.PROVIDERS);
        t.registerReturnAdapterRedirect(VALUE_INPUT, "lookup", "()" + LOOKUP_PROVIDER, "lookup", "()" + GETTER_PROVIDER,
                LegacyProviderOverride264Adapter.PROVIDERS, VALUE_INPUT_LOOKUP, VALUE_INPUT_LOOKUP_DESC);
        // Cell interpolation became the linear upscale, with the same horizontal and vertical cell sizes.
        t.registerMethodRedirect(DENSITY_FUNCTIONS, "interpolated", UPSCALE_DESC, DENSITY_FUNCTIONS, "linearUpscale", UPSCALE_DESC);
        // A random state made from noise settings alone now takes its height from those settings, under a new name.
        t.registerMethodRedirect(RANDOM_STATE, "create", RANDOM_STATE_DESC, RANDOM_STATE, "createForTesting", RANDOM_STATE_DESC);
        registerNoiseResolver(t);
        registerStructureContext(t);
        // The members that widened to HolderLookup.Provider take the old argument as it is.
        for (String[] member : WIDENED_TO_LOOKUP) {
            t.registerMethodRedirect(member[0], member[1], member[2].replace("%R", REGISTRY_ACCESS),
                    member[0], member[1], member[2].replace("%R", LOOKUP_PROVIDER));
        }
        // 26.4 dropped a level's debug flag and biome zoom seed with its biome manager, so an old subclass passes neither.
        // The 1.21.2 bridge registers only on hosts that still have the 26.3 constructor, so its shape is handled here too.
        t.registerSuperConstructorAdapter(LEVEL, OLD_LEVEL_CTOR, LEVEL_CTOR, mv -> dropDebugAndSeed(mv, false));
        t.registerSuperConstructorAdapter(LEVEL, PROFILED_LEVEL_CTOR, LEVEL_CTOR, mv -> dropDebugAndSeed(mv, true));
    }

    /** 26.4 renamed the noise biome resolver to NoiseBiomeResolver and gave its old name to a new block-level resolver. */
    private static void registerNoiseResolver(RetromodTransformer t) {
        // A mod known to be built before 26.4 means the noise resolver. One of unknown version keeps the name, since a
        // newer mod means the block-level resolver. The noise resolver kept getNoiseBiome and getBiomesWithin.
        t.registerClassRedirect(BIOME_RESOLVER, NOISE_BIOME_RESOLVER);
        t.limitClassRedirectToKnownModsBefore(BIOME_RESOLVER, FIRST_HOST);
        // The class pass renames first, so the context's members are keyed on the renamed descriptors.
        String noise = "L" + NOISE_BIOME_RESOLVER + ";";
        t.registerMethodRedirect(GENERATION_CONTEXT, "biomeResolver", "()" + noise,
                GENERATION_CONTEXT, "noiseBiomeResolver", "()" + noise);
        t.registerMethodRedirect(GENERATION_CONTEXT, "<init>", FULL_CONTEXT_CTOR.replace("%R", REGISTRY_ACCESS),
                GENERATION_CONTEXT, "<init>", FULL_CONTEXT_CTOR.replace("%R", GETTER_PROVIDER));
        // Retromod's own classes written against 26.3's resolver take the new name too.
        t.registerHostCodeAdapter(NOISE_RESOLVER_ADAPTER, LegacyRegistryWorldgen264::renameNoiseResolver);
    }

    /** A structure's context hands out a getter provider now; old mods read it back as a RegistryAccess. */
    private static void registerStructureContext(RetromodTransformer t) {
        // World generation still passes a RegistryAccess, but the place command passes a lookup, so a plain cast back
        // would fail there. The helper answers with the level's registry access in that case.
        RebuiltApiClasses.registerTree(t, CONTEXT_HELPER);
        t.registerMethodRedirect(GENERATION_CONTEXT, "registryAccess", "()" + REGISTRY_ACCESS,
                CONTEXT_HELPER, "registryAccess", "(L" + GENERATION_CONTEXT + ";)" + REGISTRY_ACCESS, true);
    }

    /** Turns {@code [supplier,] clientSide, debug, seed, updates} on the stack into 26.4's {@code clientSide, updates}. */
    static void dropDebugAndSeed(MethodVisitor mv, boolean supplier) {
        // The receiver is still uninitialized, so the two kept values wait in the locals the transformer spills
        // constructor arguments into while the dropped ones are popped.
        int slot = RetromodTransformer.CONSTRUCTOR_ARG_SPILL_SLOT;
        mv.visitVarInsn(Opcodes.ISTORE, slot);
        mv.visitInsn(Opcodes.POP2);
        mv.visitInsn(Opcodes.POP);
        mv.visitVarInsn(Opcodes.ISTORE, slot + 1);
        if (supplier) mv.visitInsn(Opcodes.POP);
        mv.visitVarInsn(Opcodes.ILOAD, slot + 1);
        mv.visitVarInsn(Opcodes.ILOAD, slot);
    }

    /** Renames BiomeResolver to NoiseBiomeResolver in a Retromod class written against 26.3's resolver; others are kept. */
    public static byte[] renameNoiseResolver(byte[] classBytes) {
        if (classBytes == null || !new String(classBytes, StandardCharsets.ISO_8859_1).contains(BIOME_RESOLVER)) {
            return classBytes;
        }
        ClassReader reader = new ClassReader(classBytes);
        // A class written for 26.4 or newer means the block-level resolver that now has the old name.
        if (!writtenForNoiseResolver(reader.getClassName())) return classBytes;
        // Only names change, so the class keeps its own stack map frames.
        ClassWriter writer = new ClassWriter(0);
        reader.accept(new ClassRemapper(writer, NOISE_RESOLVER_NAME), 0);
        return writer.toByteArray();
    }

    /** Whether {@code name}, or the class it is nested in, is one of the classes written against 26.3's resolver. */
    static boolean writtenForNoiseResolver(String name) {
        int nested = name.indexOf('$');
        return OLD_RESOLVER_CLASSES.contains(nested < 0 ? name : name.substring(0, nested));
    }
}
