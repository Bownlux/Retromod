/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.mixin;

import com.retromod.core.ClassResourceInspector;
import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** Real client mixins of mods built for 26.1.2, translated for a 26.4.1 Fabric host and checked against its client jar. */
class ClientMixinRepairs2641Test {

    private static final Path WORK = Path.of(System.getProperty("user.home"), "Development/Minecraft/RetroMod/.retromod-work");
    private static final Path CLIENT = WORK.resolve("poc-changedb/jars/client-26.4.1.jar");
    private static final Path CORPUS = WORK.resolve("poc-changedb/corpus/dl");
    private static final String SHADOW = "Lorg/spongepowered/asm/mixin/Shadow;";
    private static final String MIXIN = "Lorg/spongepowered/asm/mixin/Mixin;";
    private static final String HUD = "net/minecraft/client/gui/Hud";
    private static final String CONTROLIFY = "dev/isxander/controlify/mixins/feature/";
    private static final String ZOOMIFY_HUD = "dev/isxander/zoomify/mixins/zoom/secondary/HudMixin";
    private static final Path CLIENT_263 = WORK.resolve("issuetest/v264/jars/client-26.3.jar");

    @Test
    @DisplayName("Better Mount HUD's mixin moves to Hud with its food redirect taking a Hud receiver")
    void betterMountHudMovesWithItsReceiver() throws Exception {
        Map<String, byte[]> out = translate("bettermounthud-1.3.0.jar");
        ClassNode mixin = node(out.get("me/lortseam/bettermounthud/mixin/GuiMixin.class"));
        assertEquals(HUD, soleTarget(mixin));
        MethodNode food = method(mixin, "bettermounthud$alwaysRenderFood");
        assertEquals("(L" + HUD + ";Lnet/minecraft/world/entity/LivingEntity;)I", food.desc,
                "Mixin wants the redirected call's own owner as the first parameter");
        assertEquals(List.of(), assertResolvesOnHost(mixin), "every hook finds its method");
    }

    @Test
    @DisplayName("Zoomify's hide-the-HUD wrap moves to Hud on 26.3, where the HUD still takes the frame timer")
    void zoomifyHudWrapMovesToHudOn263() throws Exception {
        Map<String, byte[]> out = translate("zoomify-2.17.2+mc26.1.2-universal.jar", CLIENT_263, "26.3");
        ClassNode mixin = node(out.get(ZOOMIFY_HUD + ".class"));
        assertEquals(HUD, soleTarget(mixin));
        MethodNode wrap = method(mixin, "preventHudRender");
        assertEquals(List.of("extractRenderState"), list(value(wrapMethod(wrap), "method")),
                "Gui's own extractRenderState takes other arguments, and Hud has one method of that name");
        assertEquals(List.of(), assertResolvesOnHost(mixin, CLIENT_263), "every hook finds its method");
    }

    @Test
    @DisplayName("On 26.4.1 Zoomify's wrap moves to Hud but keeps its timer when YACL, the library its code reaches, is not indexed")
    void zoomifyHudWrapKeepsItsShapeWhereTheLinkCheckDeclines() throws Exception {
        Map<String, byte[]> out = translate("zoomify-2.17.2+mc26.1.2-universal.jar");
        ClassNode mixin = node(out.get(ZOOMIFY_HUD + ".class"));
        assertEquals(HUD, soleTarget(mixin));
        MethodNode wrap = method(mixin, "preventHudRender");
        assertEquals("(Lnet/minecraft/client/gui/GuiGraphicsExtractor;Lnet/minecraft/client/DeltaTracker;"
                + "Lcom/llamalad7/mixinextras/injector/wrapoperation/Operation;)V", wrap.desc,
                "ZoomifySettings extends YACL's JsonFileCodecConfig, from another jar, so the woken wrap stays as written");
    }

    @Test
    @DisplayName("With YACL indexed as the library Zoomify requires, Zoomify's wrap takes 26.4.1's Hud.extractRenderState")
    void zoomifyHudWrapTakesTheNewShapeWithItsRequiredLibrary() throws Exception {
        Path yacl = CORPUS.resolve("yet_another_config_lib_v3-3.9.12+26.1-fabric.jar");
        assumeTrue(Files.isRegularFile(yacl), yacl + " is local test material");
        Map<String, byte[]> out = translate("zoomify-2.17.2+mc26.1.2-universal.jar", CLIENT, "26.4.1", List.of(yacl));
        ClassNode mixin = node(out.get(ZOOMIFY_HUD + ".class"));
        assertEquals(HUD, soleTarget(mixin));
        MethodNode wrap = method(mixin, "preventHudRender");
        assertEquals("(Lnet/minecraft/client/gui/GuiGraphicsExtractor;"
                + "Lcom/llamalad7/mixinextras/injector/wrapoperation/Operation;)V", wrap.desc,
                "Hud.extractRenderState takes the extractor alone, and the wrap keeps its Operation after it");
        MethodNode selected = selected((String) list(value(wrapMethod(wrap), "method")).get(0), hostClass(CLIENT, HUD));
        assertNotNull(selected, "the wrap selects one Hud method");
        assertEquals("extractRenderState(Lnet/minecraft/client/gui/GuiGraphicsExtractor;)V", selected.name + selected.desc);
        assertEquals(List.of(), assertResolvesOnHost(mixin), "every hook finds its method");

        // The same index without YACL leaves the wrap as written, and the check names the library it has no copy of.
        Map<String, byte[]> without = translate("zoomify-2.17.2+mc26.1.2-universal.jar", CLIENT, "26.4.1", List.of());
        assertEquals("(Lnet/minecraft/client/gui/GuiGraphicsExtractor;Lnet/minecraft/client/DeltaTracker;"
                + "Lcom/llamalad7/mixinextras/injector/wrapoperation/Operation;)V",
                method(node(without.get(ZOOMIFY_HUD + ".class")), "preventHudRender").desc);
    }

    @Test
    @DisplayName("GlitchCore's HUD events move to Hud, firing with the Gui that holds it and the frame timer 26.4 no longer passes")
    void glitchCoreHudEventsMoveToHud() throws Exception {
        Map<String, byte[]> out = translate("GlitchCore-fabric-26.1.2-26.1.2.0.2.jar");
        ClassNode mixin = node(out.get("glitchcore/fabric/mixin/client/MixinGui.class"));
        assertEquals(HUD, soleTarget(mixin));
        String extractor = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;";
        String callback = "Lorg/spongepowered/asm/mixin/injection/callback/CallbackInfo;";
        MethodNode start = method(mixin, "onExtractRenderState");
        assertEquals("(" + extractor + callback + ")V", start.desc, "Hud.extractRenderState takes the extractor alone");
        assertTrue(calls(start, "Minecraft", "getDeltaTracker"), "the timer the handler keeps is Minecraft's own, which 26.3 passed");
        for (String handler : List.of("onExtractCameraOverlays", "onExtractFoodLevel", "onBeginRenderAir")) {
            MethodNode code = method(mixin, handler);
            for (AbstractInsnNode insn : code.instructions) {
                assertTrue(!(insn instanceof org.objectweb.asm.tree.TypeInsnNode cast) || !cast.desc.equals("net/minecraft/client/gui/Gui"),
                        handler + " no longer casts the Hud to Gui");
            }
            assertTrue(reads(code, "net/minecraft/client/Minecraft", "gui"), handler + " passes the Gui that holds this Hud");
        }
        assertEquals(List.of(), assertResolvesOnHost(mixin), "every hook finds its method");
    }

    @Test
    @DisplayName("Controlify's container screen mixin applies: its outside-click shadow takes 26.4's form, its item actions a bridge")
    void controlifyContainerScreenMixin() throws Exception {
        Map<String, byte[]> out = translate("controlify-4.1.0+mc26.1.2-universal.jar");
        ClassNode mixin = node(out.get(CONTROLIFY + "screenop/impl/container/AbstractContainerScreenMixin.class"));
        assertEquals("net/minecraft/client/gui/screens/inventory/AbstractContainerScreen", soleTarget(mixin));
        MethodNode outside = mixinMethod(mixin, "hasClickedOutside", "(DD)Z");
        assertNotNull(annotation(outside.visibleAnnotations, outside.invisibleAnnotations, SHADOW),
                "the old (DDII) shadow now shadows 26.4's test, which reads the screen's own position");
        for (AbstractInsnNode insn : method(mixin, "controlify$hasClickedOutside").instructions) {
            if (insn instanceof MethodInsnNode call && call.name.equals("hasClickedOutside")) {
                assertEquals("(DD)Z", call.desc, "the call drops the position it passed, which was the screen's own");
            }
        }
        assertTrue(mixin.fields.stream().noneMatch(field -> field.name.equals("itemSlotMouseActions")),
                "the removed list is no longer shadowed");
        assertTrue(calls(method(mixin, "controlify$handleItemSlotActions"), "LegacyContainerSlots", "itemSlotMouseActions"),
                "the handler reads the hovered slot widget's action through the bridge");
        assertEquals(List.of("mouseScrolled"), assertResolvesOnHost(mixin),
                "only the scroll hook is skipped: 26.4 container screens leave scrolling to their slot widgets");
    }

    @Test
    @DisplayName("Controlify's pause screen mixin applies, reading the disconnect button 26.4 no longer keeps in a field")
    void controlifyPauseScreenMixin() throws Exception {
        Map<String, byte[]> out = translate("controlify-4.1.0+mc26.1.2-universal.jar");
        ClassNode mixin = node(out.get(CONTROLIFY + "screenop/impl/outofgame/PauseScreenMixin.class"));
        assertTrue(mixin.fields.isEmpty(), "the disconnectButton shadow is gone");
        assertTrue(calls(method(mixin, "controlify$getDisconnectButton"), "LegacyPauseScreen", "disconnectButton"));
        assertEquals(List.of(), assertResolvesOnHost(mixin));
    }

    @Test
    @DisplayName("Visuality's amethyst sparkle mixin moves onto AbstractCrystalClusterBlock, which 26.4's clusters extend")
    void visualityAmethystMixinRebases() throws Exception {
        Map<String, byte[]> out = translate("visuality-0.7.13+26.1.jar");
        ClassNode mixin = node(out.get("visuality/mixin/AmethystClusterMixin.class"));
        String crystal = "net/minecraft/world/level/block/AbstractCrystalClusterBlock";
        assertEquals(crystal, mixin.superName, "Mixin wants a superclass that is an ancestor of AmethystClusterBlock");
        MethodNode tick = mixinMethod(mixin, "animateTick", "(Lnet/minecraft/world/level/block/state/BlockState;"
                + "Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/util/RandomSource;)V");
        for (AbstractInsnNode insn : tick.instructions) {
            if (insn instanceof MethodInsnNode call && call.getOpcode() == org.objectweb.asm.Opcodes.INVOKESPECIAL) {
                assertEquals(crystal, call.owner, "super.animateTick still reaches Block's, now through the new superclass");
            }
        }
        assertEquals(List.of(), assertResolvesOnHost(mixin), "every hook finds its method");
    }

    @Test
    @DisplayName("Visuality's slime particle hook follows Slime.tick up to AbstractCubeMob, for slimes only, and the size shadow goes")
    void visualitySlimeHookMovesToTheCubeMob() throws Exception {
        Map<String, byte[]> out = translate("visuality-0.7.13+26.1.jar");
        String slime = "net/minecraft/world/entity/monster/cubemob/Slime";
        ClassNode old = node(out.get("visuality/mixin/SlimeEntityMixin.class"));
        assertEquals(slime, soleTarget(old));
        assertTrue(old.fields.isEmpty(), "ID_SIZE is AbstractCubeMob's, so the shadow Mixin cannot find on Slime is gone");
        assertTrue(reads(method(old, "spawnSlimeParticle"), "net/minecraft/world/entity/monster/cubemob/AbstractCubeMob", "ID_SIZE"));
        assertEquals(List.of(), assertResolvesOnHost(old), "the old mixin applies as what is left");
        ClassNode moved = node(out.get("visuality/mixin/SlimeEntityMixinRetromodMoved.class"));
        assertEquals("net/minecraft/world/entity/monster/cubemob/AbstractCubeMob", soleTarget(moved));
        MethodNode particle = method(moved, "addParticle");
        boolean guarded = false;
        for (AbstractInsnNode insn : particle.instructions) {
            if (insn instanceof org.objectweb.asm.tree.TypeInsnNode type && type.getOpcode() == org.objectweb.asm.Opcodes.INSTANCEOF
                    && type.desc.equals(slime)) {
                guarded = true;
            }
        }
        assertTrue(guarded, "a magma cube's particle is spawned as written; only a slime's goes to Visuality");
        assertEquals(List.of(), assertResolvesOnHost(moved), "the redirect finds Level.addParticle in AbstractCubeMob.tick");
        String config = new String(out.get("visuality.mixins.json"), StandardCharsets.UTF_8);
        assertTrue(config.contains("\"SlimeEntityMixinRetromodMoved\""), "the config lists the new mixin");
    }

    // ---- the real path ----

    /** The jar's entries after the Fabric path translates a mod built for 26.1.2 for a 26.4.1 host. */
    static Map<String, byte[]> translate(String jarName) throws Exception {
        return translate(jarName, CLIENT, "26.4.1");
    }

    /** The jar's entries after the Fabric path translates a mod built for 26.1.2 for the host {@code client} is. */
    static Map<String, byte[]> translate(String jarName, Path client, String hostVersion) throws Exception {
        return translate(jarName, client, hostVersion, null);
    }

    /** As above, with {@code libraries} indexed beside the mod, as a batch or mods/ holds them; null indexes none. */
    static Map<String, byte[]> translate(String jarName, Path client, String hostVersion, List<Path> libraries)
            throws Exception {
        Path jar = CORPUS.resolve(jarName);
        assumeTrue(Files.isRegularFile(jar) && Files.isRegularFile(client), jar + " and " + client + " are local test material");
        Map<String, byte[]> entries = MixinRelocationsTest.entries(Files.readAllBytes(jar));
        String target = RetromodVersion.TARGET_MC_VERSION;
        RetromodTransformer t = MixinRelocationsTest.transformerOn(client);
        ClassLoader previousHost = ClassResourceInspector.offlineHost();
        try (URLClassLoader hostJar = new URLClassLoader(new URL[] {client.toUri().toURL()}, null)) {
            // The passes that read the host's code see the client, as the CLI's --host-jar shows it.
            ClassResourceInspector.setOfflineHost(hostJar);
            RetromodVersion.TARGET_MC_VERSION = hostVersion;
            registerChain(t, "26.1.2", hostVersion);
            t.setModSourceVersion("26.1.2");
            // The libraries are linked for the mod as every path links them: after its source jar is known.
            if (libraries != null) {
                t.setModSourceJar(jar);
                com.retromod.core.SyntheticLibraries index = com.retromod.core.SyntheticLibraries.create();
                libraries.forEach(index::add);
                t.setLinkedLibraries(index);
            }
            Map<String, byte[]> classes = new LinkedHashMap<>();
            for (Map.Entry<String, byte[]> entry : entries.entrySet()) {
                String name = entry.getKey();
                if (name.endsWith(".class")) classes.put(name.substring(0, name.length() - 6), entry.getValue());
            }
            MixinCompatibilityTransformer mixins = new MixinCompatibilityTransformer(t);
            try (var scope = t.pushJarClassBytesProvider(classes::get);
                    var shared = RetromodTransformer.getInstance().pushJarClassBytesProvider(classes::get)) {
                for (Map.Entry<String, byte[]> entry : classes.entrySet()) {
                    if (!new String(entry.getValue(), StandardCharsets.ISO_8859_1).contains(MIXIN)) continue;
                    byte[] data = mixins.transformMixinClass(entry.getValue());
                    data = t.transformClass(data, entry.getKey() + ".class");
                    entries.put(entry.getKey() + ".class", mixins.applyPostRemapRepairs(data));
                }
            }
            return MixinRelocationsTest.entries(MixinRelocations.applyToJarBytes(MixinRelocationsTest.jarOf(entries), t));
        } finally {
            t.clearLinkedLibraries();
            RetromodVersion.TARGET_MC_VERSION = target;
            ClassResourceInspector.setOfflineHost(previousHost);
        }
    }

    /** Registers each step of the Fabric chain from {@code source} to {@code host}, as the game and the CLI do. */
    private static void registerChain(RetromodTransformer t, String source, String host) {
        com.retromod.shim.ShimRegistry registry = new com.retromod.shim.ShimRegistry();
        java.util.ServiceLoader.load(com.retromod.core.VersionShim.class).forEach(registry::register);
        for (com.retromod.core.VersionShim shim : registry.findShimChain("fabric", source, host)) {
            try (var step = t.registeringStep(shim)) {
                shim.registerRedirects(t);
            }
        }
    }

    // ---- the host check ----

    /** Asserts the mixin's shadows, selectors and points resolve on the 26.4.1 client; returns the skipped require 0 selectors. */
    static List<String> assertResolvesOnHost(ClassNode mixin) throws IOException {
        return assertResolvesOnHost(mixin, CLIENT);
    }

    /** As above, against the client jar {@code client}. */
    static List<String> assertResolvesOnHost(ClassNode mixin, Path client) throws IOException {
        List<String> skipped = new ArrayList<>();
        String target = soleTarget(mixin);
        ClassNode host = hostClass(client, target);
        assertNotNull(host, target + " is in " + client.getFileName());
        for (FieldNode field : mixin.fields) {
            if (annotation(field.visibleAnnotations, field.invisibleAnnotations, SHADOW) == null) continue;
            assertTrue(hasField(host, field.name, field.desc), mixin.name + " shadows " + target + "." + field.name + ":" + field.desc);
        }
        for (MethodNode method : mixin.methods) {
            if (annotation(method.visibleAnnotations, method.invisibleAnnotations, SHADOW) != null) {
                assertNotNull(hostMethod(host, method.name, method.desc),
                        mixin.name + " shadows " + target + "." + method.name + method.desc);
            }
            for (AnnotationNode injector : injectors(method)) {
                List<MethodNode> selected = new ArrayList<>();
                for (Object selector : list(value(injector, "method"))) {
                    MethodNode found = selected((String) selector, host);
                    if (found == null && Integer.valueOf(0).equals(value(injector, "require"))) {
                        skipped.add((String) selector);
                        continue;
                    }
                    assertNotNull(found, method.name + " selects " + selector + " on " + target);
                    selected.add(found);
                }
                for (AnnotationNode point : points(injector)) {
                    if (!(value(point, "target") instanceof String reference)) continue;
                    for (MethodNode inside : selected) {
                        assertTrue(contains(inside, reference), method.name + " points at " + reference + " inside "
                                + target + "." + inside.name + inside.desc);
                    }
                }
            }
        }
        return skipped;
    }

    private static MethodNode selected(String selector, ClassNode host) {
        int paren = selector.indexOf('(');
        String name = paren < 0 ? selector : selector.substring(0, paren);
        String desc = paren < 0 ? null : selector.substring(paren);
        MethodNode match = null;
        for (MethodNode method : host.methods) {
            if (!method.name.equals(name) || (desc != null && !method.desc.equals(desc))) continue;
            // A bare name must not be ambiguous, or Mixin's choice is not proven.
            if (match != null) return null;
            match = method;
        }
        return match;
    }

    /** Whether the method's code holds the call or field access {@code Lowner;name(desc)} or {@code Lowner;name:desc}. */
    private static boolean contains(MethodNode method, String reference) {
        // Mixin also reads owner.name(desc), the form remap = false mixins often write.
        int paren = reference.indexOf('(');
        int semicolon = reference.indexOf(';');
        boolean qualified = reference.startsWith("L") && semicolon > 0 && (paren < 0 || semicolon < paren);
        int dot = qualified ? -1 : reference.lastIndexOf('.', paren < 0 ? reference.length() : paren);
        String owner = qualified ? reference.substring(1, semicolon) : reference.substring(0, dot);
        String member = qualified ? reference.substring(semicolon + 1) : reference.substring(dot + 1);
        for (AbstractInsnNode insn : method.instructions) {
            if (insn instanceof MethodInsnNode call && call.owner.equals(owner) && member.equals(call.name + call.desc)) return true;
            if (insn instanceof FieldInsnNode access && access.owner.equals(owner)
                    && member.equals(access.name + ":" + access.desc)) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasField(ClassNode host, String name, String desc) {
        for (FieldNode field : host.fields) if (field.name.equals(name) && field.desc.equals(desc)) return true;
        return false;
    }

    private static MethodNode hostMethod(ClassNode host, String name, String desc) {
        for (MethodNode method : host.methods) if (method.name.equals(name) && method.desc.equals(desc)) return method;
        return null;
    }

    private static final Map<String, ClassNode> HOST_CLASSES = new HashMap<>();

    /** A class of the client jar with its code, or null. */
    static synchronized ClassNode hostClass(Path client, String name) throws IOException {
        String key = client + "!" + name;
        if (HOST_CLASSES.containsKey(key)) return HOST_CLASSES.get(key);
        ClassNode node = null;
        try (ZipFile zip = new ZipFile(client.toFile())) {
            ZipEntry entry = zip.getEntry(name + ".class");
            if (entry != null) {
                try (InputStream in = zip.getInputStream(entry)) {
                    node = new ClassNode();
                    new ClassReader(in.readAllBytes()).accept(node, 0);
                }
            }
        }
        HOST_CLASSES.put(key, node);
        return node;
    }

    // ---- small readers ----

    static ClassNode node(byte[] bytes) {
        assertNotNull(bytes, "the class is in the translated jar");
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        return node;
    }

    static MethodNode mixinMethod(ClassNode owner, String name, String desc) {
        for (MethodNode method : owner.methods) if (method.name.equals(name) && method.desc.equals(desc)) return method;
        throw new AssertionError(owner.name + " has no method " + name + desc);
    }

    /** Whether the method calls a static method {@code name} of a class whose simple name is {@code simpleOwner}. */
    static boolean calls(MethodNode method, String simpleOwner, String name) {
        for (AbstractInsnNode insn : method.instructions) {
            if (insn instanceof MethodInsnNode call && call.name.equals(name) && call.owner.endsWith("/" + simpleOwner)) return true;
        }
        return false;
    }

    static boolean reads(MethodNode method, String owner, String field) {
        for (AbstractInsnNode insn : method.instructions) {
            if (insn instanceof FieldInsnNode access && access.owner.equals(owner) && access.name.equals(field)) return true;
        }
        return false;
    }

    static MethodNode method(ClassNode owner, String name) {
        for (MethodNode method : owner.methods) if (method.name.equals(name)) return method;
        throw new AssertionError(owner.name + " has no method " + name);
    }

    static String soleTarget(ClassNode mixin) {
        AnnotationNode annotation = annotation(mixin.visibleAnnotations, mixin.invisibleAnnotations, MIXIN);
        assertNotNull(annotation, mixin.name + " is a mixin");
        List<String> targets = new ArrayList<>();
        for (Object type : list(value(annotation, "value"))) targets.add(((Type) type).getInternalName());
        for (Object name : list(value(annotation, "targets"))) targets.add(((String) name).replace('.', '/'));
        assertEquals(1, targets.size(), mixin.name + " has one target");
        return targets.get(0);
    }

    private static List<AnnotationNode> injectors(MethodNode method) {
        List<AnnotationNode> found = new ArrayList<>();
        for (List<AnnotationNode> annotations : List.of(nonNull(method.visibleAnnotations), nonNull(method.invisibleAnnotations))) {
            for (AnnotationNode annotation : annotations) {
                boolean injector = annotation.desc.startsWith("Lorg/spongepowered/asm/mixin/injection/")
                        || annotation.desc.startsWith("Lcom/llamalad7/mixinextras/injector/");
                if (injector && value(annotation, "method") != null) found.add(annotation);
            }
        }
        return found;
    }

    private static List<AnnotationNode> points(AnnotationNode injector) {
        List<AnnotationNode> points = new ArrayList<>();
        Object at = value(injector, "at");
        if (at instanceof AnnotationNode single) points.add(single);
        for (Object entry : list(at)) if (entry instanceof AnnotationNode node) points.add(node);
        return points;
    }

    private static AnnotationNode wrapMethod(MethodNode handler) {
        AnnotationNode wrap = annotation(handler.visibleAnnotations, handler.invisibleAnnotations,
                "Lcom/llamalad7/mixinextras/injector/wrapmethod/WrapMethod;");
        assertNotNull(wrap, handler.name + " is a WrapMethod handler");
        return wrap;
    }

    static AnnotationNode annotation(List<AnnotationNode> visible, List<AnnotationNode> invisible, String desc) {
        for (List<AnnotationNode> annotations : List.of(nonNull(visible), nonNull(invisible))) {
            for (AnnotationNode annotation : annotations) if (annotation.desc.equals(desc)) return annotation;
        }
        return null;
    }

    static Object value(AnnotationNode annotation, String key) {
        if (annotation.values == null) return null;
        for (int i = 0; i + 1 < annotation.values.size(); i += 2) {
            if (key.equals(annotation.values.get(i))) return annotation.values.get(i + 1);
        }
        return null;
    }

    private static List<?> list(Object value) {
        return value instanceof List<?> list ? list : List.of();
    }

    private static <T> List<T> nonNull(List<T> list) {
        return list == null ? List.of() : list;
    }
}
