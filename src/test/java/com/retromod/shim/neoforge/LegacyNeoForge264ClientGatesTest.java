/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.neoforge;

import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import com.retromod.shim.common.RebuiltApiClasses;
import com.retromod.util.McReflect;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import static org.junit.jupiter.api.Assertions.*;

/** The color, item renderer and HUD overlay bridges carry on to NeoForge 26.4, and its registry repairs reach old calls. */
class LegacyNeoForge264ClientGatesTest {

    private static final String CLIENT_REGISTRIES = "net/minecraft/client/core/registries/ClientRegistries";
    private static final String EXTRACTOR = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;";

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
    @DisplayName("The color bridge takes NeoForge 26.4, which adds item tint types to a client registry")
    void colorsOn264() {
        RetromodVersion.TARGET_MC_VERSION = "26.4";
        String blockTints = LegacyNeoForgeColorBridge.BLOCK_TINT_SOURCES;
        assertTrue(LegacyNeoForgeColorBridge.hostTakesBridge(host(Map.of(LegacyNeoForgeColorBridge.ANCHOR, plain(),
                blockTints, plain(), CLIENT_REGISTRIES, registries("ITEM_TINT_SOURCE_TYPE")))), "NeoForge 26.4");
        assertFalse(LegacyNeoForgeColorBridge.hostTakesBridge(host(Map.of(LegacyNeoForgeColorBridge.ANCHOR, plain(),
                blockTints, plain(), CLIENT_REGISTRIES, registries("DEBUG_SCREEN_ENTRY")))), "client registries without item tints");
        // A dedicated server has NeoForge's block tint event but no client class, so the version decides there.
        Map<String, ClassNode> server = Map.of(LegacyNeoForgeColorBridge.ANCHOR, plain(), blockTints, plain());
        assertTrue(LegacyNeoForgeColorBridge.hostTakesBridge(host(server)), "a NeoForge 26.4 server, by version");
        RetromodVersion.TARGET_MC_VERSION = "26.3";
        assertFalse(LegacyNeoForgeColorBridge.hostTakesBridge(host(server)), "a 26.3 server still posts the item tint event, so that shape is refused");
    }

    @Test
    @DisplayName("The item renderer bridge takes NeoForge 26.4, which adds item model types to a client registry")
    void itemRenderersOn264() {
        RetromodVersion.TARGET_MC_VERSION = "26.4";
        MethodNode bake = new MethodNode(Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, "bake",
                LegacyNeoForgeItemRendererBridge.BAKE_DESC, null, null);
        ClassNode unbaked = plain();
        unbaked.methods.add(bake);
        Map<String, ClassNode> client = Map.of(LegacyNeoForgeItemRendererBridge.ANCHOR, plain(),
                LegacyNeoForgeItemRendererBridge.NEO_EXTENSIONS, plain(), LegacyNeoForgeItemRendererBridge.UNBAKED, unbaked,
                CLIENT_REGISTRIES, registries("ITEM_MODEL_TYPE"));
        assertTrue(LegacyNeoForgeItemRendererBridge.hostTakesBridge(host(client)), "a NeoForge 26.4 client");
        assertTrue(LegacyNeoForgeItemRendererBridge.hostTakesBridge(host(Map.of(LegacyNeoForgeItemRendererBridge.ANCHOR, plain(),
                LegacyNeoForgeItemRendererBridge.NEO_EXTENSIONS, plain()))), "a NeoForge 26.4 server, by version");
        assertFalse(LegacyNeoForgeItemRendererBridge.hostTakesBridge(host(Map.of(LegacyNeoForgeItemRendererBridge.ANCHOR, plain(),
                LegacyNeoForgeItemRendererBridge.NEO_EXTENSIONS, plain(), LegacyNeoForgeItemRendererBridge.UNBAKED, unbaked,
                CLIENT_REGISTRIES, registries("DEBUG_SCREEN_ENTRY")))), "client registries without item model types");

        RetromodVersion.TARGET_MC_VERSION = "26.3";
        assertFalse(LegacyNeoForgeItemRendererBridge.hostTakesBridge(host(Map.of(LegacyNeoForgeItemRendererBridge.ANCHOR, plain(),
                LegacyNeoForgeItemRendererBridge.NEO_EXTENSIONS, plain()))), "a 26.3 server without the item model event");
    }

    @Test
    @DisplayName("The HUD overlay bridge takes NeoForge 26.4's layer, which dropped the delta tracker, and the rebuilt layer has both shapes")
    void overlaysOn264() {
        ClassNode register = plain();
        register.methods.add(new MethodNode(Opcodes.ACC_PUBLIC, "registerAbove", "(Lnet/minecraft/resources/Identifier;"
                + "Lnet/minecraft/resources/Identifier;L" + LegacyNeoForgeGuiOverlayBridge.GUI_LAYER + ";)V", null, null));
        ClassNode layer = plain();
        layer.methods.add(new MethodNode(Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, "render", "(" + EXTRACTOR + ")V", null, null));
        assertTrue(LegacyNeoForgeGuiOverlayBridge.hostHasLayers(register, layer), "NeoForge 26.4's GuiLayer");

        LegacyNeoForgeGuiOverlayBridge.register(transformer, name -> name.equals(LegacyNeoForgeGuiOverlayBridge.REGISTER) ? register
                : name.equals(LegacyNeoForgeGuiOverlayBridge.GUI_LAYER) ? layer : null);
        String layerClass = LegacyNeoForgeGuiOverlayBridge.ROOT + "LegacyOverlayLayer";
        ClassNode rebuilt = node(transformer.getSyntheticClasses().get(layerClass));
        assertTrue(rebuilt.interfaces.contains(LegacyNeoForgeGuiOverlayBridge.GUI_LAYER));
        Set<String> renders = new HashSet<>();
        for (MethodNode method : rebuilt.methods) {
            if (method.name.equals("render")) renders.add(method.desc);
        }
        assertEquals(Set.of("(" + EXTRACTOR + ")V", "(" + EXTRACTOR + "Lnet/minecraft/client/DeltaTracker;)V"), renders,
                "one layer class answers NeoForge 26.1 to 26.3 and 26.4");
    }

    @Test
    @DisplayName("The real NeoForge 26.3 and 26.4 jars take the color, item renderer and overlay bridges")
    void realJars() throws IOException {
        Path work = Path.of(System.getProperty("user.home"), "Development/Minecraft/RetroMod/.retromod-work/issuetest/v264");
        for (String version : List.of("26.3", "26.4")) {
            String folder = version.equals("26.3") ? "h263neo" : "h264neo";
            Path neo = work.resolve(folder + "/neoforge-" + (version.equals("26.3") ? "26.3.0.43" : "26.4.0.0") + "-beta-universal.jar");
            Path client = work.resolve(folder + "/client-" + version + ".jar");
            Assumptions.assumeTrue(Files.isRegularFile(neo) && Files.isRegularFile(client), "no NeoForge " + version + " host jars");
            RetromodVersion.TARGET_MC_VERSION = version;
            try (ZipFile neoJar = new ZipFile(neo.toFile()); ZipFile clientJar = new ZipFile(client.toFile())) {
                Function<String, ClassNode> host = jarHost(neoJar, clientJar);
                assertTrue(LegacyNeoForgeColorBridge.hostTakesBridge(host), "colors on " + version);
                assertTrue(LegacyNeoForgeItemRendererBridge.hostTakesBridge(host), "item renderers on " + version);
                assertTrue(LegacyNeoForgeGuiOverlayBridge.hostHasLayers(host.apply(LegacyNeoForgeGuiOverlayBridge.REGISTER),
                        host.apply(LegacyNeoForgeGuiOverlayBridge.GUI_LAYER)), "overlays on " + version);
            }
        }
    }

    @Test
    @DisplayName("The rebuilt item tint and item model listeners name neither removed event, so they link on 26.4")
    void rebuiltListenersLinkOn264() {
        String root = RebuiltApiClasses.ROOT + "neoforge/client/";
        Map<String, String> removedByClass = Map.of(
                root + "color/LegacyColorEventPost", "net/neoforged/neoforge/client/event/RegisterColorHandlersEvent$ItemTintSources",
                root + "renderer/LegacyItemModelTypes", "net/neoforged/neoforge/client/event/RegisterItemModelsEvent");
        for (Map.Entry<String, String> entry : removedByClass.entrySet()) {
            ClassNode rebuilt = node(read(entry.getKey()));
            assertFalse(namesClass(rebuilt, entry.getValue()), entry.getKey() + " reaches " + entry.getValue() + " only by name");
        }
    }

    @Test
    @DisplayName("On 26.4, GameData's lookups, makeRegistry, getRegistry and the deferred sound types reach what replaced them")
    void registryRepairsOn264() {
        RetromodVersion.TARGET_MC_VERSION = "26.4";
        LegacyNeoForge264Bridge.register(transformer);
        String sound = LegacyNeoForge264Bridge.DEFERRED_SOUND_TYPE;
        assertEquals(sound, transformer.getClassRedirects().get("net/neoforged/neoforge/common/util/DeferredSoundType"));
        assertEquals(sound, transformer.getClassRedirects().get("net/minecraftforge/common/util/ForgeSoundType"));
        assertEquals(RebuiltApiClasses.ROOT + "minecraft/world/level/block/LegacySoundType",
                node(transformer.getSyntheticClasses().get(sound)).superName, "the deferred type is a rebuilt SoundType");
        assertTrue(transformer.getSyntheticClasses().containsKey(LegacyNeoForge264Bridge.MADE_REGISTRIES));

        ClassNode out = node(transformer.transformClass(oldRegistryCalls(), "mod/OldRegistries.class"));
        List<String> calls = calls(out);
        String manager = "net/neoforged/neoforge/registries/RegistryManager";
        assertTrue(calls.contains(manager + ".getBlockStateIDMap()Lnet/minecraft/core/IdMapper;"), calls.toString());
        assertTrue(calls.contains(manager + ".takeVanillaSnapshot()V"), calls.toString());
        assertTrue(calls.contains(LegacyNeoForge264Bridge.MADE_REGISTRIES + ".makeRegistry(L" + LegacyNeoForge264Bridge.DEFERRED_REGISTER
                + ";Ljava/util/function/Consumer;)Lnet/minecraft/core/Registry;"), calls.toString());
        assertTrue(calls.contains(LegacyNeoForge264Bridge.MADE_REGISTRIES + ".getRegistry(L" + LegacyNeoForge264Bridge.DEFERRED_REGISTER
                + ";)Ljava/util/function/Supplier;"), "Cobweb's getRegistry() reaches the rebuilt supplier: " + calls);
        ClassNode rebuilt = node(transformer.getSyntheticClasses().get(LegacyNeoForge264Bridge.MADE_REGISTRIES));
        assertTrue(rebuilt.methods.stream().anyMatch(m -> m.name.equals("getRegistry")
                && m.desc.equals("(L" + LegacyNeoForge264Bridge.DEFERRED_REGISTER + ";)Ljava/util/function/Supplier;")),
                "the rebuilt class declares the redirect's target");
    }

    @Test
    @DisplayName("On 26.4, the scroll event's old button checks read the mouse buttons the game keeps")
    void scrollButtonsOn264() {
        RetromodVersion.TARGET_MC_VERSION = "26.4";
        LegacyNeoForgeClient264.register(transformer);
        String scroll = "net/neoforged/neoforge/client/event/InputEvent$MouseScrollingEvent";
        org.objectweb.asm.ClassWriter cw = new org.objectweb.asm.ClassWriter(org.objectweb.asm.ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "mod/OldScroll", null, "java/lang/Object", null);
        var mv = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "onScroll", "(L" + scroll + ";)V", null, null);
        mv.visitCode();
        for (String button : List.of("Left", "Middle", "Right")) {
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, scroll, "is" + button + "Down", "()Z", false);
            mv.visitInsn(Opcodes.POP);
        }
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();

        List<String> calls = calls(node(transformer.transformClass(cw.toByteArray(), "mod/OldScroll.class")));
        String members = LegacyNeoForgeClient264.MEMBERS;
        assertEquals(List.of(members + ".scrollLeftDown(L" + scroll + ";)Z", members + ".scrollMiddleDown(L" + scroll + ";)Z",
                members + ".scrollRightDown(L" + scroll + ";)Z"), calls);
        ClassNode rebuilt = node(transformer.getSyntheticClasses().get(members));
        for (String button : List.of("Left", "Middle", "Right")) {
            assertTrue(rebuilt.methods.stream().anyMatch(m -> m.name.equals("scroll" + button + "Down")
                    && m.desc.equals("(L" + scroll + ";)Z")), "the rebuilt members answer is" + button + "Down");
        }
    }

    // ---- helpers ----

    private static byte[] oldRegistryCalls() {
        org.objectweb.asm.ClassWriter cw = new org.objectweb.asm.ClassWriter(org.objectweb.asm.ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "mod/OldRegistries", null, "java/lang/Object", null);
        var mv = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "setup",
                "(L" + LegacyNeoForge264Bridge.DEFERRED_REGISTER + ";)V", null, null);
        mv.visitCode();
        String gameData = "net/neoforged/neoforge/registries/GameData";
        mv.visitMethodInsn(Opcodes.INVOKESTATIC, gameData, "getBlockStateIDMap", "()Lnet/minecraft/core/IdMapper;", false);
        mv.visitInsn(Opcodes.POP);
        mv.visitMethodInsn(Opcodes.INVOKESTATIC, gameData, "vanillaSnapshot", "()V", false);
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitInsn(Opcodes.ACONST_NULL);
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, LegacyNeoForge264Bridge.DEFERRED_REGISTER, "makeRegistry",
                "(Ljava/util/function/Consumer;)Lnet/minecraft/core/Registry;", false);
        mv.visitInsn(Opcodes.POP);
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, LegacyNeoForge264Bridge.DEFERRED_REGISTER, "getRegistry",
                "()Ljava/util/function/Supplier;", false);
        mv.visitInsn(Opcodes.POP);
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static boolean namesClass(ClassNode node, String name) {
        for (MethodNode method : node.methods) {
            for (AbstractInsnNode insn : method.instructions) {
                if (insn instanceof LdcInsnNode ldc && ldc.cst instanceof Type type && type.getInternalName().equals(name)) return true;
                if (insn instanceof TypeInsnNode type && type.desc.equals(name)) return true;
                if (insn instanceof MethodInsnNode call && (call.owner.equals(name) || call.desc.contains("L" + name + ";"))) return true;
            }
            if (method.desc.contains("L" + name + ";")) return true;
        }
        return false;
    }

    private static byte[] read(String name) {
        try (InputStream in = LegacyNeoForge264ClientGatesTest.class.getClassLoader().getResourceAsStream(name + ".class")) {
            assertNotNull(in, name + " is on the test classpath");
            return in.readAllBytes();
        } catch (IOException e) {
            throw new AssertionError(name, e);
        }
    }

    private static List<String> calls(ClassNode node) {
        return node.methods.stream().flatMap(m -> java.util.stream.StreamSupport.stream(m.instructions.spliterator(), false))
                .filter(insn -> insn instanceof MethodInsnNode)
                .map(insn -> ((MethodInsnNode) insn).owner + "." + ((MethodInsnNode) insn).name + ((MethodInsnNode) insn).desc)
                .toList();
    }

    private static Function<String, ClassNode> host(Map<String, ClassNode> present) {
        return present::get;
    }

    private static ClassNode plain() {
        return new ClassNode();
    }

    private static ClassNode registries(String... fields) {
        ClassNode node = new ClassNode();
        node.name = CLIENT_REGISTRIES;
        for (String field : fields) {
            node.fields.add(new FieldNode(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC | Opcodes.ACC_FINAL, field,
                    "Lnet/minecraft/resources/ResourceKey;", null, null));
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

    private static ClassNode node(byte[] bytes) {
        assertNotNull(bytes);
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        return node;
    }
}
