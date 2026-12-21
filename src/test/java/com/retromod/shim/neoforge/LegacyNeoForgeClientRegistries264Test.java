/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.neoforge;

import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import com.retromod.shim.forge.ModConstructorHooks;
import com.retromod.util.McReflect;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import static com.retromod.shim.neoforge.LegacyNeoForgeClientRegistries264.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.objectweb.asm.Opcodes.*;

/** On NeoForge 26.4, old particle, renderer and menu screen events resolve to stand-ins posted while the client registries fill. */
class LegacyNeoForgeClientRegistries264Test {

    static final String HANDLERS = "mod/ClientSetup";
    static final String PARTICLE_TYPE = "net/minecraft/core/particles/ParticleType";
    static final String SPRITE_REGISTRATION = "net/minecraft/client/particle/ParticleResources$SpriteParticleRegistration";
    static final String PROVIDER = "net/minecraft/client/particle/ParticleProvider";
    static final String ENTITY_TYPE = "net/minecraft/world/entity/EntityType";
    static final String ENTITY_RENDERER = "net/minecraft/client/renderer/entity/EntityRendererProvider";
    static final String BLOCK_ENTITY_TYPE = "net/minecraft/world/level/block/entity/BlockEntityType";
    static final String BLOCK_ENTITY_RENDERER = "net/minecraft/client/renderer/blockentity/BlockEntityRendererProvider";
    static final String MENU_TYPE = "net/minecraft/world/inventory/MenuType";
    static final String SCREEN_CONSTRUCTOR = "net/minecraft/client/gui/screens/MenuScreens$ScreenConstructor";
    static final String MOD_BUS_EVENT = "net/neoforged/fml/event/IModBusEvent";
    static final String BASE = ROOT + "LegacyRegistryEvent";
    // NeoForge calls validateProfiles itself after posting the event; 26.4 checks profiles in its own profile event.
    static final List<String> NOT_REBUILT = List.of("RegisterDebugEntriesEvent.validateProfiles");

    private final RetromodTransformer transformer = RetromodTransformer.getInstance();
    private final String savedTarget = RetromodVersion.TARGET_MC_VERSION;
    private final boolean savedForge = McReflect.isForceForge();
    private final boolean savedNeoForge = McReflect.isForceNeoForge();

    @BeforeEach
    void neoForgeTarget() {
        McReflect.setForceForge(false);
        McReflect.setForceNeoForge(true);
        transformer.clearRedirectsForTesting();
    }

    @AfterEach
    void restore() {
        RetromodVersion.TARGET_MC_VERSION = savedTarget;
        McReflect.setForceForge(savedForge);
        McReflect.setForceNeoForge(savedNeoForge);
        transformer.setModSourceVersion(null);
        transformer.clearRedirectsForTesting();
    }

    @Test
    @DisplayName("The NeoForge 26.4 shim sends every old event, under NeoForge's and Forge's names, to its stand-in")
    void theShimRebuildsTheEventsOn264() {
        RetromodVersion.TARGET_MC_VERSION = "26.4";
        new NeoForge_26_3_to_26_4().registerRedirects(transformer);
        Map<String, String> redirects = transformer.getClassRedirects();
        for (Map.Entry<String, String> event : EVENTS.entrySet()) {
            assertEquals(event.getValue(), redirects.get(NEO_EVENT + event.getKey()), event.getKey());
            assertEquals(event.getValue(), redirects.get(FORGE_EVENT + event.getKey()), "Forge's " + event.getKey());
            assertTrue(transformer.getSyntheticClasses().containsKey(event.getValue()), event.getValue() + " is embedded");
        }
        assertTrue(transformer.getSyntheticClasses().containsKey(INSTALLER), "the installer is embedded");
    }

    @Test
    @DisplayName("NeoForge 26.3, which still posts the old events, Forge, and a 26.3 target keep the old names")
    void otherHostsKeepTheOldNames() {
        RetromodVersion.TARGET_MC_VERSION = "26.4";
        register(transformer, host(Map.of(ANCHOR, new ClassNode(), NEO_EVENT + "RegisterParticleProvidersEvent", new ClassNode())));
        assertNull(transformer.getClassRedirects().get(NEO_EVENT + "RegisterParticleProvidersEvent"), "a host with the old event");

        register(transformer, host(Map.of(ANCHOR, new ClassNode(), CLIENT_REGISTRIES, registries("PARTICLE_PROVIDER"))));
        assertNull(transformer.getClassRedirects().get(NEO_EVENT + "RegisterParticleProvidersEvent"),
                "a host whose client registries lack the renderer and menu screen ones");

        RetromodVersion.TARGET_MC_VERSION = "26.3";
        register(transformer, host(Map.of()));
        assertNull(transformer.getClassRedirects().get(NEO_EVENT + "RegisterParticleProvidersEvent"), "offline, NeoForge 26.3");

        RetromodVersion.TARGET_MC_VERSION = "26.4";
        McReflect.setForceNeoForge(false);
        McReflect.setForceForge(true);
        register(transformer, host(Map.of()));
        assertNull(transformer.getClassRedirects().get(NEO_EVENT + "RegisterParticleProvidersEvent"), "a Forge host");
    }

    @Test
    @DisplayName("A NeoForge 26.4 client, a dedicated server without client classes and an offline 26.4 target take the bridge")
    void neoForge264HostsTakeTheBridge() {
        RetromodVersion.TARGET_MC_VERSION = "26.4";
        assertTrue(hostTakesBridge(host(Map.of(ANCHOR, new ClassNode(), CLIENT_REGISTRIES,
                registries("PARTICLE_PROVIDER", "ENTITY_RENDERER", "BLOCK_ENTITY_RENDERER", "MENU_SCREEN")))), "a client");
        assertTrue(hostTakesBridge(host(Map.of(ANCHOR, new ClassNode()))), "a dedicated server");
        assertTrue(hostTakesBridge(host(Map.of())), "offline");
    }

    @Test
    @DisplayName("The real NeoForge 26.4 jars fill client registries, and NeoForge 26.3 still posts the old events")
    void realNeoForgeJars() throws IOException {
        Path work = Path.of(System.getProperty("user.home"), "Development/Minecraft/RetroMod/.retromod-work/issuetest/v264");
        Path neo263 = work.resolve("h263neo/neoforge-26.3.0.43-beta-universal.jar");
        Path neo264 = work.resolve("h264neo/neoforge-26.4.0.0-beta-universal.jar");
        Path client264 = work.resolve("h264neo/client-26.4.jar");
        Assumptions.assumeTrue(Files.isRegularFile(neo263) && Files.isRegularFile(neo264) && Files.isRegularFile(client264),
                "no NeoForge 26.3 and 26.4 host jars");
        RetromodVersion.TARGET_MC_VERSION = "26.3";
        try (ZipFile neo = new ZipFile(neo263.toFile())) {
            assertFalse(hostTakesBridge(jarHost(neo)), "NeoForge 26.3");
        }
        RetromodVersion.TARGET_MC_VERSION = "26.4";
        try (ZipFile neo = new ZipFile(neo264.toFile()); ZipFile client = new ZipFile(client264.toFile())) {
            assertTrue(hostTakesBridge(jarHost(neo, client)), "NeoForge 26.4");
        }
    }

    @Test
    @DisplayName("Every public method of each removed NeoForge 26.3 event has a stand-in method with the same descriptor")
    void standInsMatchTheRealOldEvents() throws IOException {
        Path neo263 = Path.of(System.getProperty("user.home"),
                "Development/Minecraft/RetroMod/.retromod-work/issuetest/v264/h263neo/neoforge-26.3.0.43-beta-universal.jar");
        Assumptions.assumeTrue(Files.isRegularFile(neo263), "no NeoForge 26.3 host jar");
        RetromodVersion.TARGET_MC_VERSION = "26.4";
        new NeoForge_26_3_to_26_4().registerRedirects(transformer);
        try (ZipFile neo = new ZipFile(neo263.toFile())) {
            for (Map.Entry<String, String> event : EVENTS.entrySet()) {
                ClassNode old = jarHost(neo).apply(NEO_EVENT + event.getKey());
                assertNotNull(old, event.getKey() + " is in NeoForge 26.3");
                assertModBusEvent(event.getValue());
                for (MethodNode method : old.methods) {
                    boolean api = (method.access & ACC_PUBLIC) != 0 && (method.access & ACC_STATIC) == 0 && !method.name.equals("<init>");
                    String simple = event.getKey().substring(event.getKey().lastIndexOf('$') + 1);
                    if (!api || NOT_REBUILT.contains(simple + "." + method.name)) continue;
                    assertDeclares(event.getValue() + "." + method.name + method.desc);
                }
            }
        }
    }

    @Test
    @DisplayName("Old handlers and their calls name the stand-ins, and each stand-in has the old method and is a mod-bus event")
    void oldHandlersTakeTheStandIns() {
        RetromodVersion.TARGET_MC_VERSION = "26.4";
        register(transformer, host(Map.of()));
        transformer.setModSourceVersion("1.21.1");
        ClassNode out = node(transformer.transformClass(handlers(HANDLERS, NEO_EVENT), HANDLERS + ".class"));

        assertEquals("(L" + PARTICLES + ";)V", method(out, "onParticles").desc);
        assertEquals(List.of(PARTICLES + ".registerSpriteSet(L" + PARTICLE_TYPE + ";L" + SPRITE_REGISTRATION + ";)V",
                PARTICLES + ".registerSpecial(L" + PARTICLE_TYPE + ";L" + PROVIDER + ";)V"), calls(method(out, "onParticles")));
        assertEquals("(L" + RENDERERS + ";)V", method(out, "onRenderers").desc);
        assertEquals(List.of(RENDERERS + ".registerEntityRenderer(L" + ENTITY_TYPE + ";L" + ENTITY_RENDERER + ";)V",
                RENDERERS + ".registerBlockEntityRenderer(L" + BLOCK_ENTITY_TYPE + ";L" + BLOCK_ENTITY_RENDERER + ";)V"),
                calls(method(out, "onRenderers")));
        assertEquals("(L" + MENU_SCREENS + ";)V", method(out, "onMenuScreens").desc);
        assertEquals(List.of(MENU_SCREENS + ".register(L" + MENU_TYPE + ";L" + SCREEN_CONSTRUCTOR + ";)V"),
                calls(method(out, "onMenuScreens")));

        // The stand-ins answer the exact calls the old handlers make.
        for (String call : calls(method(out, "onParticles"))) assertDeclares(call);
        for (String call : calls(method(out, "onRenderers"))) assertDeclares(call);
        for (String call : calls(method(out, "onMenuScreens"))) assertDeclares(call);
    }

    @Test
    @DisplayName("A Forge 1.20.1 mod's particle and renderer events reach the same stand-ins")
    void forgeNamesTakeTheStandIns() {
        RetromodVersion.TARGET_MC_VERSION = "26.4";
        register(transformer, host(Map.of()));
        transformer.setModSourceVersion("1.20.1");
        String forge = "mod/ForgeClientSetup";
        ClassNode out = node(transformer.transformClass(handlers(forge, FORGE_EVENT), forge + ".class"));
        assertEquals("(L" + PARTICLES + ";)V", method(out, "onParticles").desc);
        assertEquals("(L" + RENDERERS + ";)V", method(out, "onRenderers").desc);
    }

    @Test
    @DisplayName("Each @Mod constructor of a jar naming an old event installs the post; a longer class name does not count")
    void constructorsInstallThePost() {
        RetromodVersion.TARGET_MC_VERSION = "26.4";
        register(transformer, host(Map.of()));
        byte[] mod = LegacyNeoForgeColorBridgeTest.modClass("mod/ClientMod", "clientmod");
        ModConstructorHooks.JarHooks hooks = ModConstructorHooks.forJar(transformer, List.of(mod, handlers(HANDLERS, NEO_EVENT)));
        assertNotNull(hooks);
        List<String> installs = new ArrayList<>();
        for (MethodNode method : node(hooks.apply(mod)).methods) {
            if (!method.name.equals("<init>")) continue;
            for (AbstractInsnNode insn : method.instructions) {
                if (insn instanceof MethodInsnNode call && call.name.equals("install")) installs.add(call.owner);
            }
        }
        assertEquals(List.of(INSTALLER), installs);

        assertNotNull(plan(Map.of("mod/Renderers", classNaming("mod/Renderers", FORGE_EVENT + "EntityRenderersEvent$RegisterRenderers")),
                Map.of()), "a Forge mod's renderer event");
        assertNull(plan(Map.of("mod/Layers", classNaming("mod/Layers", NEO_EVENT + "EntityRenderersEvent$RegisterLayerDefinitions")),
                Map.of()), "the layer event NeoForge 26.4 kept");
        assertNull(plan(Map.of("mod/Longer", classNaming("mod/Longer", NEO_EVENT + "RegisterMenuScreensEventX")), Map.of()),
                "a longer class name");
    }

    // ---- helpers ----

    private void assertDeclares(String call) {
        String owner = call.substring(0, call.indexOf('.'));
        String member = call.substring(call.indexOf('.') + 1);
        byte[] bytes = transformer.getSyntheticClasses().get(owner);
        assertNotNull(bytes, owner + " is embedded");
        ClassNode standIn = node(bytes);
        assertModBusEvent(owner);
        assertTrue(standIn.methods.stream().anyMatch(m -> (m.name + m.desc).equals(member) && (m.access & ACC_PUBLIC) != 0),
                owner + " declares " + member);
    }

    // Every stand-in extends the shared base, which is NeoForge's event and a mod-bus event.
    private void assertModBusEvent(String standIn) {
        ClassNode node = node(transformer.getSyntheticClasses().get(standIn));
        assertEquals(BASE, node.superName, standIn);
        ClassNode base = node(transformer.getSyntheticClasses().get(BASE));
        assertEquals("net/neoforged/bus/api/Event", base.superName, BASE);
        assertTrue(base.interfaces.contains(MOD_BUS_EVENT), BASE + " is a mod-bus event");
    }

    static Function<String, ClassNode> host(Map<String, ClassNode> present) {
        return present::get;
    }

    static ClassNode registries(String... fields) {
        ClassNode node = new ClassNode();
        node.name = CLIENT_REGISTRIES;
        for (String field : fields) {
            node.fields.add(new FieldNode(ACC_PUBLIC | ACC_STATIC | ACC_FINAL, field, "Lnet/minecraft/resources/ResourceKey;", null, null));
        }
        return node;
    }

    private static Function<String, ClassNode> jarHost(ZipFile... jars) {
        Map<String, ClassNode> cache = new HashMap<>();
        return name -> cache.computeIfAbsent(name, key -> {
            for (ZipFile jar : jars) {
                ZipEntry entry = jar.getEntry(key + ".class");
                if (entry == null) continue;
                try (InputStream in = jar.getInputStream(entry)) {
                    return node(in.readAllBytes());
                } catch (IOException unreadable) {
                    return null;
                }
            }
            return null;
        });
    }

    static ClassNode node(byte[] bytes) {
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        return node;
    }

    static MethodNode method(ClassNode node, String name) {
        return node.methods.stream().filter(m -> m.name.equals(name)).findFirst().orElseThrow(() -> new AssertionError(name));
    }

    static List<String> calls(MethodNode method) {
        List<String> found = new ArrayList<>();
        for (AbstractInsnNode insn : method.instructions) {
            if (insn instanceof MethodInsnNode call) found.add(call.owner + "." + call.name + call.desc);
        }
        return found;
    }

    // A class whose constant pool names each of the given classes.
    private static byte[] classNaming(String name, String... named) {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V17, ACC_PUBLIC | ACC_SUPER, name, null, "java/lang/Object", null);
        MethodVisitor mv = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "names", "()V", null, null);
        mv.visitCode();
        for (String type : named) {
            mv.visitLdcInsn(Type.getObjectType(type));
            mv.visitInsn(POP);
        }
        mv.visitInsn(RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    /** Old client setup handlers as mods write them, under one loader's event package. */
    static byte[] handlers(String name, String events) {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V17, ACC_PUBLIC | ACC_SUPER, name, null, "java/lang/Object", null);
        String particles = events + "RegisterParticleProvidersEvent";
        handler(cw, "onParticles", particles,
                new String[] {"registerSpriteSet", "(L" + PARTICLE_TYPE + ";L" + SPRITE_REGISTRATION + ";)V"},
                new String[] {"registerSpecial", "(L" + PARTICLE_TYPE + ";L" + PROVIDER + ";)V"});
        handler(cw, "onRenderers", events + "EntityRenderersEvent$RegisterRenderers",
                new String[] {"registerEntityRenderer", "(L" + ENTITY_TYPE + ";L" + ENTITY_RENDERER + ";)V"},
                new String[] {"registerBlockEntityRenderer", "(L" + BLOCK_ENTITY_TYPE + ";L" + BLOCK_ENTITY_RENDERER + ";)V"});
        handler(cw, "onMenuScreens", events + "RegisterMenuScreensEvent",
                new String[] {"register", "(L" + MENU_TYPE + ";L" + SCREEN_CONSTRUCTOR + ";)V"});
        cw.visitEnd();
        return cw.toByteArray();
    }

    // A @SubscribeEvent method that calls each registration with null arguments.
    private static void handler(ClassWriter cw, String name, String event, String[]... registrations) {
        MethodVisitor mv = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, name, "(L" + event + ";)V", null, null);
        mv.visitAnnotation("Lnet/neoforged/bus/api/SubscribeEvent;", true).visitEnd();
        mv.visitCode();
        for (String[] registration : registrations) {
            mv.visitVarInsn(ALOAD, 0);
            mv.visitInsn(ACONST_NULL);
            mv.visitInsn(ACONST_NULL);
            mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, event, registration[0], registration[1], false);
        }
        mv.visitInsn(RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }
}
