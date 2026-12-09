/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim;

import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import com.retromod.mixin.MixinBiomeResolverRepair;
import com.retromod.shim.common.LegacyProviderOverride264Adapter;
import com.retromod.shim.common.LegacyRegistryWorldgen264;
import com.retromod.shim.common.LegacyValueIoOverrideAdapter;
import com.retromod.shim.common.RebuiltApiClasses;
import com.retromod.shim.fabric.FabricLegacyRegistrationApiShim;
import com.retromod.shim.forge.LegacyEntityTemplateAdapter;
import com.retromod.shim.forge.LegacyWorldgenBridge;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;
import org.objectweb.asm.tree.VarInsnNode;
import org.objectweb.asm.tree.analysis.Analyzer;
import org.objectweb.asm.tree.analysis.AnalyzerException;
import org.objectweb.asm.tree.analysis.BasicVerifier;

import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** On 26.4 Retromod's own classes and old mods reach the registry and worldgen members 26.4 reshaped; older hosts keep theirs. */
class HostCode264BTest {

    private static final String ROOT = RebuiltApiClasses.ROOT;
    private static final String MEMBERS_263 = ROOT + "minecraft/world/level/levelgen/LegacyWorldgenMembers263";
    private static final String DENSITY = ROOT + "minecraft/world/level/levelgen/LegacyDensityFunctions";
    private static final String WRAPPER = ROOT + "minecraft/world/level/biome/LegacyNoiseBiomeResolver";
    private static final String SOURCE_BASE = ROOT + "minecraft/world/level/biome/LegacyBiomeSource";
    private static final String VALUE_IO = "com/retromod/generated/LegacyValueIoOverrides";
    private static final String OWNER = "com/retromod/generated/LegacyWorldgenOwner";
    private static final String WORLDGEN = "com/retromod/generated/LegacyWorldgen";

    private static final String OLD_RESOLVER = "net/minecraft/world/level/biome/BiomeResolver";
    private static final String NOISE_RESOLVER = "net/minecraft/world/level/biome/NoiseBiomeResolver";
    private static final String SAMPLER = "Lnet/minecraft/world/level/biome/Climate$Sampler;";
    private static final String HOLDER = "Lnet/minecraft/core/Holder;";
    private static final String DF = "Lnet/minecraft/world/level/levelgen/densityfunction/DensityFunction;";
    private static final String LOOKUP_PROVIDER = "net/minecraft/core/HolderLookup$Provider";
    private static final String GETTER_PROVIDER = "net/minecraft/core/HolderGetter$Provider";
    private static final String INFO_LOOKUP = "net/minecraft/resources/RegistryOps$RegistryInfoLookup";
    private static final String VALUE_INPUT = "net/minecraft/world/level/storage/ValueInput";
    private static final String INPUT_REGISTRIES = "(L" + VALUE_INPUT + ";)L" + LOOKUP_PROVIDER + ";";
    private static final String LOOKUP_PROVIDERS = ROOT + "minecraft/core/LegacyLookupProviders";
    private static final String VALUE_INPUT_LOOKUP_CALL = LOOKUP_PROVIDERS + ".valueInputLookup(L" + GETTER_PROVIDER + ";)L"
            + LOOKUP_PROVIDER + ";";
    private static final String CONTEXT = ROOT + "minecraft/core/LegacyRegistryContext";

    private final RetromodTransformer transformer = RetromodTransformer.getInstance();
    private final String previousHost = RetromodVersion.TARGET_MC_VERSION;

    @BeforeEach
    void clear() {
        transformer.clearRedirectsForTesting();
    }

    @AfterEach
    void reset() {
        RetromodVersion.TARGET_MC_VERSION = previousHost;
        transformer.setModSourceVersion(null);
        transformer.clearRedirectsForTesting();
    }

    @Test
    void rebuiltWorldgenClassesCallThe264Members() throws AnalyzerException {
        RetromodVersion.TARGET_MC_VERSION = "26.4";
        for (String root : List.of(MEMBERS_263, DENSITY, WRAPPER, SOURCE_BASE)) RebuiltApiClasses.registerTree(transformer, root);
        transformer.registerAlsoForHostCode(() -> LegacyRegistryWorldgen264.register(transformer));
        Map<String, byte[]> embedded = transformer.getSyntheticClassesForHost();

        List<String> members = calls(embedded.get(MEMBERS_263));
        assertTrue(members.contains("net/minecraft/world/level/levelgen/RandomState.createForTesting("
                + "Lnet/minecraft/core/HolderGetter;JLnet/minecraft/world/level/levelgen/NoiseGeneratorSettings;)"
                + "Lnet/minecraft/world/level/levelgen/RandomState;"), "a random state from settings uses 26.4's factory: " + members);
        String createResolver = "net/minecraft/world/level/biome/BiomeSource.createResolver(" + SAMPLER + ")L" + NOISE_RESOLVER + ";";
        assertTrue(members.contains(createResolver), "the biome search asks for 26.4's noise resolver: " + members);
        assertTrue(members.contains(NOISE_RESOLVER + ".getNoiseBiome(III)" + HOLDER), "noise biomes come from it: " + members);
        assertTrue(calls(embedded.get(DENSITY)).contains(
                "net/minecraft/world/level/levelgen/densityfunction/DensityFunctions.linearUpscale(" + DF + "II)" + DF),
                "cell interpolation is 26.4's linear upscale");

        ClassNode wrapper = node(embedded.get(WRAPPER));
        assertEquals(List.of(NOISE_RESOLVER), wrapper.interfaces, "the biome handler's wrapper is a 26.4 noise resolver");
        assertNotNull(method(wrapper, "<init>", "(L" + ROOT + "minecraft/world/level/biome/LegacyNoiseBiomeHook;" + SAMPLER
                + "L" + NOISE_RESOLVER + ";)V"), "the repaired mixin builds it around the host's noise resolver");
        assertNotNull(method(node(embedded.get(SOURCE_BASE)), "createResolver", "(" + SAMPLER + ")L" + NOISE_RESOLVER + ";"),
                "an old biome source answers the resolver 26.4 asks for");
        for (String name : List.of(MEMBERS_263, WRAPPER, SOURCE_BASE)) {
            assertFalse(mentions(embedded.get(name), OLD_RESOLVER), name + " still names 26.4's block-level BiomeResolver");
            verify(embedded.get(name));
        }
    }

    @Test
    void valueIoHelperTurnsThe264LookupBackIntoTheOldProvider() throws AnalyzerException {
        RetromodVersion.TARGET_MC_VERSION = "26.4";
        LegacyValueIoOverrideAdapter.register(transformer);
        transformer.registerAlsoForHostCode(() -> LegacyRegistryWorldgen264.register(transformer));
        byte[] helper = transformer.getSyntheticClassesForHost().get(VALUE_IO);

        assertEquals(List.of(VALUE_INPUT + ".lookup()L" + GETTER_PROVIDER + ";", VALUE_INPUT_LOOKUP_CALL),
                calls(method(node(helper), "registries", INPUT_REGISTRIES)),
                "the old load method gets a HolderLookup.Provider from the rebuilt helper, not from a cast that can fail");
        assertFalse(hasCast(node(helper), LOOKUP_PROVIDER), "no cast back to HolderLookup.Provider");
        assertTrue(transformer.getSyntheticClasses().containsKey(LOOKUP_PROVIDERS), "the rebuilt helper ships beside it");
        verify(helper);
    }

    @Test
    void valueIoHelperKeepsTheOldLookupBefore264() {
        RetromodVersion.TARGET_MC_VERSION = "26.3";
        LegacyValueIoOverrideAdapter.register(transformer);
        byte[] helper = transformer.getSyntheticClasses().get(VALUE_IO);
        assertEquals(List.of(VALUE_INPUT + ".lookup()L" + LOOKUP_PROVIDER + ";"),
                calls(method(node(helper), "registries", INPUT_REGISTRIES)), "26.3's lookup already returns the lookup provider");
        assertFalse(mentions(helper, GETTER_PROVIDER) || mentions(helper, LOOKUP_PROVIDERS), "nothing of 26.4 reaches a 26.3 helper");
        assertFalse(transformer.getSyntheticClasses().containsKey(LOOKUP_PROVIDERS), "26.3 needs no rebuilt lookup helper");

        transformer.clearRedirectsForTesting();
        RetromodVersion.TARGET_MC_VERSION = "1.21.6";
        LegacyValueIoOverrideAdapter.register(transformer);
        assertArrayEquals(helper, transformer.getSyntheticClasses().get(VALUE_IO), "every host before 26.4 gets the same helper");
    }

    @Test
    void oldValueInputAndTagValueInputLookupsAgreeOn264(@TempDir Path dir) throws Throwable {
        Map<String, byte[]> compiled = compile(dir.resolve("mod"), lookupMod263());
        RetromodVersion.TARGET_MC_VERSION = "26.4";
        LegacyValueIoOverrideAdapter.register(transformer);
        // The two registrations of the 26.4 shim that cover an input's registries.
        transformer.registerAlsoForHostCode(() -> {
            LegacyProviderOverride264Adapter.register(transformer);
            LegacyRegistryWorldgen264.register(transformer);
        });
        transformer.setModSourceVersion("26.3");
        byte[] mod = transformer.transformClass(compiled.get("mod/SavedRegistries"), "mod/SavedRegistries");
        assertEquals(List.of(VALUE_INPUT + ".lookup()L" + GETTER_PROVIDER + ";", VALUE_INPUT_LOOKUP_CALL),
                calls(method(node(mod), "of")), "an old ValueInput.lookup() call goes through the rebuilt helper as TagValueInput's does");
        assertFalse(hasCast(node(mod), LOOKUP_PROVIDER), "no cast back to HolderLookup.Provider");
        verify(mod);

        Run run = new Run(compile(dir.resolve("host"), lookupHost264()), Map.of("mod/SavedRegistries", mod),
                transformer.getSyntheticClassesForHost());
        // Looked up by its exact type, as listing the helper's methods would load every game type they name.
        MethodHandle helper = MethodHandles.publicLookup().findStatic(run.loadClass(VALUE_IO.replace('/', '.')), "registries",
                MethodType.methodType(run.loadClass(LOOKUP_PROVIDER.replace('/', '.')), run.loadClass(VALUE_INPUT.replace('/', '.'))));
        Object full = run.field("host/Registries", "FULL");
        Object fromFull = run.call("host/Registries", "input", full);
        Object fromGetter = run.call("host/Registries", "input", run.call("host/Registries", "getterOnly"));
        assertEquals(List.of(full, full, full), lookups(run, helper, fromFull), "an input made from full registries hands them back");
        // A getter provider cannot list registries, so every path answers with those of the save running on the thread.
        Object previous = run.call(CONTEXT, "enter", full);
        try {
            assertEquals(List.of(full, full, full), lookups(run, helper, fromGetter),
                    "an input made from a getter provider gives the old caller the save's registries, not a ClassCastException");
        } finally {
            run.call(CONTEXT, "exit", previous);
        }
    }

    @Test
    void anOldValueInputMethodReferenceNamesThe264LookupOn264(@TempDir Path dir) throws Exception {
        Map<String, byte[]> compiled = compile(dir.resolve("mod"), lookupMod263());
        RetromodVersion.TARGET_MC_VERSION = "26.4";
        transformer.registerAlsoForHostCode(() -> {
            LegacyProviderOverride264Adapter.register(transformer);
            LegacyRegistryWorldgen264.register(transformer);
        });
        transformer.setModSourceVersion("26.3");
        byte[] mod = transformer.transformClass(compiled.get("mod/SavedRegistries"), "mod/SavedRegistries");
        org.objectweb.asm.Handle reference = null;
        for (org.objectweb.asm.tree.AbstractInsnNode insn : method(node(mod), "reader").instructions) {
            if (insn instanceof org.objectweb.asm.tree.InvokeDynamicInsnNode indy) reference = (org.objectweb.asm.Handle) indy.bsmArgs[1];
        }
        assertEquals(VALUE_INPUT + ".lookup()L" + GETTER_PROVIDER + ";",
                reference.getOwner() + "." + reference.getName() + reference.getDesc(),
                "the metafactory casts the 26.4 member's wider result back, so the reference still links");
        verify(mod);
    }

    @Test
    void anOldValueInputLookupIsLeftAloneOn263(@TempDir Path dir) throws Exception {
        Map<String, byte[]> compiled = compile(dir.resolve("mod"), lookupMod263());
        RetromodVersion.TARGET_MC_VERSION = "26.3";
        // A 26.3 host registers no 26.4 shim, only the save bridge that reaches 26.3.
        LegacyValueIoOverrideAdapter.register(transformer);
        transformer.setModSourceVersion("1.21.6");
        byte[] mod = transformer.transformClass(compiled.get("mod/SavedRegistries"), "mod/SavedRegistries");
        assertEquals(List.of(VALUE_INPUT + ".lookup()L" + LOOKUP_PROVIDER + ";"), calls(method(node(mod), "of")));
        assertFalse(mentions(mod, LOOKUP_PROVIDERS), "26.3 runs the call as written");
    }

    @Test
    void worldgenOwnerIsAGetterProviderOn264() throws AnalyzerException {
        RetromodVersion.TARGET_MC_VERSION = "26.3";
        LegacyWorldgenBridge.register(transformer);
        assertTrue(node(transformer.getSyntheticClasses().get(OWNER)).interfaces.contains(INFO_LOOKUP));
        assertTrue(calls(transformer.getSyntheticClasses().get(WORLDGEN)).contains(createOps(INFO_LOOKUP)));

        transformer.clearRedirectsForTesting();
        RetromodVersion.TARGET_MC_VERSION = "26.4";
        LegacyWorldgenBridge.register(transformer);
        ClassNode owner = node(transformer.getSyntheticClasses().get(OWNER));
        assertTrue(owner.interfaces.contains(GETTER_PROVIDER) && !owner.interfaces.contains(INFO_LOOKUP),
                "interfaces: " + owner.interfaces);
        // Both interfaces bring getOrThrow defaults, so the owner names the getter's itself.
        assertNotNull(method(owner, "getOrThrow", "(Lnet/minecraft/resources/ResourceKey;)Lnet/minecraft/core/Holder$Reference;"));
        assertNotNull(method(owner, "getOrThrow", "(Lnet/minecraft/tags/TagKey;)Lnet/minecraft/core/HolderSet$Named;"));
        assertTrue(calls(transformer.getSyntheticClasses().get(WORLDGEN)).contains(createOps(GETTER_PROVIDER)));
        verify(transformer.getSyntheticClasses().get(OWNER));
    }

    @Test
    void resourceConditionsTestWithTheGetterProviderOn264() {
        String tags = "net/fabricmc/fabric/impl/resource/conditions/ResourceConditionsImpl.tagsPopulated(L%s;"
                + "Lnet/minecraft/resources/Identifier;Ljava/util/List;)Z";
        RetromodVersion.TARGET_MC_VERSION = "26.3";
        assertNotNull(method(node(FabricLegacyRegistrationApiShim.generateLegacyCondition()), "test", "(L" + INFO_LOOKUP + ";)Z"));
        assertTrue(calls(FabricLegacyRegistrationApiShim.generateConditionLookups()).contains(String.format(tags, INFO_LOOKUP)));

        RetromodVersion.TARGET_MC_VERSION = "26.4";
        assertNotNull(method(node(FabricLegacyRegistrationApiShim.generateLegacyCondition()), "test", "(L" + GETTER_PROVIDER + ";)Z"),
                "the condition implements Fabric API 26.4's test(HolderGetter.Provider)");
        assertTrue(calls(FabricLegacyRegistrationApiShim.generateConditionLookups()).contains(String.format(tags, GETTER_PROVIDER)));
    }

    @Test
    void parsedCommandRunsThroughA264ParseResult() throws AnalyzerException {
        String helper = LegacyEntityTemplateAdapter.COMMANDS_HELPER;
        RetromodVersion.TARGET_MC_VERSION = "26.3";
        LegacyEntityTemplateAdapter.registerCommandResults(transformer);
        assertTrue(calls(transformer.getSyntheticClasses().get(helper)).contains(
                "net/minecraft/commands/Commands.performCommand(Lcom/mojang/brigadier/ParseResults;Ljava/lang/String;)V"));

        transformer.clearRedirectsForTesting();
        RetromodVersion.TARGET_MC_VERSION = "26.4";
        LegacyEntityTemplateAdapter.registerCommandResults(transformer);
        byte[] bytes = transformer.getSyntheticClasses().get(helper);
        assertTrue(calls(bytes).contains(
                "net/minecraft/commands/ParseBox$Result.<init>(Ljava/lang/String;Lcom/mojang/brigadier/ParseResults;)V"),
                "the old parse is kept as 26.4's parse result");
        assertTrue(calls(bytes).contains("net/minecraft/commands/Commands.performCommand(Lnet/minecraft/commands/CommandSourceStack;"
                + "Lnet/minecraft/commands/ParseBox$Result;Ljava/lang/String;)V"), "and run by 26.4's static performCommand");
        verify(bytes);
    }

    @Test
    void biomeHandlerWrapsTheNoiseResolverOn264() throws Exception {
        RetromodVersion.TARGET_MC_VERSION = "26.4";
        ClassNode mixin = terraBlenderMixin();
        assertTrue(repair(mixin));

        MethodNode wrap = method(mixin, "retromod$wrapResolver",
                "(" + SAMPLER + "Lorg/spongepowered/asm/mixin/injection/callback/CallbackInfoReturnable;)V");
        assertNotNull(wrap);
        assertEquals(List.of("createResolver(" + SAMPLER + ")L" + NOISE_RESOLVER + ";"), wrap.visibleAnnotations.get(0).values.get(1),
                "the wrapper injects at 26.4's createResolver");
        assertTrue(calls(wrap).contains(WRAPPER + ".<init>(L" + ROOT + "minecraft/world/level/biome/LegacyNoiseBiomeHook;" + SAMPLER
                + "L" + NOISE_RESOLVER + ";)V"), "and builds the renamed wrapper");
    }

    @Test
    void classesWithoutTheOldResolverAreLeftAsTheyAre() {
        RebuiltApiClasses.registerTree(transformer, DENSITY);
        byte[] density = transformer.getSyntheticClasses().get(DENSITY);
        assertSame(density, LegacyRegistryWorldgen264.renameNoiseResolver(density), "nothing to rename, so the bytes are kept");
    }

    @Test
    void a263StructureModResolvesBiomesAndRegistriesOn264(@TempDir Path dir) throws Throwable {
        Map<String, byte[]> mod = translate("26.3", compile(dir.resolve("mod"), biomeMod263()));
        MethodNode override = method(node(mod.get("mod/InjectorBiomeSource")), "createResolver");
        assertEquals("(" + SAMPLER + ")L" + NOISE_RESOLVER + ";", override.desc, "the override answers 26.4's abstract createResolver");
        assertFalse(mentions(mod.get("mod/InjectorBiomeSource"), OLD_RESOLVER), "the 26.3 mod means the noise resolver throughout");

        Run run = new Run(compile(dir.resolve("host"), biomeHost264()), mod, transformer.getSyntheticClassesForHost());
        Object source = run.newInstance("mod/InjectorBiomeSource", run.call("host/World", "plains"));
        Object resolver = run.loadClass("net.minecraft.world.level.biome.BiomeSource").getMethod("createResolver",
                run.loadClass("net.minecraft.world.level.biome.Climate$Sampler")).invoke(source, (Object) null);
        assertEquals("plains@1,2,3", String.valueOf(run.invoke(resolver, "getNoiseBiome", 1, 2, 3)),
                "the game reaches the mod's resolver through 26.4's createResolver");
        Object generating = run.call("host/World", "generating", resolver);
        assertEquals("plains@4,5,6", String.valueOf(run.call("mod/InjectorBiomeSource", "biomeAt", generating, 4, 5, 6)),
                "the context's resolver is 26.4's noiseBiomeResolver()");

        Object registries = run.field("host/World", "REGISTRIES");
        assertSame(registries, run.call("mod/InjectorBiomeSource", "registries", generating),
                "world generation passes the registry access");
        assertSame(registries, run.call("mod/InjectorBiomeSource", "registries", run.call("host/World", "placing")),
                "the place command's lookup falls back to the registry access of the level it places into");
        IllegalStateException neither = assertThrows(IllegalStateException.class,
                () -> run.call("mod/InjectorBiomeSource", "registries", run.call("host/World", "lookupOnly")));
        assertTrue(neither.getMessage().contains("26.3 or older"), neither.getMessage());
    }

    @Test
    void aModOfUnknownVersionKeepsBiomeResolver(@TempDir Path dir) throws Exception {
        Map<String, byte[]> mod = translate(null, compile(dir.resolve("mod"), biomeMod263()));
        MethodNode override = method(node(mod.get("mod/InjectorBiomeSource")), "createResolver");
        assertEquals("(" + SAMPLER + ")L" + OLD_RESOLVER + ";", override.desc,
                "a mod that declares no version may be written for 26.4's block-level BiomeResolver, so it keeps the name");
    }

    @Test
    void onlyRetromodClassesWrittenFor263AreRenamed() {
        RetromodVersion.TARGET_MC_VERSION = "26.4";
        String probe = ROOT + "minecraft/world/level/biome/LegacyBlockBiomeProbe";
        transformer.registerSyntheticClass(probe, resolverUser(probe));
        RebuiltApiClasses.registerTree(transformer, SOURCE_BASE);
        transformer.registerAlsoForHostCode(() -> LegacyRegistryWorldgen264.register(transformer));
        Map<String, byte[]> embedded = transformer.getSyntheticClassesForHost();

        assertTrue(mentions(embedded.get(probe), OLD_RESOLVER), "a class outside the 26.3 set keeps 26.4's block-level resolver");
        assertFalse(mentions(embedded.get(SOURCE_BASE), OLD_RESOLVER), "the 26.3 biome source base takes the noise resolver's name");
        byte[] nested = resolverUser(SOURCE_BASE + "$Cache");
        assertFalse(mentions(LegacyRegistryWorldgen264.renameNoiseResolver(nested), OLD_RESOLVER), "its nested classes do too");
    }

    @Test
    void oldLevelSubclassesPass264sArguments(@TempDir Path dir) throws Throwable {
        Map<String, byte[]> host = compile(dir.resolve("host"), level264());
        Map<String, byte[]> mod263 = translate("26.3", compile(dir.resolve("mod263"), level263()));
        Map<String, byte[]> mod1211 = translate("1.21.1", compile(dir.resolve("mod1211"), level1211()));

        for (Map<String, byte[]> mod : List.of(mod263, mod1211)) {
            Run run = new Run(host, mod, Map.of());
            Object level = run.newInstance("mod/SchematicLevel", true, 7);
            assertEquals(true, run.read(level, "clientSide"), "the client flag survives");
            assertEquals(7, run.read(level, "updates"), "the update limit survives, after the dropped debug flag and seed");
        }
    }

    /** The {@code mod/} classes of {@code compiled}, translated for 26.4 as a mod declaring {@code modVersion}. */
    private Map<String, byte[]> translate(String modVersion, Map<String, byte[]> compiled) {
        RetromodVersion.TARGET_MC_VERSION = "26.4";
        transformer.clearRedirectsForTesting();
        transformer.registerAlsoForHostCode(() -> LegacyRegistryWorldgen264.register(transformer));
        transformer.setModSourceVersion(modVersion);
        Map<String, byte[]> translated = new HashMap<>();
        compiled.forEach((name, bytes) -> {
            if (name.startsWith("mod/")) translated.put(name, transformer.transformClass(bytes, name));
        });
        return translated;
    }

    // A 26.3 structure mod: its own biome source, a biome read through the structure context, and the context's registries.
    private static Map<String, String> biomeMod263() {
        Map<String, String> s = new HashMap<>();
        s.put("net/minecraft/core/Holder.java", "package net.minecraft.core; public interface Holder<T> {}");
        s.put("net/minecraft/core/RegistryAccess.java", "package net.minecraft.core; public interface RegistryAccess {}");
        s.put("net/minecraft/world/level/biome/BiomeResolver.java", """
                package net.minecraft.world.level.biome;
                public interface BiomeResolver { net.minecraft.core.Holder<?> getNoiseBiome(int x, int y, int z); }""");
        s.put("net/minecraft/world/level/biome/Climate.java", """
                package net.minecraft.world.level.biome;
                public final class Climate { public interface Sampler {} }""");
        s.put("net/minecraft/world/level/biome/BiomeSource.java", """
                package net.minecraft.world.level.biome;
                public abstract class BiomeSource { public abstract BiomeResolver createResolver(Climate.Sampler sampler); }""");
        s.put("net/minecraft/world/level/levelgen/structure/Structure.java", """
                package net.minecraft.world.level.levelgen.structure;
                import net.minecraft.core.RegistryAccess;
                import net.minecraft.world.level.biome.BiomeResolver;
                public abstract class Structure {
                    public record GenerationContext(RegistryAccess registryAccess, BiomeResolver biomeResolver) {}
                }""");
        s.put("mod/InjectorBiomeSource.java", """
                package mod;
                import net.minecraft.core.Holder;
                import net.minecraft.core.RegistryAccess;
                import net.minecraft.world.level.biome.BiomeResolver;
                import net.minecraft.world.level.biome.BiomeSource;
                import net.minecraft.world.level.biome.Climate;
                import net.minecraft.world.level.levelgen.structure.Structure;
                public class InjectorBiomeSource extends BiomeSource {
                    private final BiomeSource inner;
                    public InjectorBiomeSource(BiomeSource inner) { this.inner = inner; }
                    @Override
                    public BiomeResolver createResolver(Climate.Sampler sampler) {
                        BiomeResolver resolver = inner.createResolver(sampler);
                        return (x, y, z) -> resolver.getNoiseBiome(x, y, z);
                    }
                    public static Holder<?> biomeAt(Structure.GenerationContext context, int x, int y, int z) {
                        return context.biomeResolver().getNoiseBiome(x, y, z);
                    }
                    public static RegistryAccess registries(Structure.GenerationContext context) {
                        return context.registryAccess();
                    }
                }""");
        return s;
    }

    // 26.4: the noise resolver has its new name, BiomeResolver is the block-level one, and the context holds a getter provider.
    private static Map<String, String> biomeHost264() {
        Map<String, String> s = new HashMap<>();
        s.put("net/minecraft/core/Holder.java", "package net.minecraft.core; public interface Holder<T> {}");
        s.put("net/minecraft/core/HolderGetter.java", """
                package net.minecraft.core;
                public interface HolderGetter { interface Provider {} }""");
        s.put("net/minecraft/core/HolderLookup.java", """
                package net.minecraft.core;
                public interface HolderLookup { interface Provider extends HolderGetter.Provider {} }""");
        s.put("net/minecraft/core/RegistryAccess.java", """
                package net.minecraft.core;
                public interface RegistryAccess extends HolderLookup.Provider {}""");
        s.put("net/minecraft/world/level/biome/NoiseBiomeResolver.java", """
                package net.minecraft.world.level.biome;
                public interface NoiseBiomeResolver { net.minecraft.core.Holder<?> getNoiseBiome(int x, int y, int z); }""");
        s.put("net/minecraft/world/level/biome/BiomeResolver.java", """
                package net.minecraft.world.level.biome;
                public interface BiomeResolver { net.minecraft.core.Holder<?> getBiome(int x, int y, int z); }""");
        s.put("net/minecraft/world/level/biome/Climate.java", """
                package net.minecraft.world.level.biome;
                public final class Climate { public interface Sampler {} }""");
        s.put("net/minecraft/world/level/biome/BiomeSource.java", """
                package net.minecraft.world.level.biome;
                public abstract class BiomeSource {
                    public abstract NoiseBiomeResolver createResolver(Climate.Sampler sampler);
                }""");
        s.put("net/minecraft/world/level/LevelHeightAccessor.java", """
                package net.minecraft.world.level;
                public interface LevelHeightAccessor {}""");
        s.put("net/minecraft/world/level/Level.java", """
                package net.minecraft.world.level;
                import net.minecraft.core.RegistryAccess;
                public class Level implements LevelHeightAccessor {
                    private final RegistryAccess registries;
                    public Level(RegistryAccess registries) { this.registries = registries; }
                    public RegistryAccess registryAccess() { return registries; }
                }""");
        s.put("net/minecraft/world/level/levelgen/structure/Structure.java", """
                package net.minecraft.world.level.levelgen.structure;
                import net.minecraft.core.HolderGetter;
                import net.minecraft.world.level.LevelHeightAccessor;
                import net.minecraft.world.level.biome.NoiseBiomeResolver;
                public abstract class Structure {
                    public record GenerationContext(HolderGetter.Provider registryAccess, NoiseBiomeResolver noiseBiomeResolver,
                            LevelHeightAccessor heightAccessor) {}
                }""");
        s.put("host/World.java", """
                package host;
                import net.minecraft.core.Holder;
                import net.minecraft.core.HolderLookup;
                import net.minecraft.core.RegistryAccess;
                import net.minecraft.world.level.Level;
                import net.minecraft.world.level.LevelHeightAccessor;
                import net.minecraft.world.level.biome.BiomeSource;
                import net.minecraft.world.level.biome.Climate;
                import net.minecraft.world.level.biome.NoiseBiomeResolver;
                import net.minecraft.world.level.levelgen.structure.Structure;
                public final class World {
                    public static final RegistryAccess REGISTRIES = new RegistryAccess() {};
                    record Biome(String name) implements Holder<Object> { public String toString() { return name; } }
                    public static BiomeSource plains() {
                        return new BiomeSource() {
                            public NoiseBiomeResolver createResolver(Climate.Sampler sampler) {
                                return (x, y, z) -> new Biome("plains@" + x + "," + y + "," + z);
                            }
                        };
                    }
                    // World generation passes the level's registry access and a chunk's height.
                    public static Structure.GenerationContext generating(NoiseBiomeResolver biomes) {
                        return new Structure.GenerationContext(REGISTRIES, biomes, new LevelHeightAccessor() {});
                    }
                    // The place command passes the reloadable lookup and the level it places into.
                    public static Structure.GenerationContext placing() {
                        return new Structure.GenerationContext(new HolderLookup.Provider() {}, null, new Level(REGISTRIES));
                    }
                    public static Structure.GenerationContext lookupOnly() {
                        return new Structure.GenerationContext(new HolderLookup.Provider() {}, null, new LevelHeightAccessor() {});
                    }
                }""");
        return s;
    }

    // Level's stand-in and the types its constructor takes; every version starts with the data, dimension, registries and type.
    private static Map<String, String> levelTypes(String levelArgs, String body) {
        Map<String, String> s = new HashMap<>();
        s.put("net/minecraft/core/Holder.java", "package net.minecraft.core; public interface Holder<T> {}");
        s.put("net/minecraft/core/RegistryAccess.java", "package net.minecraft.core; public interface RegistryAccess {}");
        s.put("net/minecraft/resources/ResourceKey.java", "package net.minecraft.resources; public final class ResourceKey<T> {}");
        s.put("net/minecraft/world/level/storage/WritableLevelData.java",
                "package net.minecraft.world.level.storage; public interface WritableLevelData {}");
        s.put("net/minecraft/world/level/Level.java", """
                package net.minecraft.world.level;
                import net.minecraft.core.Holder;
                import net.minecraft.core.RegistryAccess;
                import net.minecraft.resources.ResourceKey;
                import net.minecraft.world.level.storage.WritableLevelData;
                public abstract class Level {
                    public boolean clientSide;
                    public int updates;
                    protected Level(WritableLevelData data, ResourceKey<Level> dimension, RegistryAccess registries, Holder<?> type,
                            %s) { %s }
                }""".formatted(levelArgs, body));
        return s;
    }

    private static Map<String, String> level264() {
        return levelTypes("boolean clientSide, int updates", "this.clientSide = clientSide; this.updates = updates;");
    }

    // A schematic level built for 26.3, which still passed the debug flag and the biome zoom seed.
    private static Map<String, String> level263() {
        Map<String, String> s = levelTypes("boolean clientSide, boolean debug, long seed, int updates", "");
        s.put("mod/SchematicLevel.java", """
                package mod;
                public class SchematicLevel extends net.minecraft.world.level.Level {
                    public SchematicLevel(boolean clientSide, int updates) {
                        super(null, null, null, null, clientSide, true, 12345L, updates);
                    }
                }""");
        return s;
    }

    // The same level built for 1.21.1, which passed a profiler supplier first.
    private static Map<String, String> level1211() {
        Map<String, String> s = levelTypes("java.util.function.Supplier<?> profiler, boolean clientSide, boolean debug, long seed, "
                + "int updates", "");
        s.put("mod/SchematicLevel.java", """
                package mod;
                public class SchematicLevel extends net.minecraft.world.level.Level {
                    public SchematicLevel(boolean clientSide, int updates) {
                        super(null, null, null, null, () -> null, clientSide, true, 12345L, updates);
                    }
                }""");
        return s;
    }

    // The providers 26.3 and 26.4 share: a lookup provider is a getter provider that can also list its registries.
    private static Map<String, String> providers() {
        Map<String, String> s = new HashMap<>();
        s.put("net/minecraft/core/HolderGetter.java", "package net.minecraft.core; public interface HolderGetter<T> { interface Provider {} }");
        s.put("net/minecraft/core/HolderLookup.java", """
                package net.minecraft.core;
                public interface HolderLookup<T> extends HolderGetter<T> { interface Provider extends HolderGetter.Provider {} }""");
        return s;
    }

    // A 26.3 mod that reads a loaded value's registries through ValueInput and through TagValueInput.
    private static Map<String, String> lookupMod263() {
        Map<String, String> s = providers();
        s.put("net/minecraft/world/level/storage/ValueInput.java", """
                package net.minecraft.world.level.storage;
                public interface ValueInput { net.minecraft.core.HolderLookup.Provider lookup(); }""");
        s.put("net/minecraft/world/level/storage/TagValueInput.java", """
                package net.minecraft.world.level.storage;
                public class TagValueInput implements ValueInput { public net.minecraft.core.HolderLookup.Provider lookup() { return null; } }""");
        s.put("mod/SavedRegistries.java", """
                package mod;
                import net.minecraft.core.HolderLookup;
                import net.minecraft.world.level.storage.TagValueInput;
                import net.minecraft.world.level.storage.ValueInput;
                public final class SavedRegistries {
                    public static HolderLookup.Provider of(ValueInput input) { return input.lookup(); }
                    public static HolderLookup.Provider ofTag(TagValueInput input) { return input.lookup(); }
                    public static java.util.function.Function<ValueInput, HolderLookup.Provider> reader() { return ValueInput::lookup; }
                }""");
        return s;
    }

    // 26.4's input, whose lookup() returns the getter provider it was made with, and one provider of each kind.
    private static Map<String, String> lookupHost264() {
        Map<String, String> s = providers();
        s.put("net/minecraft/world/level/storage/ValueInput.java", """
                package net.minecraft.world.level.storage;
                public interface ValueInput { net.minecraft.core.HolderGetter.Provider lookup(); }""");
        s.put("net/minecraft/world/level/storage/TagValueInput.java", """
                package net.minecraft.world.level.storage;
                import net.minecraft.core.HolderGetter;
                public final class TagValueInput implements ValueInput {
                    private final HolderGetter.Provider registries;
                    public TagValueInput(HolderGetter.Provider registries) { this.registries = registries; }
                    public HolderGetter.Provider lookup() { return registries; }
                }""");
        // Loading the save helper checks that the output it passes is one.
        s.put("net/minecraft/world/level/storage/ValueOutput.java", "package net.minecraft.world.level.storage; public interface ValueOutput {}");
        s.put("host/Registries.java", """
                package host;
                import net.minecraft.core.HolderGetter;
                import net.minecraft.core.HolderLookup;
                import net.minecraft.world.level.storage.TagValueInput;
                public final class Registries {
                    public static final HolderLookup.Provider FULL = new HolderLookup.Provider() {};
                    public static HolderGetter.Provider getterOnly() { return new HolderGetter.Provider() {}; }
                    public static TagValueInput input(HolderGetter.Provider registries) { return new TagValueInput(registries); }
                }""");
        return s;
    }

    /** What the mod's ValueInput call, its TagValueInput call and the generated save helper each read from {@code input}. */
    private static List<Object> lookups(Run run, MethodHandle helper, Object input) throws Throwable {
        return List.of(run.call("mod/SavedRegistries", "of", input), run.call("mod/SavedRegistries", "ofTag", input),
                helper.invoke(input));
    }

    /** A class with a {@code BiomeResolver} field, named {@code name}. */
    private static byte[] resolverUser(String name) {
        ClassWriter writer = new ClassWriter(0);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_SUPER, name, null, "java/lang/Object", null);
        writer.visitField(Opcodes.ACC_PUBLIC, "resolver", "L" + OLD_RESOLVER + ";", null, null).visitEnd();
        writer.visitEnd();
        return writer.toByteArray();
    }

    /** Compiles sources keyed by file path, such as {@code mod/Calls.java}, into classes keyed by internal name. */
    private static Map<String, byte[]> compile(Path dir, Map<String, String> sources) throws Exception {
        Path src = dir.resolve("src");
        Path out = dir.resolve("out");
        List<String> args = new ArrayList<>(List.of("-d", out.toString(), "--release", "17", "-nowarn"));
        for (Map.Entry<String, String> source : sources.entrySet()) {
            Path file = src.resolve(source.getKey());
            Files.createDirectories(file.getParent());
            Files.writeString(file, source.getValue());
            args.add(file.toString());
        }
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        assertNotNull(compiler, "the tests need a JDK to compile the stand-ins");
        assertEquals(0, compiler.run(null, null, null, args.toArray(new String[0])), "the stand-ins must compile");
        Map<String, byte[]> classes = new HashMap<>();
        try (var files = Files.walk(out)) {
            for (Path file : (Iterable<Path>) files.filter(p -> p.toString().endsWith(".class"))::iterator) {
                String name = out.relativize(file).toString().replace(java.io.File.separatorChar, '/');
                classes.put(name.substring(0, name.length() - ".class".length()), Files.readAllBytes(file));
            }
        }
        return classes;
    }

    /** One loader over host stand-ins, a translated mod and Retromod's helpers, which wins over the test's own classes. */
    private static final class Run extends ClassLoader {
        private final Map<String, byte[]> classes = new HashMap<>();

        Run(Map<String, byte[]> host, Map<String, byte[]> mod, Map<String, byte[]> helpers) {
            super(HostCode264BTest.class.getClassLoader());
            for (Map<String, byte[]> part : List.of(helpers, host, mod)) {
                part.forEach((name, bytes) -> classes.put(name.replace('/', '.'), bytes));
            }
        }

        @Override
        protected synchronized Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
            Class<?> loaded = findLoadedClass(name);
            if (loaded != null) return loaded;
            byte[] bytes = classes.get(name);
            return bytes == null ? super.loadClass(name, resolve) : defineClass(name, bytes, 0, bytes.length);
        }

        Object call(String owner, String name, Object... args) throws Throwable {
            for (Method method : loadClass(owner.replace('/', '.')).getMethods()) {
                if (method.getName().equals(name) && method.getParameterCount() == args.length) return run(method, null, args);
            }
            throw new AssertionError("no method " + owner + "." + name);
        }

        /** Calls an interface method of {@code target}, as the game would through the interface. */
        Object invoke(Object target, String name, Object... args) throws Throwable {
            for (Class<?> type : target.getClass().getInterfaces()) {
                for (Method method : type.getMethods()) {
                    if (method.getName().equals(name) && method.getParameterCount() == args.length) return run(method, target, args);
                }
            }
            throw new AssertionError(target.getClass() + " has no interface method " + name);
        }

        Object newInstance(String owner, Object... args) throws Throwable {
            for (var constructor : loadClass(owner.replace('/', '.')).getConstructors()) {
                if (constructor.getParameterCount() != args.length) continue;
                try {
                    return constructor.newInstance(args);
                } catch (InvocationTargetException e) {
                    throw e.getCause();
                }
            }
            throw new AssertionError("no constructor of " + owner + " takes " + args.length + " arguments");
        }

        Object field(String owner, String name) throws Exception {
            return loadClass(owner.replace('/', '.')).getField(name).get(null);
        }

        Object read(Object target, String name) throws Exception {
            return target.getClass().getField(name).get(target);
        }

        private static Object run(Method method, Object target, Object[] args) throws Throwable {
            try {
                return method.invoke(target, args);
            } catch (InvocationTargetException e) {
                throw e.getCause();
            }
        }
    }

    private static String createOps(String lookup) {
        return "net/minecraft/resources/RegistryOps.create(Lcom/mojang/serialization/DynamicOps;L" + lookup
                + ";)Lnet/minecraft/resources/RegistryOps;";
    }

    /** TerraBlender's head handler on the per-position biome lookup 26.3 removed. */
    private static ClassNode terraBlenderMixin() {
        ClassNode mixin = new ClassNode();
        mixin.version = Opcodes.V17;
        mixin.access = Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT;
        mixin.name = "terrablender/mixin/MixinMultiNoiseBiomeSource";
        mixin.superName = "java/lang/Object";
        AnnotationNode target = new AnnotationNode("Lorg/spongepowered/asm/mixin/Mixin;");
        target.values = new ArrayList<>(List.of("value",
                new ArrayList<>(List.of(Type.getObjectType("net/minecraft/world/level/biome/MultiNoiseBiomeSource")))));
        mixin.invisibleAnnotations = new ArrayList<>(List.of(target));
        String callback = "org/spongepowered/asm/mixin/injection/callback/CallbackInfoReturnable";
        MethodNode handler = new MethodNode(Opcodes.ACC_PUBLIC, "getNoiseBiome", "(III" + SAMPLER + "L" + callback + ";)V",
                null, null);
        AnnotationNode at = new AnnotationNode("Lorg/spongepowered/asm/mixin/injection/At;");
        at.values = new ArrayList<>(List.of("value", "HEAD"));
        AnnotationNode inject = new AnnotationNode("Lorg/spongepowered/asm/mixin/injection/Inject;");
        inject.values = new ArrayList<>(List.of("method", new ArrayList<>(List.of("getNoiseBiome")), "at",
                new ArrayList<>(List.of(at)), "cancellable", true));
        handler.visibleAnnotations = new ArrayList<>(List.of(inject));
        handler.instructions.add(new VarInsnNode(Opcodes.ALOAD, 5));
        handler.instructions.add(new InsnNode(Opcodes.ACONST_NULL));
        handler.instructions.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, callback, "setReturnValue",
                "(Ljava/lang/Object;)V", false));
        handler.instructions.add(new InsnNode(Opcodes.RETURN));
        mixin.methods.add(handler);
        return mixin;
    }

    /** The repair's entry point belongs to the mixin pass's package, so the test calls it reflectively. */
    private static boolean repair(ClassNode mixin) throws Exception {
        Method apply = MixinBiomeResolverRepair.class.getDeclaredMethod("apply", ClassNode.class);
        apply.setAccessible(true);
        return (boolean) apply.invoke(null, mixin);
    }

    private static ClassNode node(byte[] bytes) {
        assertNotNull(bytes, "the class was not registered");
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        return node;
    }

    private static MethodNode method(ClassNode node, String name) {
        return node.methods.stream().filter(m -> m.name.equals(name)).findFirst()
                .orElseThrow(() -> new AssertionError(node.name + " has no method " + name));
    }

    private static MethodNode method(ClassNode node, String name, String desc) {
        return node.methods.stream().filter(m -> m.name.equals(name) && m.desc.equals(desc)).findFirst().orElse(null);
    }

    /** Whether a method of {@code node} casts to {@code internalName}. */
    private static boolean hasCast(ClassNode node, String internalName) {
        for (MethodNode method : node.methods) {
            for (AbstractInsnNode insn : method.instructions) {
                if (insn instanceof TypeInsnNode cast && cast.getOpcode() == Opcodes.CHECKCAST && cast.desc.equals(internalName)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static List<String> calls(byte[] bytes) {
        List<String> calls = new ArrayList<>();
        for (MethodNode method : node(bytes).methods) calls.addAll(calls(method));
        return calls;
    }

    private static List<String> calls(MethodNode method) {
        List<String> calls = new ArrayList<>();
        for (AbstractInsnNode insn : method.instructions) {
            if (insn instanceof MethodInsnNode call) calls.add(call.owner + "." + call.name + call.desc);
        }
        return calls;
    }

    private static boolean mentions(byte[] bytes, String internalName) {
        return new String(bytes, StandardCharsets.ISO_8859_1).contains(internalName);
    }

    private static void verify(byte[] bytes) throws AnalyzerException {
        ClassNode node = node(bytes);
        for (MethodNode method : node.methods) new Analyzer<>(new BasicVerifier()).analyze(node.name, method);
    }
}
