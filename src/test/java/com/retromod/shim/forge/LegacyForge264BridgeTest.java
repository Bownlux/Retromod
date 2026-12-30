/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.forge;

import com.retromod.core.ModVersionDetector;
import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import com.retromod.loaderapi.CliHarness;
import com.retromod.loaderapi.LoaderApiFixtures;
import com.retromod.util.McReflect;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;

import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

import static org.junit.jupiter.api.Assertions.*;
import static org.objectweb.asm.Opcodes.*;

/** Forge 67 (Minecraft 26.4) dropped the static loading-context getters and ForgeSoundType; old mods reach the same jobs through Retromod's. */
class LegacyForge264BridgeTest {

    private static final String LOADING_CONTEXT = LegacyForge264Bridge.LOADING_CONTEXT;
    private static final String JAVA_CONTEXT = LegacyForge264Bridge.JAVA_CONTEXT;
    private static final String BUS = LegacyForge264Bridge.BUS;
    private static final String CONTEXTS = LegacyForge264Bridge.CONTEXTS;
    private static final String BUS_GROUP = "net/minecraftforge/eventbus/api/bus/BusGroup";
    private static final String CALLER = "mod/Contexts";
    private static final String FORGE_FLUID = LegacyForge264Bridge.FORGE_FLUID;
    private static final String FLUID = "net/minecraft/world/level/material/Fluid";
    private static final String L_ITEM = "Lnet/minecraft/world/item/Item;";
    /** 1.20.1's SRG name of the item form of {@code Fluid.getBucket()}. */
    private static final String OLD_GETTER = "m_6859_";
    private static final String LEGACY_LOG = "com/retromod/shim/common/embedded/LegacyLog";

    private final RetromodTransformer transformer = RetromodTransformer.getInstance();
    private final String savedTarget = RetromodVersion.TARGET_MC_VERSION;
    private final boolean savedForge = McReflect.isForceForge();
    private final boolean savedNeoForge = McReflect.isForceNeoForge();

    @TempDir
    Path dir;

    @BeforeEach
    void forge264() {
        RetromodVersion.TARGET_MC_VERSION = "26.4";
        McReflect.setForceNeoForge(false);
        McReflect.setForceForge(true);
        transformer.clearRedirectsForTesting();
    }

    @AfterEach
    void restore() {
        RetromodVersion.TARGET_MC_VERSION = savedTarget;
        McReflect.setForceForge(savedForge);
        McReflect.setForceNeoForge(savedNeoForge);
        ModVersionDetector.setDefaultPreferredLoader(null);
        transformer.clearRedirectsForTesting();
    }

    @Test
    @DisplayName("Forge 26.4 and 26.4.1 take the bridges; Forge 26.3, NeoForge and Fabric keep the calls they have")
    void bridgeFollowsTheHost() {
        for (String host : List.of("26.4", "26.4.1")) {
            RetromodVersion.TARGET_MC_VERSION = host;
            transformer.clearRedirectsForTesting();
            LegacyForge264Bridge.register(transformer);
            assertTrue(transformer.getSyntheticClasses().containsKey(CONTEXTS), "the rebuilt getters travel on " + host);
            assertEquals(LegacyForge264Bridge.DEFERRED_SOUND_TYPE,
                    transformer.getClassRedirects().get(LegacyForge264Bridge.FORGE_SOUND_TYPE), host);
            for (String part : List.of("", "$Source", "$Flowing", "$Properties")) {
                assertEquals(LegacyForge264Bridge.REBUILT_FLUID + part,
                        transformer.getClassRedirects().get(LegacyForge264Bridge.FORGE_FLUID + part), host);
            }
        }

        RetromodVersion.TARGET_MC_VERSION = "26.3";
        assertNothingRegistered("Forge 66 still has the static getters and ForgeSoundType");

        RetromodVersion.TARGET_MC_VERSION = "26.4";
        McReflect.setForceNeoForge(true);
        assertNothingRegistered("NeoForge keeps its own context");

        McReflect.setForceNeoForge(false);
        McReflect.setForceForge(false);
        assertNothingRegistered("Fabric and Quilt are not Forge targets");
    }

    @Test
    @DisplayName("A running host decides from its own classes: Forge 66's context keeps get(), Forge 67's does not")
    void runningHostDecides() {
        RetromodVersion.TARGET_MC_VERSION = "26.4";
        // Forge 66's MinecraftForge still files config screens itself.
        Map<String, ClassNode> forge66 = Map.of(ForgeHostShape.ANCHOR, node(ForgeHostShape.ANCHOR, "registerConfigScreen",
                        "(Ljava/util/function/Function;)V"),
                LOADING_CONTEXT, node(LOADING_CONTEXT, "get", "()L" + LOADING_CONTEXT + ";"),
                LegacyForge264Bridge.FORGE_SOUND_TYPE, node(LegacyForge264Bridge.FORGE_SOUND_TYPE));
        LegacyForge264Bridge.register(transformer, forge66::get);
        assertFalse(transformer.getSyntheticClasses().containsKey(CONTEXTS), "Forge 66's static getters are left alone");
        assertNull(transformer.getClassRedirects().get(LegacyForge264Bridge.FORGE_SOUND_TYPE), "Forge 66 ships ForgeSoundType");

        RetromodVersion.TARGET_MC_VERSION = "26.3";
        transformer.clearRedirectsForTesting();
        Map<String, ClassNode> forge67 = Map.of(ForgeHostShape.ANCHOR, node(ForgeHostShape.ANCHOR),
                LOADING_CONTEXT, node(LOADING_CONTEXT));
        LegacyForge264Bridge.register(transformer, forge67::get);
        assertTrue(transformer.getSyntheticClasses().containsKey(CONTEXTS), "a host without get() takes the bridge");
        assertEquals(LegacyForge264Bridge.DEFERRED_SOUND_TYPE,
                transformer.getClassRedirects().get(LegacyForge264Bridge.FORGE_SOUND_TYPE));
    }

    @ParameterizedTest(name = "a {0} mod on Forge {1}")
    @CsvSource({"1.20.1, 26.4", "1.21.1, 26.4", "1.20.1, 26.4.1", "1.21.1, 26.4.1"})
    @DisplayName("each old chain reaches the rebuilt getters on Forge 26.4 and 26.4.1")
    void everyChainTakesTheBridge(String built, String host) throws Exception {
        List<String> calls = translatedCalls(built, host);
        String where = "a " + built + " mod on " + host + ": " + calls;
        assertTrue(calls.stream().anyMatch(c -> c.endsWith("LegacyModContexts.get()L" + LOADING_CONTEXT + ";")), where);
        assertTrue(calls.stream().anyMatch(c -> c.endsWith("LegacyModContexts.javaModContext()L" + JAVA_CONTEXT + ";")), where);
        assertTrue(calls.stream().anyMatch(c -> c.endsWith("LegacyModContexts.activeNamespace(L" + LOADING_CONTEXT
                + ";)Ljava/lang/String;")), where);
        assertTrue(calls.stream().anyMatch(c -> c.endsWith("LegacyModContexts.bus(L" + BUS + ";)Ljava/util/function/Supplier;")),
                where);
        assertTrue(calls.stream().noneMatch(c -> c.equals(LOADING_CONTEXT + ".get()L" + LOADING_CONTEXT + ";")
                || c.equals(JAVA_CONTEXT + ".get()L" + JAVA_CONTEXT + ";")), "no removed getter is left: " + where);
    }

    @Test
    @DisplayName("a 1.21.1 mod on Forge 26.3 keeps Forge 66's own getters")
    void forge263KeepsTheGetters() throws Exception {
        List<String> calls = translatedCalls("1.21.1", "26.3");
        assertTrue(calls.contains(LOADING_CONTEXT + ".get()L" + LOADING_CONTEXT + ";"), calls.toString());
        assertTrue(calls.contains(JAVA_CONTEXT + ".get()L" + JAVA_CONTEXT + ";"), calls.toString());
        assertTrue(calls.stream().noneMatch(c -> c.contains("LegacyModContexts")), calls.toString());
    }

    @Test
    @DisplayName("Retromod's own rebuilt Forge classes ask the rebuilt getters on Forge 26.4")
    void rebuiltClassesTakeTheBridge() {
        String namespaces = com.retromod.shim.common.RebuiltApiClasses.ROOT + "forge/fml/LegacyModNamespaces";
        transformer.registerAlsoForHostCode(() -> LegacyForge264Bridge.register(transformer));
        com.retromod.shim.common.RebuiltApiClasses.registerTree(transformer, namespaces);

        List<String> calls = calls(node(transformer.getSyntheticClassesForHost().get(namespaces)));
        assertTrue(calls.contains(CONTEXTS + ".get()L" + LOADING_CONTEXT + ";"), calls.toString());
        assertFalse(calls.contains(LOADING_CONTEXT + ".get()L" + LOADING_CONTEXT + ";"), calls.toString());
    }

    @Test
    @DisplayName("while a mod constructs, the old getters answer with its context, its namespace and its bus group")
    void gettersReadTheActiveMod() throws Exception {
        LegacyForge264Bridge.register(transformer);
        byte[] caller = transformer.transformClass(caller(), CALLER + ".class");
        ClassLoader game = forge67().loader(dir, transformer, Map.of(CALLER, caller));
        Class<?> contexts = game.loadClass("mod.Contexts");
        Class<?> active = game.loadClass("net.minecraftforge.fml.ActiveModContainer");
        Class<?> containerType = game.loadClass("net.minecraftforge.fml.ModContainer");
        Object mod = game.loadClass("net.minecraftforge.fml.javafmlmod.FMLModContainer").getConstructor(String.class)
                .newInstance("examplemod");
        active.getMethod("set", containerType).invoke(null, mod);

        Object own = call(contexts, "javaContext");
        assertNotNull(own, "the constructing mod's context");
        assertSame(own, call(contexts, "loadingContext"), "ModLoadingContext.get() is the same context, as on Forge 26.3");
        assertEquals("examplemod", call(contexts, "namespace"));
        Object group = mod.getClass().getMethod("getModBusGroup").invoke(mod);
        assertSame(group, call(contexts, "modBusGroup"), "getModBusGroup() of the active mod");
        assertSame(group, call(contexts, "modBusOfEnum"), "Bus.MOD.bus().get() reads the active mod too");
        Object defaultGroup = game.loadClass(BUS_GROUP.replace('/', '.')).getField("DEFAULT").get(null);
        assertSame(defaultGroup, call(contexts, "forgeBusOfEnum"), "Bus.FORGE stands for the game bus group");
    }

    @Test
    @DisplayName("with no mod active, the old getters answer as Forge 26.3 did: no Java context, and minecraft")
    void gettersWithNoActiveMod() throws Exception {
        LegacyForge264Bridge.register(transformer);
        byte[] caller = transformer.transformClass(caller(), CALLER + ".class");
        ClassLoader game = forge67().loader(dir, transformer, Map.of(CALLER, caller));
        Class<?> contexts = game.loadClass("mod.Contexts");

        assertNull(call(contexts, "javaContext"));
        assertEquals("minecraft", call(contexts, "namespace"));
        Object context = call(contexts, "loadingContext");
        Object container = context.getClass().getMethod("getContainer").invoke(context);
        assertEquals("minecraft", container.getClass().getMethod("getNamespace").invoke(container),
                "a context over Minecraft's container");
    }

    @ParameterizedTest(name = "a 1.20.1 fluid on Forge {0}")
    @CsvSource({"26.4", "26.4.1"})
    @DisplayName("an old fluid moves to the rebuilt fluid, whose embedded copy still extends Forge 26.4's ForgeFlowingFluid")
    void rebuiltFluidKeepsTheHostBase(String host) throws Exception {
        String goo = "mod/Goo";
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        String source = LegacyForge264Bridge.FORGE_FLUID + "$Source";
        String properties = LegacyForge264Bridge.FORGE_FLUID + "$Properties";
        cw.visit(V17, ACC_PUBLIC, goo, null, source, null);
        MethodVisitor mv = cw.visitMethod(ACC_PUBLIC, "<init>", "(L" + properties + ";)V", null, null);
        mv.visitCode();
        mv.visitVarInsn(ALOAD, 0);
        mv.visitVarInsn(ALOAD, 1);
        mv.visitMethodInsn(INVOKESPECIAL, source, "<init>", "(L" + properties + ";)V", false);
        end(mv, RETURN);
        cw.visitEnd();
        // A mod's own base on Forge's base class, as architectury's fluid is.
        String baseGoo = "mod/BaseGoo";
        ClassWriter base = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        base.visit(V17, ACC_PUBLIC | ACC_ABSTRACT, baseGoo, null, LegacyForge264Bridge.FORGE_FLUID, null);
        mv = base.visitMethod(ACC_PUBLIC, "<init>", "(L" + properties + ";)V", null, null);
        mv.visitCode();
        mv.visitVarInsn(ALOAD, 0);
        mv.visitVarInsn(ALOAD, 1);
        mv.visitMethodInsn(INVOKESPECIAL, LegacyForge264Bridge.FORGE_FLUID, "<init>", "(L" + properties + ";)V", false);
        end(mv, RETURN);
        base.visitEnd();

        ModVersionDetector.setDefaultPreferredLoader("forge");
        Path input = Files.createDirectories(dir.resolve("fluid-in-" + host)).resolve("goo.jar");
        Files.write(input, LoaderApiFixtures.jar(Map.of("META-INF/mods.toml", modsToml("1.20.1"), goo + ".class", cw.toByteArray(),
                baseGoo + ".class", base.toByteArray())));
        Path output = dir.resolve("fluid-out-" + host + ".jar");
        CliHarness.transform(input, output, host);
        try (JarFile jar = new JarFile(output.toFile())) {
            ClassNode mod = node(jar.getInputStream(jar.getJarEntry(goo + ".class")).readAllBytes());
            assertTrue(mod.superName.endsWith("legacyapi/forge/fluids/LegacyForgeFlowingFluid264$Source"), mod.superName);
            ClassNode modBase = node(jar.getInputStream(jar.getJarEntry(baseGoo + ".class")).readAllBytes());
            assertTrue(modBase.superName.endsWith("legacyapi/forge/fluids/LegacyForgeFlowingFluid264"),
                    "a 1.20.1 mod's base still moves to the rebuilt fluid: " + modBase.superName);
            ClassNode rebuilt = jar.stream().filter(e -> e.getName().endsWith("legacyapi/forge/fluids/LegacyForgeFlowingFluid264.class"))
                    .findFirst().map(e -> {
                        try {
                            return node(jar.getInputStream(e).readAllBytes());
                        } catch (java.io.IOException failed) {
                            throw new java.io.UncheckedIOException(failed);
                        }
                    }).orElseThrow(() -> new AssertionError("the rebuilt fluid travels with the mod"));
            // A copy that extended itself would stop the game with ClassCircularityError.
            assertEquals(LegacyForge264Bridge.FORGE_FLUID, rebuilt.superName, "the rebuilt fluid extends the host's fluid");
            String hostConstructor = LegacyForge264Bridge.FORGE_FLUID + ".<init>(Lnet/minecraft/world/level/material/Fluid$Properties;L"
                    + properties + ";)V";
            assertTrue(calls(rebuilt).contains(hostConstructor), "it hands Forge 26.4 its own properties: " + calls(rebuilt));
        }
    }

    @ParameterizedTest(name = "a 1.20.1 fluid's bucket on Forge {0}")
    @CsvSource({"26.4", "26.4.1"})
    @DisplayName("old bucket getter calls on Forge's fluids read 26.4's bucket, and an old override's super call does not loop")
    void oldBucketCallsReadTheHelper(String host) throws Exception {
        ModVersionDetector.setDefaultPreferredLoader("forge");
        Path input = Files.createDirectories(dir.resolve("bucket-in-" + host)).resolve("buckets.jar");
        Files.write(input, LoaderApiFixtures.jar(Map.of("META-INF/mods.toml", modsToml("1.20.1"),
                "mod/Goo.class", oldFluid("mod/Goo", FORGE_FLUID + "$Source", false),
                "mod/Odd.class", oldFluid("mod/Odd", FORGE_FLUID + "$Flowing", true),
                "mod/Pipes.class", oldBucketCalls())));
        Path output = dir.resolve("bucket-out-" + host + ".jar");
        CliHarness.transform(input, output, host);
        Map<String, byte[]> translated = classesOf(output);

        String helperCall = "LegacyFluidBuckets264.getBucket(L" + FLUID + ";)" + L_ITEM;
        List<String> pipeCalls = calls(node(translated.get("mod/Pipes")));
        assertEquals(3, pipeCalls.stream().filter(c -> c.endsWith(helperCall)).count(), "each old call asks the helper: " + pipeCalls);
        ClassNode odd = node(translated.get("mod/Odd"));
        assertTrue(calls(odd).stream().anyMatch(c -> c.endsWith(helperCall)), "so does the override's super call: " + calls(odd));
        for (List<String> calls : List.of(pipeCalls, calls(odd))) {
            assertTrue(calls.stream().noneMatch(c -> c.endsWith(".getBucket()" + L_ITEM) || c.contains("." + OLD_GETTER + "(")),
                    "no call is left to a getter no Forge 26.4 fluid has: " + calls);
        }
        assertTrue(odd.methods.stream().anyMatch(m -> m.name.equals("getBucket") && m.desc.equals("()" + L_ITEM)),
                "the old override itself stays");

        ClassLoader game = fluidHost().loader(Files.createDirectories(dir.resolve("bucket-game-" + host)), transformer,
                name -> false, translated);
        Class<?> items = game.loadClass("net.minecraft.world.item.Items");
        Object gooBucket = items.getField("GOO_BUCKET").get(null);
        Object oddBucket = items.getField("ODD_BUCKET").get(null);
        Class<?> properties = game.loadClass(translatedName(translated, "legacyapi/forge/fluids/LegacyForgeFlowingFluid264$Properties"));
        Object gooProperties = oldProperties(properties);
        Supplier<Object> bucket = () -> gooBucket;
        properties.getMethod("bucket", Supplier.class).invoke(gooProperties, bucket);
        Object goo = game.loadClass("mod.Goo").getConstructor(properties).newInstance(gooProperties);
        Class<?> oddClass = game.loadClass("mod.Odd");
        Object oddFluid = oddClass.getConstructor(properties).newInstance(oldProperties(properties));
        oddClass.getField("BUCKET").set(null, oddBucket);

        Class<?> pipes = game.loadClass("mod.Pipes");
        assertSame(gooBucket, callStatic(pipes, "bucketOf", goo), "ForgeFlowingFluid.getBucket() reads the bucket supplier");
        assertSame(gooBucket, callStatic(pipes, "sourceBucket", goo));
        assertSame(oddBucket, callStatic(pipes, "flowingBucket", oddFluid), "the old override answers");
        assertEquals(1, oddClass.getField("CALLS").get(null), "its super call reads no bucket instead of running it again");
        Object key = game.loadClass("net.minecraft.world.level.material.Fluid").getMethod("getBucket").invoke(oddFluid);
        assertEquals("minecraft:odd_bucket", String.valueOf(key), "26.4's own getter reads the old override too");
        assertEquals(2, oddClass.getField("CALLS").get(null), "once more, for that one question");
    }

    @Test
    @DisplayName("an old ForgeSoundType becomes Retromod's deferred sound type, whose suppliers are read when asked")
    void soundTypeIsRebuilt() {
        LegacyForge264Bridge.register(transformer);
        String sound = LegacyForge264Bridge.FORGE_SOUND_TYPE;
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V17, ACC_PUBLIC, "mod/Sounds", null, "java/lang/Object", null);
        MethodVisitor mv = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "make", "(Ljava/util/function/Supplier;)Ljava/lang/Object;",
                null, null);
        mv.visitCode();
        mv.visitTypeInsn(NEW, sound);
        mv.visitInsn(DUP);
        mv.visitInsn(FCONST_1);
        mv.visitInsn(FCONST_1);
        for (int i = 0; i < 5; i++) mv.visitVarInsn(ALOAD, 0);
        String supplier = "Ljava/util/function/Supplier;";
        mv.visitMethodInsn(INVOKESPECIAL, sound, "<init>", "(FF" + supplier.repeat(5) + ")V", false);
        mv.visitInsn(ARETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();

        ClassNode made = node(transformer.transformClass(cw.toByteArray(), "mod/Sounds.class"));
        List<String> types = new ArrayList<>();
        for (AbstractInsnNode insn : made.methods.get(0).instructions) {
            if (insn instanceof TypeInsnNode type) types.add(type.desc);
        }
        assertEquals(List.of(LegacyForge264Bridge.DEFERRED_SOUND_TYPE), types);
    }

    @Test
    @DisplayName("old renderer and particle listeners take the stand-ins, which leave the mod bus as the old events did")
    void clientEventsBecomeStandIns() {
        LegacyForge264Bridge.register(transformer);
        String renderers = LegacyForge264Bridge.CLIENT_EVENT + "EntityRenderersEvent$RegisterRenderers";
        String particles = LegacyForge264Bridge.CLIENT_EVENT + "RegisterParticleProvidersEvent";
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V17, ACC_PUBLIC, "mod/ClientSetup", null, "java/lang/Object", null);
        MethodVisitor mv = method(cw, "onRenderers", "(L" + renderers + ";)V");
        mv.visitVarInsn(ALOAD, 0);
        mv.visitInsn(ACONST_NULL);
        mv.visitInsn(ACONST_NULL);
        mv.visitMethodInsn(INVOKEVIRTUAL, renderers, "registerEntityRenderer",
                "(Lnet/minecraft/world/entity/EntityType;Lnet/minecraft/client/renderer/entity/EntityRendererProvider;)V", false);
        end(mv, RETURN);
        mv = method(cw, "onParticles", "(L" + particles + ";)V");
        mv.visitVarInsn(ALOAD, 0);
        mv.visitInsn(ACONST_NULL);
        mv.visitInsn(ACONST_NULL);
        mv.visitMethodInsn(INVOKEVIRTUAL, particles, "registerSpriteSet", "(Lnet/minecraft/core/particles/ParticleType;"
                + "Lnet/minecraft/client/particle/ParticleResources$SpriteParticleRegistration;)V", false);
        end(mv, RETURN);
        cw.visitEnd();

        ClassNode setup = node(transformer.transformClass(cw.toByteArray(), "mod/ClientSetup.class"));
        String rendererStandIn = LegacyForge264Bridge.CLIENT_EVENTS.get(renderers);
        String particleStandIn = LegacyForge264Bridge.CLIENT_EVENTS.get(particles);
        List<String> descs = setup.methods.stream().map(m -> m.name + m.desc).toList();
        assertTrue(descs.contains("onRenderers(L" + rendererStandIn + ";)V"), descs.toString());
        assertTrue(descs.contains("onParticles(L" + particleStandIn + ";)V"), descs.toString());
        List<String> calls = calls(setup);
        assertTrue(calls.stream().anyMatch(c -> c.startsWith(rendererStandIn + ".registerEntityRenderer(")), calls.toString());
        assertTrue(calls.stream().anyMatch(c -> c.startsWith(particleStandIn + ".registerSpriteSet(")), calls.toString());
        // A mod-bus subscriber class with such a listener leaves FML, whose mod group would refuse the stand-in.
        assertTrue(LegacyModBusEvents.leftModBus(transformer, renderers));
        assertTrue(LegacyModBusEvents.leftModBus(transformer, particles));
        for (String standIn : LegacyForge264Bridge.CLIENT_EVENTS.values()) {
            assertTrue(transformer.getSyntheticClasses().containsKey(standIn), standIn + " travels with the bridge");
        }
    }

    @Test
    @DisplayName("a jar that names an old registration event installs the stand-ins first thing in its mod constructor")
    void installsInTheModConstructor() {
        Map<String, byte[]> naming = Map.of("mod/ClientSetup", ("L" + LegacyForge264Bridge.CLIENT_EVENT
                + "EntityRenderersEvent$RegisterRenderers;").getBytes(StandardCharsets.ISO_8859_1));
        ModConstructorHooks.JarPlan plan = LegacyForge264Bridge.clientRegistriesPlan(naming, Map.of());
        assertNotNull(plan);
        List<ModConstructorHooks.Call> calls = plan.callsFor("mod/ExampleMod", "examplemod");
        assertEquals(1, calls.size());
        assertEquals(LegacyForge264Bridge.INSTALLER, calls.get(0).owner());
        assertEquals(ModConstructorHooks.Position.HEAD, calls.get(0).at());

        Map<String, byte[]> nested = Map.of("mod/Other", ("L" + LegacyForge264Bridge.CLIENT_EVENT
                + "EntityRenderersEvent$RegisterRenderersHelper;").getBytes(StandardCharsets.ISO_8859_1));
        assertNull(LegacyForge264Bridge.clientRegistriesPlan(nested, Map.of()), "a longer class name is another class");
    }

    @Test
    @DisplayName("while Forge 26.4 fills its client registries, each old event is posted once and each entry lands under its type's id")
    void renderersAndParticlesLandOnce() throws Exception {
        Map<String, byte[]> rebuilt = new HashMap<>();
        for (String name : com.retromod.shim.common.RebuiltApiClasses.tree(LegacyForge264Bridge.INSTALLER)) {
            rebuilt.put(name, retromodClass(name));
        }
        rebuilt.put(LEGACY_LOG, retromodClass(LEGACY_LOG));
        ClassLoader game = clientHost().loader(dir, transformer, name -> false, rebuilt);
        Class<?> eventBus = game.loadClass("net.minecraftforge.eventbus.api.bus.EventBus");
        Class<?> registerEvent = game.loadClass("net.minecraftforge.registries.RegisterEvent");
        Class<?> keys = game.loadClass("net.minecraft.client.core.registries.ClientRegistries");
        Class<?> types = game.loadClass("testmod.Types");
        Class<?> providers = game.loadClass("testmod.Providers");

        // A mod constructs: the installer listens on its bus group, once for this copy however many mods construct.
        Class<?> active = game.loadClass("net.minecraftforge.fml.ActiveModContainer");
        Class<?> containerType = game.loadClass("net.minecraftforge.fml.ModContainer");
        Object mod = game.loadClass("net.minecraftforge.fml.TestContainer").getConstructor().newInstance();
        Method install = game.loadClass(LegacyForge264Bridge.INSTALLER.replace('/', '.')).getMethod("install");
        active.getMethod("set", containerType).invoke(null, mod);
        install.invoke(null);
        active.getMethod("set", containerType).invoke(null, game.loadClass("net.minecraftforge.fml.TestContainer").getConstructor().newInstance());
        install.invoke(null);
        Object group = containerType.getMethod("getModBusGroup").invoke(mod);
        Map<?, ?> buses = (Map<?, ?>) registerEvent.getField("BUSES").get(null);
        assertEquals(List.of(group), List.copyOf(buses.keySet()), "the register event is heard on the first constructing mod's group");
        assertEquals(1, ((List<?>) buses.get(group).getClass().getField("listeners").get(buses.get(group))).size());

        // The old mod's listeners, as its subscriber methods register on the stand-ins.
        List<String> posted = new ArrayList<>();
        Consumer<Object> renderers = event -> {
            posted.add("renderers");
            invoke(event, "registerEntityRenderer", field(types, "PIG"), field(providers, "PIG"));
            invoke(event, "registerBlockEntityRenderer", field(types, "CHEST"), field(providers, "CHEST"));
            invoke(event, "registerEntityRenderer", field(types, "GHOST"), field(providers, "PIG"));
        };
        Consumer<Object> particles = event -> {
            posted.add("particles");
            invoke(event, "registerSpecial", field(types, "FLAME"), field(providers, "FLAME"));
            invoke(event, "registerSpriteSet", field(types, "SPARK"), field(providers, "SPARK"));
        };
        Method addListener = eventBus.getMethod("addListener", Consumer.class);
        String standIns = LegacyForge264Bridge.CLIENT_REGISTRIES.replace('/', '.');
        addListener.invoke(game.loadClass(standIns + "LegacyRenderersEvent264").getField("BUS").get(null), renderers);
        addListener.invoke(game.loadClass(standIns + "LegacyParticleProvidersEvent264").getField("BUS").get(null), particles);

        // Forge posts one register event per registry: the game's first, then the client's, each once.
        Method fire = registerEvent.getMethod("fire", game.loadClass("net.minecraftforge.eventbus.api.bus.BusGroup"),
                game.loadClass("net.minecraft.resources.ResourceKey"));
        fire.invoke(null, group, field(types, "BLOCK_REGISTRY"));
        assertEquals(List.of(), posted, "a game registry posts no old client event");
        for (String registry : List.of("ENTITY_RENDERER", "BLOCK_ENTITY_RENDERER", "PARTICLE_PROVIDER")) {
            fire.invoke(null, group, keys.getField(registry).get(null));
        }
        assertEquals(List.of("renderers", "particles"), posted, "each old event is posted once, when its first registry fills");
        assertEquals(List.of("entity_renderer pig pig renderer", "block_entity_renderer chest chest renderer",
                "particle_provider flame flame provider"), registerEvent.getField("REGISTERED").get(null),
                "each entry lands once, under its type's id; an unregistered type is left out");
        assertEquals(List.of("vanilla spark spark sprites"),
                game.loadClass("net.minecraft.client.particle.ParticleResources").getField("SPRITE_SETS").get(null),
                "a sprite set goes through 26.4's own registration, into the registry the event fills");
    }

    @Test
    @DisplayName("old command listeners read and replace parse results through the rebuilt view of the Forge 26.4 event")
    void commandEventResults() {
        LegacyForge264Bridge.register(transformer);
        String event = LegacyForge264Bridge.COMMAND_EVENT;
        String results = "Lcom/mojang/brigadier/ParseResults;";
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V17, ACC_PUBLIC, "mod/Commands", null, "java/lang/Object", null);
        MethodVisitor mv = method(cw, "onCommand", "(L" + event + ";)V");
        mv.visitVarInsn(ALOAD, 0);
        mv.visitVarInsn(ALOAD, 0);
        mv.visitMethodInsn(INVOKEVIRTUAL, event, "getParseResults", "()" + results, false);
        mv.visitMethodInsn(INVOKEVIRTUAL, event, "setParseResults", "(" + results + ")V", false);
        end(mv, RETURN);
        cw.visitEnd();

        List<String> calls = calls(node(transformer.transformClass(cw.toByteArray(), "mod/Commands.class")));
        String rebuilt = LegacyForge264Bridge.COMMAND_RESULTS;
        assertEquals(List.of(rebuilt + ".getParseResults(L" + event + ";)" + results,
                rebuilt + ".setParseResults(L" + event + ";" + results + ")V"), calls);
    }

    @Test
    @DisplayName("an old enum argument is handed on as the brigadier argument Forge 26.4 makes, with no cast to the old class")
    void enumArgumentKeepsTheBrigadierType() {
        LegacyForge264Bridge.register(transformer);
        String enumArgument = LegacyForge264Bridge.COMMAND + "EnumArgument";
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V17, ACC_PUBLIC, "mod/Arguments", null, "java/lang/Object", null);
        MethodVisitor mv = method(cw, "mode", "()Ljava/lang/Object;");
        mv.visitLdcInsn(org.objectweb.asm.Type.getObjectType("java/util/concurrent/TimeUnit"));
        mv.visitMethodInsn(INVOKESTATIC, enumArgument, "enumArgument", "(Ljava/lang/Class;)L" + enumArgument + ";", false);
        end(mv, ARETURN);
        cw.visitEnd();

        ClassNode arguments = node(transformer.transformClass(cw.toByteArray(), "mod/Arguments.class"));
        assertEquals(List.of(enumArgument + ".enumArgument(Ljava/lang/Class;)Lcom/mojang/brigadier/arguments/ArgumentType;"),
                calls(arguments));
        for (AbstractInsnNode insn : arguments.methods.get(0).instructions) {
            assertFalse(insn instanceof TypeInsnNode type && type.getOpcode() == CHECKCAST, "no cast to the old class");
        }
    }

    @Test
    @DisplayName("the username cache and the config screen registration reach their Forge 26.4 owners")
    void usernameCacheAndConfigScreens() {
        LegacyForge264Bridge.register(transformer);
        assertEquals(LegacyForge264Bridge.REBUILT_USERNAME_CACHE,
                transformer.getClassRedirects().get(LegacyForge264Bridge.USERNAME_CACHE));
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V17, ACC_PUBLIC, "mod/Screens", null, "java/lang/Object", null);
        MethodVisitor mv = method(cw, "register", "(Ljava/util/function/Function;)V");
        mv.visitVarInsn(ALOAD, 0);
        mv.visitMethodInsn(INVOKESTATIC, LegacyForge264Bridge.MINECRAFT_FORGE, "registerConfigScreen",
                "(Ljava/util/function/Function;)V", false);
        end(mv, RETURN);
        cw.visitEnd();
        assertEquals(List.of(LegacyForge264Bridge.CONFIG_SCREENS + ".registerConfigScreen(Ljava/util/function/Function;)V"),
                calls(node(transformer.transformClass(cw.toByteArray(), "mod/Screens.class"))));
    }

    @Test
    @DisplayName("Forge 26.4's step turns on Forge's level-aware sound hooks, never NeoForge's, and its state read asks the block")
    void forgeLevelSounds() {
        new Forge_26_3_to_26_4().registerRedirects(transformer);
        assertTrue(transformer.isPostProcessEnabled(com.retromod.shim.common.LegacyOverrides264Adapter.FORGE_LEVEL_SOUNDS_FLAG));
        assertFalse(transformer.isPostProcessEnabled(com.retromod.shim.common.LegacyOverrides264Adapter.LEVEL_SOUNDS_FLAG));
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V17, ACC_PUBLIC, "mod/Steps", null, "java/lang/Object", null);
        String state = "net/minecraft/world/level/block/state/BlockState";
        String place = "Lnet/minecraft/world/level/LevelReader;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/entity/Entity;";
        MethodVisitor mv = method(cw, "sound", "(L" + state + ";)Ljava/lang/Object;");
        mv.visitVarInsn(ALOAD, 0);
        mv.visitInsn(ACONST_NULL);
        mv.visitInsn(ACONST_NULL);
        mv.visitInsn(ACONST_NULL);
        mv.visitMethodInsn(INVOKEVIRTUAL, state, "getSoundType", "(" + place + ")Lnet/minecraft/world/level/block/SoundType;", false);
        end(mv, ARETURN);
        cw.visitEnd();
        List<String> calls = calls(node(transformer.transformClass(cw.toByteArray(), "mod/Steps.class")));
        assertTrue(calls.stream().anyMatch(c -> c.startsWith(com.retromod.shim.common.LegacyOverrides264Adapter.FORGE_SOUND_HOOKS
                + ".of(")), calls.toString());
    }

    @Test
    @DisplayName("an old level-aware override that answers silence gives Forge 26.4 the empty set and no holder")
    void silenceStaysSilent() throws Exception {
        String hooks = com.retromod.shim.common.LegacyOverrides264Adapter.FORGE_SOUND_HOOKS;
        // The real sound type reads every vanilla set as it loads, so a small one with the same contract stands in for it.
        ClassLoader game = soundHost().loader(dir, transformer, name -> false, Map.of(hooks, retromodClass(hooks)));
        Class<?> helper = game.loadClass(hooks.replace('/', '.'));
        Class<?> type = game.loadClass("com.retromod.legacyapi.minecraft.world.level.block.LegacySoundType");
        Class<?> set = game.loadClass("net.minecraft.world.level.block.sounds.BlockSoundSet");
        Class<?> reader = game.loadClass("net.minecraft.world.level.LevelReader");
        Method toSet = helper.getMethod("toSet", type, set, reader);
        Method toHolder = helper.getMethod("toHolder", type, Optional.class, reader);
        Object level = game.loadClass("testmod.WoolLevel").getConstructor().newInstance();
        Object stone = set.getConstructor(String.class).newInstance("stone");
        Object silent = type.getField("EMPTY").get(null);
        Method named = type.getMethod("named", String.class);

        assertSame(set.getField("EMPTY").get(null), toSet.invoke(null, silent, stone, level),
                "silence is 26.4's empty set, not the block's default");
        assertEquals(Optional.empty(), toHolder.invoke(null, silent, Optional.of("stone"), level), "and no holder");
        assertEquals("wool", String.valueOf(toSet.invoke(null, named.invoke(null, "wool"), stone, level)),
                "a vanilla set answers from the level's registry");
        assertSame(stone, toSet.invoke(null, named.invoke(null, "mymod_chime"), stone, level),
                "a mod's own sounds keep the block's default");
    }

    @Test
    @DisplayName("an old sapling growth listener and poster link against the stand-in Forge 26.4 never fires")
    void growEventLinksAndStaysQuiet() {
        LegacyForge264Bridge.register(transformer);
        String sapling = LegacyForge264Bridge.SAPLING_GROW;
        String args = "(Lnet/minecraft/world/level/LevelAccessor;Lnet/minecraft/util/RandomSource;Lnet/minecraft/core/BlockPos;"
                + "Lnet/minecraft/core/Holder;)";
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V17, ACC_PUBLIC, "mod/Saplings", null, "java/lang/Object", null);
        MethodVisitor mv = method(cw, "grow", "()Ljava/lang/Object;");
        for (int i = 0; i < 4; i++) mv.visitInsn(ACONST_NULL);
        mv.visitMethodInsn(INVOKESTATIC, "net/minecraftforge/event/ForgeEventFactory", "blockGrowFeature", args + "L" + sapling + ";",
                false);
        end(mv, ARETURN);
        mv = method(cw, "onGrow", "(L" + sapling + ";)V");
        mv.visitVarInsn(ALOAD, 0);
        mv.visitMethodInsn(INVOKEVIRTUAL, sapling, "getPos", "()Lnet/minecraft/core/BlockPos;", false);
        mv.visitInsn(POP);
        end(mv, RETURN);
        cw.visitEnd();

        ClassNode saplings = node(transformer.transformClass(cw.toByteArray(), "mod/Saplings.class"));
        String rebuilt = LegacyForge264Bridge.REBUILT_GROW;
        assertEquals(List.of(rebuilt + ".blockGrowFeature" + args + "L" + rebuilt + ";", rebuilt + ".getPos()Lnet/minecraft/core/BlockPos;"),
                calls(saplings));
        assertTrue(saplings.methods.stream().anyMatch(m -> m.desc.equals("(L" + rebuilt + ";)V")), "the listener takes the stand-in");
    }

    @Test
    @DisplayName("Retromod's rebuilt ForgeGui draws the HUD in 26.4's extractor-only form on Forge 26.4")
    void rebuiltHudDrawDropsTheTracker() {
        String forgeGui = com.retromod.shim.common.RebuiltApiClasses.ROOT + "forge/client/gui/overlay/ForgeGui";
        LegacyForge264Bridge.register(transformer);
        com.retromod.shim.common.RebuiltApiClasses.registerTree(transformer, forgeGui);
        List<String> calls = calls(node(transformer.getSyntheticClassesForHost().get(forgeGui)));
        assertTrue(calls.contains(LegacyForge264Bridge.HUD + ".extractRenderState(Lnet/minecraft/client/gui/GuiGraphicsExtractor;)V"),
                calls.toString());
        assertFalse(calls.contains(LegacyForge264Bridge.HUD + ".extractRenderState" + LegacyForge264Bridge.OLD_HUD_DRAW), calls.toString());
    }

    private void assertNothingRegistered(String why) {
        transformer.clearRedirectsForTesting();
        LegacyForge264Bridge.register(transformer);
        assertFalse(transformer.getSyntheticClasses().containsKey(CONTEXTS), why);
        assertNull(transformer.getClassRedirects().get(LegacyForge264Bridge.FORGE_SOUND_TYPE), why);
        assertNull(transformer.getClassRedirects().get(LegacyForge264Bridge.FORGE_FLUID), why);
        assertNull(transformer.getClassRedirects().get(LegacyForge264Bridge.USERNAME_CACHE), why);
    }

    // The calls in the caller after the CLI translated a mod built for {@code built} for a Forge {@code host}.
    private List<String> translatedCalls(String built, String host) throws Exception {
        ModVersionDetector.setDefaultPreferredLoader("forge");
        Path input = Files.createDirectories(dir.resolve("in-" + built + "-" + host)).resolve("contexts.jar");
        Files.write(input, LoaderApiFixtures.jar(Map.of("META-INF/mods.toml", modsToml(built), CALLER + ".class", caller())));
        Path output = dir.resolve("out-" + built + "-" + host + ".jar");
        CliHarness.transform(input, output, host);
        try (JarFile jar = new JarFile(output.toFile())) {
            return calls(node(jar.getInputStream(jar.getJarEntry(CALLER + ".class")).readAllBytes()));
        }
    }

    /** An old mod's calls: {@code FMLJavaModLoadingContext.get()}, {@code ModLoadingContext.get().getActiveNamespace()} and {@code Bus.MOD.bus()}. */
    private static byte[] caller() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V17, ACC_PUBLIC, CALLER, null, "java/lang/Object", null);
        String lContext = "L" + LOADING_CONTEXT + ";";
        String lJava = "L" + JAVA_CONTEXT + ";";

        MethodVisitor mv = method(cw, "javaContext", "()Ljava/lang/Object;");
        mv.visitMethodInsn(INVOKESTATIC, JAVA_CONTEXT, "get", "()" + lJava, false);
        end(mv, ARETURN);

        mv = method(cw, "loadingContext", "()Ljava/lang/Object;");
        mv.visitMethodInsn(INVOKESTATIC, LOADING_CONTEXT, "get", "()" + lContext, false);
        end(mv, ARETURN);

        mv = method(cw, "namespace", "()Ljava/lang/String;");
        mv.visitMethodInsn(INVOKESTATIC, LOADING_CONTEXT, "get", "()" + lContext, false);
        mv.visitMethodInsn(INVOKEVIRTUAL, LOADING_CONTEXT, "getActiveNamespace", "()Ljava/lang/String;", false);
        end(mv, ARETURN);

        mv = method(cw, "modBusGroup", "()Ljava/lang/Object;");
        mv.visitMethodInsn(INVOKESTATIC, JAVA_CONTEXT, "get", "()" + lJava, false);
        mv.visitMethodInsn(INVOKEVIRTUAL, JAVA_CONTEXT, "getModBusGroup", "()L" + BUS_GROUP + ";", false);
        end(mv, ARETURN);

        for (String[] value : new String[][] {{"modBusOfEnum", "MOD"}, {"forgeBusOfEnum", "FORGE"}}) {
            mv = method(cw, value[0], "()Ljava/lang/Object;");
            mv.visitFieldInsn(GETSTATIC, BUS, value[1], "L" + BUS + ";");
            mv.visitMethodInsn(INVOKEVIRTUAL, BUS, "bus", "()Ljava/util/function/Supplier;", false);
            mv.visitMethodInsn(INVOKEINTERFACE, "java/util/function/Supplier", "get", "()Ljava/lang/Object;", true);
            end(mv, ARETURN);
        }
        cw.visitEnd();
        return cw.toByteArray();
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

    /** Stand-ins for Forge 67's loading classes: the active container is a thread's, and a Java mod's container hands out its context. */
    private static ForgeHostStandIns forge67() {
        return new ForgeHostStandIns()
                .add("net/minecraftforge/eventbus/api/bus/BusGroup.java", """
                        package net.minecraftforge.eventbus.api.bus;
                        public interface BusGroup {
                            BusGroup DEFAULT = new BusGroup() {};
                        }
                        """)
                .add("net/minecraftforge/fml/ModContainer.java", """
                        package net.minecraftforge.fml;
                        public abstract class ModContainer {
                            protected java.util.function.Supplier<?> contextExtension;
                            private final String namespace;
                            protected ModContainer(String namespace) { this.namespace = namespace; }
                            public final String getNamespace() { return namespace; }
                            public net.minecraftforge.eventbus.api.bus.BusGroup getModBusGroup() { return null; }
                        }
                        """)
                .add("net/minecraftforge/fml/ActiveModContainer.java", """
                        package net.minecraftforge.fml;
                        public final class ActiveModContainer {
                            private static final ThreadLocal<ModContainer> ACTIVE = new ThreadLocal<>();
                            private static final ModContainer MINECRAFT = new ModContainer("minecraft") {};
                            public static void set(ModContainer container) { ACTIVE.set(container); }
                            public static ModContainer get() { return ACTIVE.get() == null ? MINECRAFT : ACTIVE.get(); }
                            public static String getNamespace() { return ACTIVE.get() == null ? "minecraft" : ACTIVE.get().getNamespace(); }
                        }
                        """)
                .add("net/minecraftforge/fml/ModLoadingContext.java", """
                        package net.minecraftforge.fml;
                        public class ModLoadingContext {
                            private final ModContainer container;
                            public ModLoadingContext(ModContainer container) { this.container = container; }
                            public ModContainer getContainer() { return container; }
                            @SuppressWarnings("unchecked")
                            public <T> T extension() { return (T) container.contextExtension.get(); }
                        }
                        """)
                .add("net/minecraftforge/fml/javafmlmod/FMLModContainer.java", """
                        package net.minecraftforge.fml.javafmlmod;
                        public class FMLModContainer extends net.minecraftforge.fml.ModContainer {
                            private final FMLJavaModLoadingContext context = new FMLJavaModLoadingContext(this);
                            private final net.minecraftforge.eventbus.api.bus.BusGroup group = new net.minecraftforge.eventbus.api.bus.BusGroup() {};
                            public FMLModContainer(String namespace) { super(namespace); contextExtension = () -> context; }
                            @Override public net.minecraftforge.eventbus.api.bus.BusGroup getModBusGroup() { return group; }
                        }
                        """)
                .add("net/minecraftforge/fml/javafmlmod/FMLJavaModLoadingContext.java", """
                        package net.minecraftforge.fml.javafmlmod;
                        public class FMLJavaModLoadingContext extends net.minecraftforge.fml.ModLoadingContext {
                            FMLJavaModLoadingContext(FMLModContainer container) { super(container); }
                            public net.minecraftforge.eventbus.api.bus.BusGroup getModBusGroup() { return getContainer().getModBusGroup(); }
                        }
                        """)
                .add("net/minecraftforge/fml/common/Mod.java", """
                        package net.minecraftforge.fml.common;
                        public @interface Mod {
                            String value();
                            @interface EventBusSubscriber {
                                enum Bus { FORGE, MOD, BOTH }
                            }
                        }
                        """);
    }

    // A 1.20.1 fluid on one of Forge's old fluid classes. With {@code overrides}, it counts its CALLS, asks its super class
    // for the bucket and then answers its own BUCKET field, as an override that adds to the default does.
    private static byte[] oldFluid(String name, String superName, boolean overrides) {
        String properties = "(L" + FORGE_FLUID + "$Properties;)V";
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V17, ACC_PUBLIC, name, null, superName, null);
        MethodVisitor mv = cw.visitMethod(ACC_PUBLIC, "<init>", properties, null, null);
        mv.visitCode();
        mv.visitVarInsn(ALOAD, 0);
        mv.visitVarInsn(ALOAD, 1);
        mv.visitMethodInsn(INVOKESPECIAL, superName, "<init>", properties, false);
        end(mv, RETURN);
        if (overrides) {
            cw.visitField(ACC_PUBLIC | ACC_STATIC, "BUCKET", L_ITEM, null, null).visitEnd();
            cw.visitField(ACC_PUBLIC | ACC_STATIC, "CALLS", "I", null, null).visitEnd();
            mv = cw.visitMethod(ACC_PUBLIC, OLD_GETTER, "()" + L_ITEM, null, null);
            mv.visitCode();
            mv.visitFieldInsn(GETSTATIC, name, "CALLS", "I");
            mv.visitInsn(ICONST_1);
            mv.visitInsn(IADD);
            mv.visitFieldInsn(PUTSTATIC, name, "CALLS", "I");
            mv.visitVarInsn(ALOAD, 0);
            mv.visitMethodInsn(INVOKESPECIAL, superName, OLD_GETTER, "()" + L_ITEM, false);
            mv.visitInsn(POP);
            mv.visitFieldInsn(GETSTATIC, name, "BUCKET", L_ITEM);
            end(mv, ARETURN);
        }
        cw.visitEnd();
        return cw.toByteArray();
    }

    // Old calls of the item getter on ForgeFlowingFluid and its Source and Flowing, as 1.20.1 compiled them.
    private static byte[] oldBucketCalls() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V17, ACC_PUBLIC, "mod/Pipes", null, "java/lang/Object", null);
        for (String[] call : new String[][] {{"bucketOf", ""}, {"sourceBucket", "$Source"}, {"flowingBucket", "$Flowing"}}) {
            String owner = FORGE_FLUID + call[1];
            MethodVisitor mv = method(cw, call[0], "(L" + owner + ";)Ljava/lang/Object;");
            mv.visitVarInsn(ALOAD, 0);
            mv.visitMethodInsn(INVOKEVIRTUAL, owner, OLD_GETTER, "()" + L_ITEM, false);
            end(mv, ARETURN);
        }
        cw.visitEnd();
        return cw.toByteArray();
    }

    // The rebuilt fluid's old properties with no bucket: fluid type, source and flowing suppliers that answer nothing.
    private static Object oldProperties(Class<?> properties) throws Exception {
        Supplier<Object> none = () -> null;
        return properties.getConstructor(Supplier.class, Supplier.class, Supplier.class).newInstance(none, none, none);
    }

    /** Stand-ins for Forge 67's fluid on 26.4's single fluid, with an item registry that knows two buckets and air. */
    private static ForgeHostStandIns fluidHost() {
        return new ForgeHostStandIns()
                .add("net/minecraft/resources/Identifier.java", """
                        package net.minecraft.resources;
                        public record Identifier(String path) {
                            public static Identifier withDefaultNamespace(String path) { return new Identifier(path); }
                            @Override public String toString() { return "minecraft:" + path; }
                        }
                        """)
                .add("net/minecraft/resources/ResourceKey.java", """
                        package net.minecraft.resources;
                        public record ResourceKey<T>(Identifier identifier) {
                            public static <T> ResourceKey<T> create(ResourceKey<?> registry, Identifier id) { return new ResourceKey<>(id); }
                            @Override public String toString() { return identifier.toString(); }
                        }
                        """)
                .add("net/minecraft/core/Registry.java", """
                        package net.minecraft.core;
                        public interface Registry<T> { java.util.Optional<net.minecraft.resources.ResourceKey<T>> getResourceKey(T value); }
                        """)
                .add("net/minecraft/core/DefaultedRegistry.java", """
                        package net.minecraft.core;
                        public interface DefaultedRegistry<T> extends Registry<T> { T getValue(net.minecraft.resources.Identifier id); }
                        """)
                .add("net/minecraft/core/registries/Registries.java", """
                        package net.minecraft.core.registries;
                        import net.minecraft.resources.*;
                        public final class Registries {
                            public static final ResourceKey<Object> ITEM = new ResourceKey<>(new Identifier("item"));
                        }
                        """)
                .add("net/minecraft/core/registries/BuiltInRegistries.java", """
                        package net.minecraft.core.registries;
                        import net.minecraft.resources.*;
                        import net.minecraft.world.item.*;
                        public final class BuiltInRegistries {
                            public static final net.minecraft.core.DefaultedRegistry<Item> ITEM = new net.minecraft.core.DefaultedRegistry<>() {
                                public java.util.Optional<ResourceKey<Item>> getResourceKey(Item item) {
                                    return java.util.Optional.of(new ResourceKey<>(new Identifier(item.toString())));
                                }
                                public Item getValue(Identifier id) { return Items.byName(id.path()); }
                            };
                        }
                        """)
                .add("net/minecraft/world/item/Item.java", """
                        package net.minecraft.world.item;
                        public class Item {
                            private final String name;
                            public Item(String name) { this.name = name; }
                            @Override public String toString() { return name; }
                        }
                        """)
                .add("net/minecraft/world/item/Items.java", """
                        package net.minecraft.world.item;
                        public final class Items {
                            public static final Item AIR = new Item("air");
                            public static final Item GOO_BUCKET = new Item("goo_bucket");
                            public static final Item ODD_BUCKET = new Item("odd_bucket");
                            public static Item byName(String name) {
                                return name.equals("goo_bucket") ? GOO_BUCKET : name.equals("odd_bucket") ? ODD_BUCKET : AIR;
                            }
                        }
                        """)
                .add("net/minecraft/world/level/material/Fluid.java", """
                        package net.minecraft.world.level.material;
                        public abstract class Fluid {
                            protected Fluid(Properties properties) {}
                            public net.minecraft.resources.ResourceKey<net.minecraft.world.item.Item> getBucket() { return null; }
                            public static final class Properties {
                                public static Properties of() { return new Properties(); }
                                public Properties bucketItem(net.minecraft.resources.ResourceKey<net.minecraft.world.item.Item> key) { return this; }
                                public Properties explosionResistance(float resistance) { return this; }
                            }
                        }
                        """)
                .add("net/minecraftforge/fluids/ForgeFlowingFluid.java", """
                        package net.minecraftforge.fluids;
                        import java.util.function.Supplier;
                        public class ForgeFlowingFluid extends net.minecraft.world.level.material.Fluid {
                            // Forge 67's constructor asks for the bucket before a subclass has its fields.
                            public ForgeFlowingFluid(net.minecraft.world.level.material.Fluid.Properties settings, Properties forge) {
                                super(settings);
                                getBucket();
                            }
                            public static class Properties {
                                public Properties(Supplier<?> fluidType) {}
                                public Properties block(Supplier<?> block) { return this; }
                                public Properties slopeFindDistance(int distance) { return this; }
                                public Properties levelDecreasePerBlock(int decrease) { return this; }
                                public Properties explosionResistance(float resistance) { return this; }
                                public Properties tickRate(int rate) { return this; }
                            }
                        }
                        """)
                .add("net/minecraftforge/registries/RegistryObject.java", """
                        package net.minecraftforge.registries;
                        public class RegistryObject<T> implements java.util.function.Supplier<T> {
                            public net.minecraft.resources.ResourceKey<T> getKey() { return null; }
                            public T get() { return null; }
                        }
                        """);
    }

    /** Stand-ins for 26.4's sound sets on Forge 67, and a small sound type with the rebuilt one's contract. */
    private static ForgeHostStandIns soundHost() {
        return new ForgeHostStandIns()
                .add("com/retromod/legacyapi/minecraft/world/level/block/LegacySoundType.java", """
                        package com.retromod.legacyapi.minecraft.world.level.block;
                        import net.minecraft.resources.ResourceKey;
                        import net.minecraft.world.level.block.sounds.BlockSoundSet;
                        public class LegacySoundType {
                            public static final LegacySoundType EMPTY = new LegacySoundType(null);
                            private final ResourceKey<BlockSoundSet> key;
                            private LegacySoundType(ResourceKey<BlockSoundSet> key) { this.key = key; }
                            public static LegacySoundType named(String name) { return new LegacySoundType(new ResourceKey<>(name)); }
                            public static ResourceKey<BlockSoundSet> keyOf(LegacySoundType type) { return type.key; }
                            public static LegacySoundType forKey(ResourceKey<BlockSoundSet> key) { return new LegacySoundType(key); }
                        }
                        """)
                .add("net/minecraft/resources/ResourceKey.java", "package net.minecraft.resources; public record ResourceKey<T>(String id) {}")
                .add("net/minecraft/world/level/block/sounds/BlockSoundSet.java", """
                        package net.minecraft.world.level.block.sounds;
                        public record BlockSoundSet(String name) {
                            public static final BlockSoundSet EMPTY = new BlockSoundSet("empty");
                            @Override public String toString() { return name; }
                        }
                        """)
                .add("net/minecraft/core/Holder.java", """
                        package net.minecraft.core;
                        import net.minecraft.resources.ResourceKey;
                        public interface Holder<T> {
                            T value();
                            java.util.Optional<ResourceKey<T>> unwrapKey();
                            class Reference<T> implements Holder<T> {
                                private final ResourceKey<T> key;
                                private final T value;
                                public Reference(ResourceKey<T> key, T value) { this.key = key; this.value = value; }
                                public T value() { return value; }
                                public java.util.Optional<ResourceKey<T>> unwrapKey() { return java.util.Optional.of(key); }
                            }
                        }
                        """)
                .add("net/minecraft/core/HolderLookup.java", """
                        package net.minecraft.core;
                        public interface HolderLookup {
                            interface RegistryLookup<T> {
                                java.util.Optional<Holder.Reference<T>> get(net.minecraft.resources.ResourceKey<T> key);
                            }
                        }
                        """)
                .add("net/minecraft/core/RegistryAccess.java", """
                        package net.minecraft.core;
                        public interface RegistryAccess {
                            <T> HolderLookup.RegistryLookup<T> lookupOrThrow(net.minecraft.resources.ResourceKey<?> registry);
                        }
                        """)
                .add("net/minecraft/core/registries/Registries.java", """
                        package net.minecraft.core.registries;
                        public final class Registries {
                            public static final net.minecraft.resources.ResourceKey<Object> BLOCK_SOUND_SET =
                                    new net.minecraft.resources.ResourceKey<>("block_sound_set");
                        }
                        """)
                .add("net/minecraft/world/level/LevelReader.java",
                        "package net.minecraft.world.level; public interface LevelReader { net.minecraft.core.RegistryAccess registryAccess(); }")
                .add("net/minecraft/world/level/block/state/BlockState.java",
                        "package net.minecraft.world.level.block.state; public class BlockState {}")
                .add("net/minecraft/core/BlockPos.java", "package net.minecraft.core; public class BlockPos {}")
                .add("net/minecraft/world/entity/Entity.java", "package net.minecraft.world.entity; public class Entity {}")
                .add("net/minecraftforge/common/extensions/IForgeBlock.java",
                        "package net.minecraftforge.common.extensions; public interface IForgeBlock {}")
                .add("net/minecraftforge/common/extensions/IForgeBlockState.java",
                        "package net.minecraftforge.common.extensions; public interface IForgeBlockState {}")
                .add("testmod/WoolLevel.java", """
                        package testmod;
                        import java.util.Optional;
                        import net.minecraft.core.*;
                        import net.minecraft.resources.ResourceKey;
                        import net.minecraft.world.level.block.sounds.BlockSoundSet;
                        // A level whose sound set registry holds wool alone.
                        public class WoolLevel implements net.minecraft.world.level.LevelReader {
                            public RegistryAccess registryAccess() {
                                return new RegistryAccess() {
                                    @SuppressWarnings("unchecked")
                                    public <T> HolderLookup.RegistryLookup<T> lookupOrThrow(ResourceKey<?> registry) {
                                        return key -> key.id().equals("wool")
                                                ? Optional.of(new Holder.Reference<>(key, (T) new BlockSoundSet("wool"))) : Optional.empty();
                                    }
                                };
                            }
                        }
                        """);
    }

    /**
     * Stand-ins for a Forge 67 client: a mod's bus group, the register event Forge posts per registry, 26.4's client
     * registry keys, and the private sprite set registration, whose interface Forge's access transformer makes public.
     */
    private static ForgeHostStandIns clientHost() {
        return new ForgeHostStandIns()
                .add("net/minecraft/client/Minecraft.java", "package net.minecraft.client; public class Minecraft {}")
                .add("net/minecraft/resources/Identifier.java", """
                        package net.minecraft.resources;
                        public record Identifier(String path) { @Override public String toString() { return path; } }
                        """)
                .add("net/minecraft/resources/ResourceKey.java", """
                        package net.minecraft.resources;
                        public record ResourceKey<T>(Identifier identifier) {
                            public static <T> ResourceKey<T> of(String path) { return new ResourceKey<>(new Identifier(path)); }
                        }
                        """)
                .add("net/minecraft/core/Registry.java", """
                        package net.minecraft.core;
                        import java.util.Optional;
                        import net.minecraft.resources.ResourceKey;
                        public interface Registry<T> {
                            Optional<ResourceKey<T>> getResourceKey(T value);
                            // A registry that holds the values whose names are given, each under its name.
                            static <T> DefaultedRegistry<T> holding(String... names) {
                                java.util.Set<String> held = java.util.Set.of(names);
                                return value -> held.contains(String.valueOf(value))
                                        ? Optional.of(ResourceKey.of(String.valueOf(value))) : Optional.empty();
                            }
                        }
                        """)
                .add("net/minecraft/core/DefaultedRegistry.java",
                        "package net.minecraft.core; public interface DefaultedRegistry<T> extends Registry<T> {}")
                .add("net/minecraft/core/WritableRegistry.java",
                        "package net.minecraft.core; public interface WritableRegistry<T> extends Registry<T> {}")
                .add("net/minecraft/core/registries/BuiltInRegistries.java", """
                        package net.minecraft.core.registries;
                        import net.minecraft.core.*;
                        public final class BuiltInRegistries {
                            public static final DefaultedRegistry<Object> ENTITY_TYPE = Registry.holding("pig");
                            public static final Registry<Object> BLOCK_ENTITY_TYPE = Registry.holding("chest");
                            public static final Registry<Object> PARTICLE_TYPE = Registry.holding("flame", "spark");
                        }
                        """)
                .add("net/minecraft/client/core/registries/ClientRegistries.java", """
                        package net.minecraft.client.core.registries;
                        import net.minecraft.resources.ResourceKey;
                        public final class ClientRegistries {
                            public static final ResourceKey<Object> ENTITY_RENDERER = ResourceKey.of("entity_renderer");
                            public static final ResourceKey<Object> BLOCK_ENTITY_RENDERER = ResourceKey.of("block_entity_renderer");
                            public static final ResourceKey<Object> PARTICLE_PROVIDER = ResourceKey.of("particle_provider");
                        }
                        """)
                .add("net/minecraft/world/entity/Entity.java", "package net.minecraft.world.entity; public class Entity {}")
                .add("net/minecraft/world/entity/EntityType.java", """
                        package net.minecraft.world.entity;
                        public class EntityType<T> {
                            private final String name;
                            public EntityType(String name) { this.name = name; }
                            @Override public String toString() { return name; }
                        }
                        """)
                .add("net/minecraft/world/level/block/entity/BlockEntity.java",
                        "package net.minecraft.world.level.block.entity; public class BlockEntity {}")
                .add("net/minecraft/world/level/block/entity/BlockEntityType.java", """
                        package net.minecraft.world.level.block.entity;
                        public class BlockEntityType<T> {
                            private final String name;
                            public BlockEntityType(String name) { this.name = name; }
                            @Override public String toString() { return name; }
                        }
                        """)
                .add("net/minecraft/core/particles/ParticleOptions.java",
                        "package net.minecraft.core.particles; public interface ParticleOptions {}")
                .add("net/minecraft/core/particles/ParticleType.java", """
                        package net.minecraft.core.particles;
                        public class ParticleType<T extends ParticleOptions> {
                            private final String name;
                            public ParticleType(String name) { this.name = name; }
                            @Override public String toString() { return name; }
                        }
                        """)
                .add("net/minecraft/client/renderer/entity/EntityRendererProvider.java",
                        "package net.minecraft.client.renderer.entity; public interface EntityRendererProvider<T> {}")
                .add("net/minecraft/client/renderer/blockentity/BlockEntityRendererProvider.java",
                        "package net.minecraft.client.renderer.blockentity; public interface BlockEntityRendererProvider<T, S> {}")
                .add("net/minecraft/client/particle/ParticleProvider.java",
                        "package net.minecraft.client.particle; public interface ParticleProvider<T> {}")
                .add("net/minecraft/client/particle/ParticleResources.java", """
                        package net.minecraft.client.particle;
                        import net.minecraft.core.particles.*;
                        public class ParticleResources {
                            public static final java.util.List<String> SPRITE_SETS = new java.util.ArrayList<>();
                            public interface SpriteParticleRegistration<T extends ParticleOptions> {}
                            private static <T extends ParticleOptions> void register(net.minecraft.core.WritableRegistry<ParticleProvider<?>> registry,
                                    ParticleType<T> type, SpriteParticleRegistration<T> registration) {
                                SPRITE_SETS.add(registry + " " + type + " " + registration);
                            }
                        }
                        """)
                .add("net/minecraftforge/eventbus/internal/Event.java", "package net.minecraftforge.eventbus.internal; public interface Event {}")
                .add("net/minecraftforge/eventbus/api/event/MutableEvent.java",
                        "package net.minecraftforge.eventbus.api.event; public abstract class MutableEvent implements net.minecraftforge.eventbus.internal.Event {}")
                .add("net/minecraftforge/eventbus/api/listener/EventListener.java",
                        "package net.minecraftforge.eventbus.api.listener; public interface EventListener {}")
                .add("net/minecraftforge/eventbus/api/bus/BusGroup.java",
                        "package net.minecraftforge.eventbus.api.bus; public interface BusGroup {}")
                .add("net/minecraftforge/eventbus/api/bus/EventBus.java", """
                        package net.minecraftforge.eventbus.api.bus;
                        import java.util.function.Consumer;
                        import net.minecraftforge.eventbus.api.listener.EventListener;
                        import net.minecraftforge.eventbus.internal.Event;
                        public interface EventBus<T extends Event> {
                            EventListener addListener(Consumer<T> listener);
                            boolean post(T event);
                            static <T extends Event> EventBus<T> create(Class<T> type) { return new Simple<>(); }
                            // Calls each listener in the order it was added.
                            final class Simple<T extends Event> implements EventBus<T> {
                                public final java.util.List<Consumer<T>> listeners = new java.util.ArrayList<>();
                                public EventListener addListener(Consumer<T> listener) { listeners.add(listener); return null; }
                                public boolean post(T event) { listeners.forEach(listener -> listener.accept(event)); return false; }
                            }
                        }
                        """)
                .add("net/minecraftforge/fml/ModContainer.java", """
                        package net.minecraftforge.fml;
                        public abstract class ModContainer {
                            private final net.minecraftforge.eventbus.api.bus.BusGroup group = new net.minecraftforge.eventbus.api.bus.BusGroup() {};
                            public net.minecraftforge.eventbus.api.bus.BusGroup getModBusGroup() { return group; }
                        }
                        """)
                .add("net/minecraftforge/fml/TestContainer.java",
                        "package net.minecraftforge.fml; public class TestContainer extends ModContainer {}")
                .add("net/minecraftforge/fml/ActiveModContainer.java", """
                        package net.minecraftforge.fml;
                        public final class ActiveModContainer {
                            private static ModContainer active;
                            public static void set(ModContainer container) { active = container; }
                            public static ModContainer get() { return active; }
                        }
                        """)
                .add("net/minecraftforge/registries/RegisterEvent.java", """
                        package net.minecraftforge.registries;
                        import java.util.function.Supplier;
                        import net.minecraft.resources.*;
                        import net.minecraftforge.eventbus.api.bus.*;
                        // One event per registry, posted on each mod's group; register records what lands where.
                        public class RegisterEvent extends net.minecraftforge.eventbus.api.event.MutableEvent {
                            public static final java.util.Map<BusGroup, EventBus<RegisterEvent>> BUSES = new java.util.LinkedHashMap<>();
                            public static final java.util.List<String> REGISTERED = new java.util.ArrayList<>();
                            private static final net.minecraft.core.WritableRegistry<Object> VANILLA = new net.minecraft.core.WritableRegistry<>() {
                                public java.util.Optional<ResourceKey<Object>> getResourceKey(Object value) { return java.util.Optional.empty(); }
                                @Override public String toString() { return "vanilla"; }
                            };
                            private final ResourceKey<?> registry;
                            RegisterEvent(ResourceKey<?> registry) { this.registry = registry; }
                            public static EventBus<RegisterEvent> getBus(BusGroup group) {
                                return BUSES.computeIfAbsent(group, unused -> EventBus.create(RegisterEvent.class));
                            }
                            public ResourceKey<?> getRegistryKey() { return registry; }
                            public net.minecraft.core.Registry<?> getVanillaRegistry() { return VANILLA; }
                            public <T> void register(ResourceKey<?> key, Identifier id, Supplier<T> value) {
                                REGISTERED.add(key.identifier() + " " + id + " " + value.get());
                            }
                            public static void fire(BusGroup group, ResourceKey<?> registry) {
                                EventBus<RegisterEvent> bus = BUSES.get(group);
                                if (bus != null) bus.post(new RegisterEvent(registry));
                            }
                        }
                        """)
                .add("testmod/Types.java", """
                        package testmod;
                        import net.minecraft.core.particles.ParticleType;
                        // The types an old mod registers renderers and particles for; GHOST is in no registry.
                        public final class Types {
                            public static final Object PIG = new net.minecraft.world.entity.EntityType<>("pig");
                            public static final Object GHOST = new net.minecraft.world.entity.EntityType<>("ghost");
                            public static final Object CHEST = new net.minecraft.world.level.block.entity.BlockEntityType<>("chest");
                            public static final Object FLAME = new ParticleType<>("flame");
                            public static final Object SPARK = new ParticleType<>("spark");
                            public static final Object BLOCK_REGISTRY = net.minecraft.resources.ResourceKey.of("block");
                        }
                        """)
                .add("testmod/Providers.java", """
                        package testmod;
                        // The old mod's renderers and particle providers, named for the assertions.
                        public final class Providers {
                            public static final Object PIG = new net.minecraft.client.renderer.entity.EntityRendererProvider<>() {
                                @Override public String toString() { return "pig renderer"; }
                            };
                            public static final Object CHEST = new net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider<>() {
                                @Override public String toString() { return "chest renderer"; }
                            };
                            public static final Object FLAME = new net.minecraft.client.particle.ParticleProvider<>() {
                                @Override public String toString() { return "flame provider"; }
                            };
                            public static final Object SPARK = new net.minecraft.client.particle.ParticleResources.SpriteParticleRegistration<>() {
                                @Override public String toString() { return "spark sprites"; }
                            };
                        }
                        """);
    }

    // A class of Retromod's own, as its jar carries it.
    private static byte[] retromodClass(String name) throws Exception {
        try (java.io.InputStream in = LegacyForge264BridgeTest.class.getClassLoader().getResourceAsStream(name + ".class")) {
            assertNotNull(in, name + " is on the test classpath");
            return in.readAllBytes();
        }
    }

    // Every class in a translated jar, by internal name.
    private static Map<String, byte[]> classesOf(Path jarPath) throws Exception {
        Map<String, byte[]> classes = new HashMap<>();
        try (JarFile jar = new JarFile(jarPath.toFile())) {
            for (JarEntry entry : java.util.Collections.list(jar.entries())) {
                String name = entry.getName();
                if (name.endsWith(".class")) classes.put(name.substring(0, name.length() - ".class".length()), jar.getInputStream(entry).readAllBytes());
            }
        }
        return classes;
    }

    // The binary name of the translated class whose internal name ends with {@code suffix}, as an embedded copy is renamed.
    private static String translatedName(Map<String, byte[]> classes, String suffix) {
        return classes.keySet().stream().filter(name -> name.endsWith(suffix)).findFirst()
                .orElseThrow(() -> new AssertionError("the translated jar carries " + suffix + ": " + classes.keySet()))
                .replace('/', '.');
    }

    // The one public static method of that name, called with one argument.
    private static Object callStatic(Class<?> owner, String name, Object argument) throws Exception {
        for (Method method : owner.getMethods()) {
            if (method.getName().equals(name) && method.getParameterCount() == 1) return method.invoke(null, argument);
        }
        throw new AssertionError(owner.getName() + " has no " + name);
    }

    // A public method of the receiver's class by name and argument count, as an old listener calls the event it gets.
    private static void invoke(Object receiver, String name, Object... arguments) {
        try {
            for (Method method : receiver.getClass().getMethods()) {
                if (method.getName().equals(name) && method.getParameterCount() == arguments.length) {
                    method.invoke(receiver, arguments);
                    return;
                }
            }
        } catch (ReflectiveOperationException failed) {
            throw new AssertionError(name + " failed", failed);
        }
        throw new AssertionError(receiver.getClass().getName() + " has no " + name);
    }

    private static Object field(Class<?> owner, String name) {
        try {
            return owner.getField(name).get(null);
        } catch (ReflectiveOperationException missing) {
            throw new AssertionError(owner.getName() + "." + name, missing);
        }
    }

    private static Object call(Class<?> owner, String name) throws Exception {
        Method method = owner.getMethod(name);
        return method.invoke(null);
    }

    private static List<String> calls(ClassNode node) {
        List<String> calls = new ArrayList<>();
        for (MethodNode method : node.methods) {
            for (AbstractInsnNode insn : method.instructions) {
                if (insn instanceof MethodInsnNode call) calls.add(call.owner + "." + call.name + call.desc);
                // A virtual call that can reach a mod's override goes through the dispatch guard, which names the helper.
                if (insn instanceof org.objectweb.asm.tree.InvokeDynamicInsnNode site && site.bsmArgs.length > 0
                        && site.bsmArgs[0] instanceof org.objectweb.asm.Handle helper) {
                    calls.add(helper.getOwner() + "." + helper.getName() + helper.getDesc());
                }
            }
        }
        return calls;
    }

    private static ClassNode node(byte[] bytes) {
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        return node;
    }

    // A host class with the given methods, as {name, desc} pairs.
    private static ClassNode node(String name, String... methods) {
        ClassNode node = new ClassNode();
        node.name = name;
        node.superName = "java/lang/Object";
        for (int i = 0; i + 1 < methods.length; i += 2) {
            node.methods.add(new MethodNode(ACC_PUBLIC | ACC_STATIC, methods[i], methods[i + 1], null, null));
        }
        return node;
    }

    private static byte[] modsToml(String built) {
        String loader = built.equals("1.20.1") ? "47" : "52";
        String next = built.equals("1.20.1") ? "1.20.2" : "1.21.2";
        return ("modLoader=\"javafml\"\nloaderVersion=\"[" + loader + ",)\"\nlicense=\"MIT\"\n[[mods]]\nmodId=\"examplemod\"\n"
                + "version=\"1.0.0\"\n[[dependencies.examplemod]]\nmodId=\"minecraft\"\nmandatory=true\n"
                + "versionRange=\"[" + built + "," + next + ")\"\nordering=\"NONE\"\nside=\"BOTH\"\n").getBytes(StandardCharsets.UTF_8);
    }
}
