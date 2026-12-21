/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.retromod.core.GameRegistration;
import com.retromod.core.MixinRefmapRemapper;
import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import com.retromod.core.VersionShim;
import com.retromod.embedder.ModVersionInfo;
import com.retromod.mixin.MixinCompatibilityTransformer;
import com.retromod.shim.OfflineRegistration;
import com.retromod.shim.ShimRegistry;
import com.retromod.util.McReflect;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.objectweb.asm.AnnotationVisitor;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.ServiceLoader;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.objectweb.asm.Opcodes.*;

/** A newer Yarn-built mod's selector stays its refmap key on every loader's path, while older mods keep the class moves. */
class YarnSelectorNamesTest {

    // language-reload 1.7.5 for 1.20.1: the search tooltip wrap, keyed in its refmap by the Yarn text.
    private static final String TOOLTIP_KEY = "Lnet/minecraft/item/ItemStack;getTooltip("
            + "Lnet/minecraft/entity/player/PlayerEntity;Lnet/minecraft/client/item/TooltipContext;)Ljava/util/List;";
    // A Yarn name only the polyfills move, which the 1.16.5 step never kept.
    private static final String CLAMP_KEY = "Lnet/minecraft/util/math/MathHelper;clamp(III)I";
    // Better Combat for Forge 1.20.1, an Architectury mod built with Yarn, whose searge refmap keys this selector.
    private static final String PLAYER = "net/minecraft/world/entity/player/Player";
    private static final String FORGE_MIXIN = "probe/PlayerEntityMixin";
    private static final String FORGE_KEY = "Lnet/minecraft/entity/player/PlayerEntity;getMainHandStack()"
            + "Lnet/minecraft/item/ItemStack;";
    private static final String FORGE_REFMAP = "{\"mappings\":{},\"data\":{\"searge\":{\"" + FORGE_MIXIN + "\":{\""
            + FORGE_KEY + "\":\"L" + PLAYER + ";m_21205_()Lnet/minecraft/world/item/ItemStack;\"}}}}";

    private final RetromodTransformer t = RetromodTransformer.getInstance();
    private final ShimRegistry registry = new ShimRegistry();
    private String savedHost;

    @BeforeEach
    void loadShims() {
        savedHost = RetromodVersion.TARGET_MC_VERSION;
        ServiceLoader.load(VersionShim.class).forEach(registry::register);
    }

    @AfterEach
    void reset() {
        t.setModSourceVersion(null);
        t.clearRedirectsForTesting();
        RetromodVersion.TARGET_MC_VERSION = savedHost;
        McReflect.setForceNeoForge(false);
    }

    @ParameterizedTest(name = "a 1.20.1 Yarn mod on Fabric {0}, translated offline")
    @ValueSource(strings = {"26.4", "26.3", "1.21.11", "1.21.1"})
    void theCliKeepsANewerModsYarnSelectors(String host) {
        registerCli("fabric", "1.20.1", host);

        assertEquals(TOOLTIP_KEY, atTarget(TOOLTIP_KEY),
                "ItemPolyfill's ItemStack move rewrote the key, so Mixin found no refmap entry and the wrap never applied");
        assertEquals(CLAMP_KEY, atTarget(CLAMP_KEY), "a Yarn name only a polyfill moves stays the refmap key too");
    }

    @ParameterizedTest(name = "a 1.20.1 Yarn mod in a Fabric {0} game")
    @ValueSource(strings = {"26.4", "1.21.1"})
    void theGameKeepsTheSameSelectors(String host) {
        RetromodVersion.TARGET_MC_VERSION = host;
        t.clearRedirectsForTesting();
        GameRegistration.register(t, "fabric", host);
        t.setModSourceVersion("1.20.1");

        assertEquals(TOOLTIP_KEY, atTarget(TOOLTIP_KEY), "the game registers the keep rule for every mod as the CLI does");
        assertEquals(CLAMP_KEY, atTarget(CLAMP_KEY), "the 1.16.5 step's own rule never covered MathHelper");
    }

    @ParameterizedTest(name = "an Architectury Forge 1.20.1 mod translated offline for {0} {1}")
    @CsvSource({"neoforge, 26.4", "neoforge, 26.3", "forge, 26.3", "forge, 1.21.1"})
    void theCliKeepsAnArchitecturyForgeModsYarnSelectors(String hostLoader, String host) {
        McReflect.setForceNeoForge("neoforge".equals(hostLoader));
        registerCli("forge", "1.20.1", host);

        assertEquals(FORGE_KEY, atTarget(playerMixin(FORGE_KEY)),
                "a polyfill's PlayerEntity move rewrote the key, so Mixin found no refmap entry and read a method 26.x lacks");
        JsonObject entries = JsonParser.parseString(MixinRefmapRemapper.remapForgeSelectorsWithRepairs(FORGE_REFMAP,
                new MixinCompatibilityTransformer(t)).json()).getAsJsonObject().getAsJsonObject("data")
                .getAsJsonObject("searge").getAsJsonObject(FORGE_MIXIN);
        assertEquals("L" + PLAYER + ";getMainHandItem()Lnet/minecraft/world/item/ItemStack;", entries.get(FORGE_KEY).getAsString(),
                "the refmap files the host method under the same key the annotation keeps");
    }

    @ParameterizedTest(name = "an Architectury Forge 1.20.1 mod in a {0} {1} game")
    @CsvSource({"neoforge, 26.4", "forge, 26.3"})
    void theForgeFamilyGamesKeepTheSameSelectors(String hostLoader, String host) {
        RetromodVersion.TARGET_MC_VERSION = host;
        McReflect.setForceNeoForge("neoforge".equals(hostLoader));
        t.clearRedirectsForTesting();
        GameRegistration.register(t, hostLoader, host);
        t.setModSourceVersion("1.20.1");

        assertEquals(FORGE_KEY, atTarget(playerMixin(FORGE_KEY)), "the game registers the keep rule for every mod as the CLI does");
    }

    @ParameterizedTest(name = "a Yarn selector that also names a Forge class, translated offline for NeoForge {0}")
    @ValueSource(strings = {"26.4", "26.3"})
    void aSelectorNamingAKeptClassKeepsEveryName(String host) {
        McReflect.setForceNeoForge(true);
        registerCli("forge", "1.20.1", host);
        // The Forge to NeoForge package move, which the batch registers once the host jar shows NeoForge's class.
        String extensions = "client/extensions/common/IClientBlockExtensions";
        t.registerClassRedirect("net/minecraftforge/" + extensions, "net/neoforged/neoforge/" + extensions);
        // Forgified Fabric API's particle tint hook: a Forge owner, which NeoForge moved, and a Yarn BlockState.
        String key = "Lnet/minecraftforge/" + extensions + ";of(Lnet/minecraft/block/BlockState;)Lnet/minecraftforge/"
                + extensions + ";";

        assertEquals(key, atTarget(playerMixin(key)),
                "moving only the Forge owner left text that is neither the refmap key nor a host method");
        String afterInt = key.replace("of(L", "of(IL");
        assertEquals(afterInt, atTarget(playerMixin(afterInt)), "a kept class after a primitive argument counts too");
        String mojang = key.replace("net/minecraft/block/BlockState", "net/minecraft/world/level/block/state/BlockState");
        assertTrue(atTarget(playerMixin(mojang)).startsWith("Lnet/neoforged/"), "a selector naming no kept class still moves");
    }

    @Test
    void aKeptSelectorStillRenamesItsIntermediaryIds() {
        registerCli("fabric", "1.20.1", "26.4");
        // reach-entity-attributes in FarmersDelight refabricated: a lambda Yarn leaves unnamed, with Yarn arguments.
        String desc = "(Lnet/minecraft/block/Block;Lnet/minecraft/entity/player/PlayerEntity;Lnet/minecraft/world/World;"
                + "Lnet/minecraft/util/math/BlockPos;)Ljava/lang/Boolean;";

        String out = atTarget("method_17696" + desc);

        assertTrue(out.endsWith(desc), "the Yarn arguments stay as the refmap key has them: " + out);
        assertFalse(out.startsWith("method_"), "the refmap pass renames the id in the key, so the text must follow: " + out);
    }

    @Test
    void aForge1165McpModStillTakesThePlayerMove() {
        McReflect.setForceNeoForge(true);
        registerCli("forge", "1.16.5", "26.4");

        assertTrue(atTarget(playerMixin(FORGE_KEY)).startsWith("L" + PLAYER + ";"),
                "MCP 1.16.5 names PlayerEntity too, and a mod built before 1.17 keeps the moves");
    }

    @Test
    void aModBuiltFor1165StillTakesTheMoves() {
        registerCli("fabric", "1.16.5", "26.4");

        assertTrue(atTarget(TOOLTIP_KEY).startsWith("Lnet/minecraft/world/item/ItemStack;"),
                "a mod built before 1.17 keeps the class moves, as the 1.16.5 step's own rule does");
    }

    @Test
    void aForge1122McpModStillTakesTheItemStackMove() {
        registerCli("forge", "1.12.2", "1.20.1");

        assertTrue(atTarget("Lnet/minecraft/item/ItemStack;getCount()I").startsWith("Lnet/minecraft/world/item/ItemStack;"),
                "MCP 1.12.2 shares the name, and a mod built before 1.17 keeps the moves");
    }

    @Test
    void aForge1122ModWhoseFileNameShowsANewerVersionStillTakesTheMoves(@TempDir Path dir) throws IOException {
        registerCli("forge", "1.12.2", "1.20.1");
        // XaeroPlus for 1.12.2 ships as XaeroPlus-200+forge-1.12.2-WM1.47.0-MM26.6.0.jar, which shows only 26.6.0.
        Path jar = dir.resolve("XaeroPlus-200+forge-1.12.2-WM1.47.0-MM26.6.0.jar");
        try (var out = new java.util.jar.JarOutputStream(Files.newOutputStream(jar))) {
            out.putNextEntry(new java.util.zip.ZipEntry("mcmod.info"));
            out.write("[{\"modid\":\"probe\",\"mcversion\":\"1.12.2\"}]".getBytes(StandardCharsets.UTF_8));
        }
        t.setModSourceJar(jar);

        assertEquals("26.6.0", t.getModBuildVersion(), "the file name is the newest version this jar shows");
        assertTrue(atTarget("Lnet/minecraft/item/ItemStack;getCount()I").startsWith("Lnet/minecraft/world/item/ItemStack;"),
                "a mod declared for a version before Yarn existed is an MCP mod and keeps the moves");
    }

    @Test
    void everyNameIsKeptFrom117Only() {
        t.clearRedirectsForTesting();
        YarnSelectorNames.register(t);
        for (String name : YarnSelectorNames.NAMES) {
            t.setModSourceVersion("1.17.1");
            assertTrue(t.keepsDevNameInSelector(name), name + " is a refmap key in a mod built for 1.17 or later");
            t.setModSourceVersion("1.16.5");
            assertFalse(t.keepsDevNameInSelector(name), name + " is still moved for a 1.16.5 or MCP mod");
        }
    }

    @Test
    void noNameIsAMojangRuntimeName() {
        // A 26.x mod names classes by their runtime names, and the keep rule has no upper version.
        for (String name : YarnSelectorNames.NAMES) {
            assertFalse(name.startsWith("com/mojang/"), name + " is a runtime name on every host");
            assertFalse(name.startsWith("net/minecraft/world/level/") || name.startsWith("net/minecraft/world/entity/")
                    || name.startsWith("net/minecraft/world/item/"), name + " has a Mojang package");
        }
    }

    // What the batch command registers for one mod: its version first, then its chain and the passes every mod takes.
    private void registerCli(String loader, String modVersion, String host) {
        RetromodVersion.TARGET_MC_VERSION = host;
        t.resetOfflineRegistrations();
        t.setModSourceVersion(modVersion);
        t.setModSourceJar(null);
        ModVersionInfo info = new ModVersionInfo("probe", "1.0", modVersion, loader, "1", Set.of(), Set.of(), false);
        OfflineRegistration.register(t, registry, info, host,
                registry.findTranslationShims(loader, modVersion, host, McReflect.isNeoForge()));
        t.setModSourceVersion(modVersion);
    }

    private String atTarget(String target) {
        return atTarget(mixin("probe/MinecraftClientMixin", "net/minecraft/class_310", target));
    }

    /** An Architectury Forge mod's mixin into the player: Mojang target, as its SRG build names it, Yarn selectors. */
    private static byte[] playerMixin(String target) {
        return mixin(FORGE_MIXIN, PLAYER, target);
    }

    private String atTarget(byte[] mixin) {
        byte[] out = new MixinCompatibilityTransformer(t).transformMixinClass(mixin);
        ClassNode node = new ClassNode();
        new ClassReader(out).accept(node, 0);
        AnnotationNode inject = node.methods.stream().filter(m -> m.name.equals("onCall")).findFirst().orElseThrow()
                .visibleAnnotations.get(0);
        AnnotationNode at = (AnnotationNode) ((List<?>) value(inject, "at")).get(0);
        return (String) value(at, "target");
    }

    /** A Yarn mod's mixin into {@code mixinTarget}, as Loom compiles it: runtime-named target, Yarn selectors. */
    private static byte[] mixin(String name, String mixinTarget, String target) {
        ClassWriter cw = new ClassWriter(0);
        cw.visit(V17, ACC_PUBLIC | ACC_ABSTRACT, name, null, "java/lang/Object", null);
        AnnotationVisitor mixin = cw.visitAnnotation("Lorg/spongepowered/asm/mixin/Mixin;", false);
        AnnotationVisitor targets = mixin.visitArray("value");
        targets.visit(null, Type.getObjectType(mixinTarget));
        targets.visitEnd();
        mixin.visitEnd();
        MethodVisitor handler = cw.visitMethod(ACC_PRIVATE, "onCall",
                "(Lorg/spongepowered/asm/mixin/injection/callback/CallbackInfo;)V", null, null);
        AnnotationVisitor inject = handler.visitAnnotation("Lorg/spongepowered/asm/mixin/injection/Inject;", true);
        AnnotationVisitor methods = inject.visitArray("method");
        methods.visit(null, "tick");
        methods.visitEnd();
        AnnotationVisitor ats = inject.visitArray("at");
        AnnotationVisitor at = ats.visitAnnotation(null, "Lorg/spongepowered/asm/mixin/injection/At;");
        at.visit("value", "INVOKE");
        at.visit("target", target);
        at.visitEnd();
        ats.visitEnd();
        inject.visitEnd();
        handler.visitCode();
        handler.visitInsn(RETURN);
        handler.visitMaxs(0, 2);
        handler.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static Object value(AnnotationNode annotation, String key) {
        List<Object> values = annotation.values;
        for (int i = 0; i < values.size(); i += 2) {
            if (key.equals(values.get(i))) return values.get(i + 1);
        }
        throw new AssertionError("no " + key + " on " + annotation.desc);
    }
}
