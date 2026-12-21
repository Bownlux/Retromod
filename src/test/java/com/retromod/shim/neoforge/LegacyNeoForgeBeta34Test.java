/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.neoforge;

import com.retromod.core.ClassResourceInspector;
import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import com.retromod.core.VersionShim;
import com.retromod.shim.ShimRegistry;
import com.retromod.util.McReflect;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Handle;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.ServiceLoader;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.*;

/** A NeoForge 26.3 mod, and Retromod's own NeoForge bridges, on NeoForge 26.4.0.0, 26.4.0.34 and 26.4.1 hosts. */
class LegacyNeoForgeBeta34Test {

    static final String NEO = "net/neoforged/neoforge/";
    static final String GUI_LAYER = NEO + "client/gui/GuiLayer";
    static final String HUD_LAYER = NEO + "client/gui/HudLayer";
    static final String REGISTER = NEO + "client/event/RegisterGuiLayersEvent";
    static final String VANILLA_LAYERS = NEO + "client/gui/VanillaGuiLayers";
    static final String VANILLA_HUD = NEO + "client/gui/VanillaHudLayers";
    static final String LAYER_ID = "Lnet/minecraft/resources/Identifier;";
    static final String FACTORY = NEO + "network/IContainerFactory";
    static final String MENU_SUPPLIER = NEO + "network/ExtendedMenuSupplier";
    static final String MENU_TYPE_EXT = NEO + "common/extensions/IMenuTypeExtension";
    static final String TAGS_ITEMS = NEO + "common/Tags$Items";
    static final String TAGS_BLOCKS = NEO + "common/Tags$Blocks";
    static final String TAGS_PAIRS = NEO + "common/Tags$BlockItems";
    static final String PAIR = "Lnet/minecraft/tags/BlockItemTagId;";
    static final String TAG_KEY = "Lnet/minecraft/tags/TagKey;";
    static final String CLONE = NEO + "event/entity/player/PlayerEvent$Clone";
    static final String RESOLVER = LegacyNeoForgePermissions2641.RESOLVER;
    static final String RESOLVERS = LegacyNeoForgePermissions2641.RESOLVERS;
    static final String SERVER_PLAYER = "net/minecraft/server/level/ServerPlayer";
    static final String ARROW_LOOSE = NEO + "event/entity/player/ArrowLooseEvent";
    static final String BUILDER = LegacyNeoForgeBeta34.ENTITY_BUILDER;
    static final String L_BUILDER = "L" + BUILDER + ";";
    static final String OLD_FACTORY = LegacyNeoForgeBeta34.SAVED_DATA_TYPE + "$Factory";
    static final String NEW_FACTORY = LegacyNeoForgeBeta34.SAVED_DATA_TYPES + "$Factory";

    private final RetromodTransformer transformer = RetromodTransformer.getInstance();
    private final String savedTarget = RetromodVersion.TARGET_MC_VERSION;
    private final boolean savedNeoForge = McReflect.isForceNeoForge();
    private final boolean savedForge = McReflect.isForceForge();

    @BeforeEach
    void neoForge() {
        McReflect.setForceForge(false);
        McReflect.setForceNeoForge(true);
        RetromodVersion.TARGET_MC_VERSION = "26.4";
        transformer.clearRedirectsForTesting();
    }

    @AfterEach
    void restore() {
        RetromodVersion.TARGET_MC_VERSION = savedTarget;
        McReflect.setForceNeoForge(savedNeoForge);
        McReflect.setForceForge(savedForge);
        ClassResourceInspector.setOfflineHost(null);
        transformer.clearRedirectsForTesting();
    }

    @Test
    @DisplayName("NeoForge 26.4.0.0, which still has every old form, gets nothing from this step")
    void neoForge2640KeepsItsNames() {
        LegacyNeoForgeBeta34.register(transformer, Hosts.neoForge2640()::get);

        assertNull(transformer.getClassRedirects().get(GUI_LAYER), "26.4.0.0 has GuiLayer");
        assertNull(transformer.getClassRedirects().get(FACTORY), "26.4.0.0 has IContainerFactory");
        assertEquals(0, transformer.getStaticFieldAccessorCount(), "26.4.0.0 has every Tags.Items field");
        assertFalse(transformer.getSyntheticClasses().containsKey(LegacyNeoForgeBeta34.HELPER));
        assertFalse(transformer.getSyntheticClasses().containsKey(RESOLVERS));
        for (String flag : LegacyNeoForgeBeta34Overrides.FLAGS) assertFalse(transformer.isPostProcessEnabled(flag), flag);
        assertNull(transformer.getClassRedirects().get(OLD_FACTORY), "26.4.0.0 has the saved data factories");
        assertFalse(transformer.getSyntheticClasses().containsKey(LegacyNeoForgeBeta34.SAVED_DATA_TYPES));
        assertNull(builderRedirect("setTrackingRange", "(I)"), "26.4.0.0 has the builder setters");
        assertNull(transformer.getMethodRedirects().get(new RetromodTransformer.MethodKey(LegacyNeoForgeBeta34.FIRE_BLOCK, "canCatchFire",
                LegacyNeoForgeBeta34.CATCH_FIRE)), "26.4.0.0 has FireBlock.canCatchFire");
    }

    @Test
    @DisplayName("NeoForge 26.4.0.34 takes the Hud names, the menu supplier, the tag pairs and the per-class fixes")
    void neoForge26434TakesTheNewForms() {
        LegacyNeoForgeBeta34.register(transformer, Hosts.neoForge26434()::get);

        LegacyNeoForgeBeta34.HUD_RENAMES.forEach((old, renamed) -> assertEquals(renamed, transformer.getClassRedirects().get(old), old));
        assertEquals(HUD_LAYER, transformer.getClassRedirects().get(GUI_LAYER));
        assertEquals(MENU_SUPPLIER, transformer.getClassRedirects().get(FACTORY));
        assertEquals(2 * Hosts.PAIRS.size(), transformer.getStaticFieldAccessorCount(), "each removed item and block view");
        assertTrue(transformer.getSyntheticClasses().containsKey(LegacyNeoForgeBeta34.HELPER));
        assertTrue(transformer.getSyntheticClasses().containsKey(LegacyNeoForgeBeta34.MENU_DATA));
        assertTrue(transformer.getSyntheticClasses().containsKey(LegacyNeoForgeBeta34.ITEM_FONTS));
        for (String flag : LegacyNeoForgeBeta34Overrides.FLAGS) assertTrue(transformer.isPostProcessEnabled(flag), flag);
        assertFalse(transformer.getSyntheticClasses().containsKey(RESOLVERS), "26.4.0.34's resolvers still take the player");
        assertEquals("getRailShape", transformer.getMethodRedirects().get(new RetromodTransformer.MethodKey(LegacyNeoForgeBeta34.RAIL_EXTENSION,
                "getRailDirection", LegacyNeoForgeBeta34.RAIL_SHAPE)).name(), "the rail shape query's new name");
        assertEquals("clientTrackingRange", builderRedirect("setTrackingRange", "(I)").name());
        assertEquals("updateInterval", builderRedirect("setUpdateInterval", "(I)").name());
        assertEquals(LegacyNeoForgeBeta34.HELPER, builderRedirect("setShouldReceiveVelocityUpdates", "(Z)").owner());
        assertEquals("canBurn", transformer.getMethodRedirects().get(new RetromodTransformer.MethodKey(LegacyNeoForgeBeta34.FIRE_BLOCK,
                "canCatchFire", LegacyNeoForgeBeta34.CATCH_FIRE)).name());
        assertEquals(NEW_FACTORY, transformer.getClassRedirects().get(OLD_FACTORY));
        assertTrue(transformer.getSyntheticClasses().containsKey(LegacyNeoForgeBeta34.SAVED_DATA_TYPES));
    }

    private RetromodTransformer.MethodTarget builderRedirect(String name, String args) {
        return transformer.getMethodRedirects().get(new RetromodTransformer.MethodKey(BUILDER, name, args + L_BUILDER));
    }

    @Test
    @DisplayName("NeoForge 26.4.1 also wraps old permission resolvers, whose players now come from a supplier")
    void neoForge2641WrapsResolvers() {
        RetromodVersion.TARGET_MC_VERSION = "26.4.1";
        LegacyNeoForgeBeta34.register(transformer, Hosts.neoForge2641()::get);

        assertTrue(transformer.getSyntheticClasses().containsKey(RESOLVERS));
        assertEquals(HUD_LAYER, transformer.getClassRedirects().get(GUI_LAYER));
    }

    @Test
    @DisplayName("Unreadable, a 26.4 target takes 26.4.0.34's shape and a 26.4.1 target also takes 26.4.1's resolvers")
    void unreadableTakesTheNewestBuild() {
        LegacyNeoForgeBeta34.register(transformer, name -> null);
        assertEquals(HUD_LAYER, transformer.getClassRedirects().get(GUI_LAYER));
        assertEquals(2 * BlockItemTagNames.ALL.size(), transformer.getStaticFieldAccessorCount());
        assertFalse(transformer.getSyntheticClasses().containsKey(RESOLVERS), "the newest 26.4 build takes the player");

        transformer.clearRedirectsForTesting();
        RetromodVersion.TARGET_MC_VERSION = "26.4.1";
        LegacyNeoForgeBeta34.register(transformer, name -> null);
        assertTrue(transformer.getSyntheticClasses().containsKey(RESOLVERS), "the newest 26.4.1 build takes a supplier");
    }

    @Test
    @DisplayName("A 26.3 mod through the real chain: HUD, menus, tags, events, holders and fonts reach 26.4.0.34's forms")
    void aModThroughTheChainOn26434() {
        ClassNode out = translate(Hosts.neoForge26434());
        List<String> refs = references(out);

        assertTrue(refs.contains("C " + HUD_LAYER), refs.toString());
        assertTrue(refs.contains("C " + NEO + "client/event/RegisterHudLayersEvent"), refs.toString());
        assertTrue(refs.contains("C " + MENU_SUPPLIER), refs.toString());
        // The posted layer event goes to the 26.4 factory, under the Hud names.
        assertTrue(refs.contains("M " + LegacyNeoForgeGui264.HELPER + ".pre(Lnet/minecraft/client/gui/GuiGraphicsExtractor;"
                + "Lnet/minecraft/client/DeltaTracker;Lnet/minecraft/resources/Identifier;L" + HUD_LAYER + ";)L" + NEO
                + "client/event/RenderHudLayerEvent$Pre;"), refs.toString());
        // The 26.3-shaped layer lambda is rebuilt as a consumer and wrapped, though the step renamed its interface first.
        assertTrue(refs.contains("C java/util/function/BiConsumer"), refs.toString());
        assertTrue(refs.contains("M " + LegacyNeoForgeTrackers264.HELPER + ".layer(Ljava/util/function/BiConsumer;)L" + HUD_LAYER + ";"),
                refs.toString());
        for (String gone : List.of(GUI_LAYER, REGISTER, VANILLA_LAYERS, FACTORY)) {
            assertFalse(refs.contains("C " + gone), gone + " is gone from 26.4.0.34: " + refs);
        }
        assertTrue(refs.contains("F " + TAGS_PAIRS + ".CHESTS" + PAIR), refs.toString());
        assertTrue(refs.contains("M net/minecraft/tags/BlockItemTagId.item()" + TAG_KEY), refs.toString());
        assertFalse(refs.contains("F " + TAGS_ITEMS + ".CHESTS" + TAG_KEY), refs.toString());
        assertTrue(refs.contains("M " + LegacyNeoForgeBeta34.MENU_DATA + ".openMenu(Lnet/minecraft/world/entity/player/Player;"
                + "Lnet/minecraft/world/MenuProvider;Ljava/util/function/Consumer;)Ljava/util/OptionalInt;"), refs.toString());
        assertTrue(refs.contains("M " + CLONE + ".getOriginal()L" + SERVER_PLAYER + ";"), refs.toString());
        assertTrue(refs.contains("M " + LegacyNeoForgeBeta34.HELPER + ".getKey(Lnet/minecraft/core/Holder;)Lnet/minecraft/resources/ResourceKey;"),
                refs.toString());
        assertTrue(refs.contains("M " + LegacyNeoForgeBeta34.ITEM_FONTS + ".getTooltipFont(Lnet/minecraft/world/item/ItemStack;"
                + "Lnet/minecraft/client/gui/Font;)Lnet/minecraft/client/gui/Font;"), refs.toString());
        assertTrue(refs.contains("M net/minecraft/world/item/Item.getCreatorModId(Lnet/minecraft/world/item/ItemStack;)Ljava/lang/String;"),
                refs.toString());
    }

    @Test
    @DisplayName("Members NeoForge patched into vanilla classes reach their 26.4.0.34 forms: builder, fire, bucket and saved data")
    void patchedMembersOn26434() throws org.objectweb.asm.tree.analysis.AnalyzerException {
        ClassNode out = translate(Hosts.neoForge26434());
        List<String> refs = references(out);
        // The saved data type's NEW and DUP went with its constructor, so the method still verifies.
        MethodNode patched = out.methods.stream().filter(method -> method.name.equals("patched")).findFirst().orElseThrow();
        new org.objectweb.asm.tree.analysis.Analyzer<>(new org.objectweb.asm.tree.analysis.BasicVerifier()).analyze(out.name, patched);

        assertTrue(refs.contains("M " + BUILDER + ".clientTrackingRange(I)" + L_BUILDER), refs.toString());
        assertTrue(refs.contains("M " + BUILDER + ".updateInterval(I)" + L_BUILDER), refs.toString());
        assertTrue(refs.contains("M " + LegacyNeoForgeBeta34.HELPER + ".velocityUpdates(" + L_BUILDER + "Z)" + L_BUILDER), refs.toString());
        assertTrue(refs.contains("M " + LegacyNeoForgeBeta34.FIRE_BLOCK + ".canBurn" + LegacyNeoForgeBeta34.CATCH_FIRE), refs.toString());
        assertTrue(refs.contains("M " + LegacyNeoForgeBeta34.BUCKET_ITEM + ".getContent()Lnet/minecraft/world/level/material/Fluid;"),
                refs.toString());
        String factories = "(Lnet/minecraft/resources/Identifier;L" + NEW_FACTORY + ";L" + NEW_FACTORY + ";)";
        assertTrue(refs.contains("M " + LegacyNeoForgeBeta34.SAVED_DATA_TYPES + ".of" + factories + "L" + LegacyNeoForgeBeta34.SAVED_DATA_TYPE
                + ";"), refs.toString());
        assertTrue(refs.contains("C " + NEW_FACTORY), "the factory lambdas implement the rebuilt interface: " + refs);
        assertTrue(refs.contains("M " + LegacyNeoForgeBeta34.SAVED_DATA_TYPES + ".computeIfAbsent(L" + LegacyNeoForgeBeta34.SAVED_DATA_STORAGE
                + ";L" + LegacyNeoForgeBeta34.SAVED_DATA_TYPE + ";)L" + LegacyNeoForgeBeta34.SAVED_DATA + ";"), refs.toString());
        for (String gone : List.of("setTrackingRange", "setUpdateInterval", "setShouldReceiveVelocityUpdates", "canCatchFire")) {
            assertFalse(refs.stream().anyMatch(ref -> ref.startsWith("M ") && ref.contains("." + gone + "(")), gone + ": " + refs);
        }
        assertFalse(refs.stream().anyMatch(ref -> ref.startsWith("M " + LegacyNeoForgeBeta34.SAVED_DATA_TYPE + ".<init>")), refs.toString());
        assertFalse(refs.contains("C " + OLD_FACTORY), refs.toString());
        assertFalse(refs.contains("F " + LegacyNeoForgeBeta34.BUCKET_ITEM + ".contentLnet/minecraft/world/level/material/Fluid;"), refs.toString());
    }

    @Test
    @DisplayName("The same mod on NeoForge 26.4.0.0 keeps every old name")
    void theSameModOn2640KeepsItsNames() {
        ClassNode out = translate(Hosts.neoForge2640());
        List<String> refs = references(out);

        for (String kept : List.of(GUI_LAYER, REGISTER, VANILLA_LAYERS, FACTORY)) assertTrue(refs.contains("C " + kept), kept + ": " + refs);
        assertTrue(refs.contains("F " + TAGS_ITEMS + ".CHESTS" + TAG_KEY), refs.toString());
        assertTrue(refs.contains("M net/minecraft/server/level/ServerPlayer.openMenu(Lnet/minecraft/world/MenuProvider;"
                + "Ljava/util/function/Consumer;)Ljava/util/OptionalInt;"), refs.toString());
        assertTrue(refs.contains("M " + CLONE + ".getOriginal()Lnet/minecraft/world/entity/player/Player;"), refs.toString());
        assertFalse(refs.stream().anyMatch(ref -> ref.contains("Hud")), refs.toString());
        assertTrue(refs.contains("M " + BUILDER + ".setTrackingRange(I)" + L_BUILDER), refs.toString());
        assertTrue(refs.contains("M " + LegacyNeoForgeBeta34.FIRE_BLOCK + ".canCatchFire" + LegacyNeoForgeBeta34.CATCH_FIRE), refs.toString());
        assertTrue(refs.contains("F " + LegacyNeoForgeBeta34.BUCKET_ITEM + ".contentLnet/minecraft/world/level/material/Fluid;"), refs.toString());
        assertTrue(refs.contains("C " + OLD_FACTORY), refs.toString());
        assertFalse(refs.stream().anyMatch(ref -> ref.contains(LegacyNeoForgeBeta34.SAVED_DATA_TYPES)), refs.toString());
    }

    @Test
    @DisplayName("A NeoForge 1.21.1 read of a layer id 1.21.6 merged reaches the layer standing there, under the Hud name on 26.4.0.34")
    void mergedLayerIdsFollowTheHudMove() {
        assertEquals(List.of("F " + VANILLA_HUD + ".CONTEXTUAL_INFO_BAR" + LAYER_ID, "F " + VANILLA_HUD + ".DEMO_OVERLAY" + LAYER_ID),
                layerReads(Hosts.neoForge26434()));

        transformer.clearRedirectsForTesting();
        assertEquals(List.of("F " + VANILLA_LAYERS + ".CONTEXTUAL_INFO_BAR" + LAYER_ID, "F " + VANILLA_LAYERS + ".DEMO_OVERLAY" + LAYER_ID),
                layerReads(Hosts.neoForge2640()), "26.4.0.0 keeps the Gui name");
    }

    @Test
    @DisplayName("A Forge 1.20.1 permission node's resolver lambda is wrapped on 26.4.1 and left alone on 26.4.0.34")
    void permissionLambdas() {
        RetromodVersion.TARGET_MC_VERSION = "26.4.1";
        ClassNode wrapped = translate(Hosts.neoForge2641());
        InvokeDynamicInsnNode lambda = lambda(wrapped);
        assertEquals("L" + LegacyNeoForgePermissions2641.PLAYER_RESOLVER + ";", Type.getReturnType(lambda.desc).getDescriptor());
        assertTrue(references(wrapped).contains("M " + RESOLVERS + ".resolver(L" + LegacyNeoForgePermissions2641.PLAYER_RESOLVER
                + ";)L" + RESOLVER + ";"));

        RetromodVersion.TARGET_MC_VERSION = "26.4";
        transformer.clearRedirectsForTesting();
        ClassNode kept = translate(Hosts.neoForge26434());
        assertEquals("L" + RESOLVER + ";", Type.getReturnType(lambda(kept).desc).getDescriptor());
    }

    @Test
    @DisplayName("The real NeoForge 26.4.0.0, 26.4.0.34 and 26.4.1.4 jars: nothing, the new forms, and the new forms with resolvers")
    void realHosts() throws java.io.IOException {
        java.nio.file.Path work = java.nio.file.Path.of(System.getProperty("user.home"),
                "Development/Minecraft/RetroMod/.retromod-work/issuetest");
        String[][] hosts = {
            {"v264/h264neo/neoforge-26.4.0.0-beta-universal.jar", "v264/h264neo/client-26.4.jar", "26.4", "none"},
            {"v2641/hosts/h264neo34/neoforge-26.4.0.34-beta-universal.jar", "v2641/hosts/h264neo34/client-26.4.jar", "26.4", "beta"},
            {"v2641/hosts/h2641neo/neoforge-26.4.1.4-beta-universal.jar", "v2641/hosts/h2641neo/client-26.4.1.jar", "26.4.1", "resolvers"}};
        for (String[] host : hosts) {
            java.nio.file.Path neo = work.resolve(host[0]);
            java.nio.file.Path client = work.resolve(host[1]);
            org.junit.jupiter.api.Assumptions.assumeTrue(java.nio.file.Files.isRegularFile(neo) && java.nio.file.Files.isRegularFile(client),
                    "no host jars at " + neo);
            transformer.clearRedirectsForTesting();
            RetromodVersion.TARGET_MC_VERSION = host[2];
            try (java.util.zip.ZipFile neoJar = new java.util.zip.ZipFile(neo.toFile());
                    java.util.zip.ZipFile clientJar = new java.util.zip.ZipFile(client.toFile())) {
                Function<String, ClassNode> read = jarHost(neoJar, clientJar);
                LegacyNeoForgeBeta34.register(transformer, read);
                boolean beta = !host[3].equals("none");
                assertEquals(beta, transformer.getClassRedirects().containsKey(GUI_LAYER), host[0]);
                assertEquals(beta, transformer.getSyntheticClasses().containsKey(LegacyNeoForgeBeta34.HELPER), host[0]);
                assertEquals(beta ? 2 * 128 : 0, transformer.getStaticFieldAccessorCount(), host[0]);
                assertEquals(host[3].equals("resolvers"), transformer.getSyntheticClasses().containsKey(RESOLVERS), host[0]);
                for (String flag : LegacyNeoForgeBeta34Overrides.FLAGS) assertEquals(beta, transformer.isPostProcessEnabled(flag), flag);
                // Every class a redirect sends a name to is one the host has.
                for (String old : LegacyNeoForgeBeta34.HUD_RENAMES.keySet()) {
                    String renamed = transformer.getClassRedirects().get(old);
                    if (renamed != null) assertNotNull(read.apply(renamed), renamed + " on " + host[0]);
                }
                String supplier = transformer.getClassRedirects().get(FACTORY);
                if (supplier != null) assertNotNull(read.apply(supplier), supplier);
                // The patched-member bridges: the fire check's new home declares canBurn, and the rest key on the same build.
                RetromodTransformer.MethodTarget fire = transformer.getMethodRedirects().get(new RetromodTransformer.MethodKey(
                        LegacyNeoForgeBeta34.FIRE_BLOCK, "canCatchFire", LegacyNeoForgeBeta34.CATCH_FIRE));
                assertEquals(beta, fire != null, host[0]);
                if (fire != null) {
                    assertTrue(read.apply(LegacyNeoForgeBeta34.FIRE_BLOCK_EXTENSION).methods.stream().anyMatch(method ->
                            method.name.equals("canBurn") && method.desc.equals(LegacyNeoForgeBeta34.CATCH_FIRE)), host[0]);
                }
                assertEquals(beta, transformer.getClassRedirects().containsKey(OLD_FACTORY), host[0]);
                assertEquals(beta, builderRedirect("setTrackingRange", "(I)") != null, host[0]);
                // The overlay bridge reads both spellings of the layer classes.
                assertTrue(LegacyNeoForgeGuiOverlayBridge.hostHasLayers(LegacyNeoForgeBeta34.readHud(read, REGISTER),
                        LegacyNeoForgeBeta34.readHud(read, GUI_LAYER)), "overlays on " + host[0]);
            }
        }
    }

    private static Function<String, ClassNode> jarHost(java.util.zip.ZipFile... jars) {
        Map<String, ClassNode> cache = new HashMap<>();
        return name -> cache.computeIfAbsent(name, key -> {
            for (java.util.zip.ZipFile jar : jars) {
                java.util.zip.ZipEntry entry = jar.getEntry(key + ".class");
                if (entry == null) continue;
                try (InputStream in = jar.getInputStream(entry)) {
                    ClassNode node = new ClassNode();
                    new ClassReader(in.readAllBytes()).accept(node, ClassReader.SKIP_CODE);
                    return node;
                } catch (java.io.IOException unreadable) {
                    return null;
                }
            }
            return null;
        });
    }

    // The probe mod through ServiceLoader, the registry's NeoForge 26.3 to 26.4 chain and the host given.
    private ClassNode translate(Map<String, ClassNode> host) {
        ClassResourceInspector.setOfflineHost(Hosts.loader(host));
        ShimRegistry registry = new ShimRegistry();
        ServiceLoader.load(VersionShim.class).forEach(registry::register);
        for (VersionShim shim : registry.findShimChain("neoforge", "26.3", "26.4")) shim.registerRedirects(transformer);
        transformer.setModSourceVersion("26.3");
        ClassNode node = new ClassNode();
        new ClassReader(transformer.transformClass(Probe.mod(), Probe.NAME + ".class")).accept(node, 0);
        return node;
    }

    // A NeoForge 1.21.1 class that reads VanillaGuiLayers.EXPERIENCE_BAR and DEBUG_OVERLAY, through the 1.21.1 to 26.4 chain.
    private List<String> layerReads(Map<String, ClassNode> host) {
        ClassResourceInspector.setOfflineHost(Hosts.loader(host));
        ShimRegistry registry = new ShimRegistry();
        ServiceLoader.load(VersionShim.class).forEach(registry::register);
        for (VersionShim shim : registry.findShimChain("neoforge", "1.21.1", "26.4")) shim.registerRedirects(transformer);
        transformer.setModSourceVersion("1.21.1");
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, "probe/LayerIds", null, "java/lang/Object", null);
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "ids", "()V", null, null);
        mv.visitCode();
        for (String id : List.of("EXPERIENCE_BAR", "DEBUG_OVERLAY")) {
            mv.visitFieldInsn(Opcodes.GETSTATIC, VANILLA_LAYERS, id, LAYER_ID);
            mv.visitInsn(Opcodes.POP);
        }
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();
        ClassNode out = new ClassNode();
        new ClassReader(transformer.transformClass(cw.toByteArray(), "probe/LayerIds.class")).accept(out, 0);
        return references(out).stream().filter(ref -> ref.startsWith("F ")).toList();
    }

    private static InvokeDynamicInsnNode lambda(ClassNode node) {
        for (MethodNode method : node.methods) {
            for (AbstractInsnNode insn : method.instructions) {
                if (insn instanceof InvokeDynamicInsnNode indy && method.name.equals("permissionNode")) return indy;
            }
        }
        throw new AssertionError("no permission resolver lambda");
    }

    /** Every class, field and method the class's code names, as "C name", "F owner.namedesc" and "M owner.namedesc". */
    static List<String> references(ClassNode node) {
        List<String> refs = new ArrayList<>();
        for (MethodNode method : node.methods) {
            for (Type arg : Type.getArgumentTypes(method.desc)) if (arg.getSort() == Type.OBJECT) refs.add("C " + arg.getInternalName());
            for (AbstractInsnNode insn : method.instructions) {
                if (insn instanceof MethodInsnNode call) {
                    refs.add("M " + call.owner + "." + call.name + call.desc);
                    refs.add("C " + call.owner);
                    for (Type arg : Type.getArgumentTypes(call.desc)) if (arg.getSort() == Type.OBJECT) refs.add("C " + arg.getInternalName());
                } else if (insn instanceof FieldInsnNode field) {
                    refs.add("F " + field.owner + "." + field.name + field.desc);
                    refs.add("C " + field.owner);
                } else if (insn instanceof InvokeDynamicInsnNode indy) {
                    refs.add("C " + Type.getReturnType(indy.desc).getInternalName());
                }
            }
        }
        return refs;
    }

    /** Host stand-ins for the three NeoForge 26.4 shapes, with only what the bridges read. */
    static final class Hosts {
        static final List<String> PAIRS = List.of("CHESTS", "GLASS_BLOCKS", "ORES");
        static final String STACK = "Lnet/minecraft/world/item/ItemStack;";
        static final String FONT = "Lnet/minecraft/client/gui/Font;";
        static final String FIRE = "(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/BlockGetter;"
                + "Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/Direction;)I";

        static Map<String, ClassNode> neoForge2640() {
            Map<String, ClassNode> host = common();
            put(host, GUI_LAYER, true, method("render", "(Lnet/minecraft/client/gui/GuiGraphicsExtractor;)V"));
            put(host, REGISTER, false);
            put(host, VANILLA_LAYERS, false, layerIds());
            put(host, FACTORY, true);
            put(host, TAGS_ITEMS, false, fields(TAG_KEY));
            put(host, TAGS_BLOCKS, false, fields(TAG_KEY));
            put(host, LegacyNeoForgeBeta34.PLAYER_EXTENSION, true, method("openMenu", LegacyNeoForgeBeta34.OPEN_WITH_DATA));
            put(host, CLONE, false, method("getOriginal", "()Lnet/minecraft/world/entity/player/Player;"));
            put(host, ARROW_LOOSE, false, method("hasAmmo", "()Z"));
            put(host, LegacyNeoForgeBeta34.HOLDER_EXTENSION, true, method("getKey", LegacyNeoForgeBeta34.KEY_GETTER));
            put(host, LegacyNeoForgeBeta34.ITEM_EXTENSION, true, method("getCreatorModId", LegacyNeoForgeBeta34.OLD_CREATOR));
            put(host, LegacyNeoForgeBeta34.ITEM_EXTENSIONS, true,
                    method("getFont", "(" + STACK + "L" + LegacyNeoForgeBeta34.FONT_CONTEXT + ";)" + FONT),
                    method("applyForgeHandTransform", LegacyNeoForgeBeta34.HAND_TRANSFORM));
            put(host, LegacyNeoForgeBeta34.DECORATOR, true, method("render", LegacyNeoForgeBeta34Overrides.DECORATE_OLD));
            put(host, LegacyNeoForgeBeta34.FLUID_TINT, true, method("colorAsStack", LegacyNeoForgeBeta34.OLD_TINT));
            put(host, LegacyNeoForgeBeta34.BLOCK_EXTENSION, true, method("getFlammability", FIRE),
                    method("onNeighborChange", LegacyNeoForgeBeta34Overrides.OLD_NEIGHBOR));
            put(host, LegacyNeoForgeBeta34.RAIL_EXTENSION, true, method("getRailDirection", LegacyNeoForgeBeta34.RAIL_SHAPE));
            put(host, RESOLVER, true, method("resolve", LegacyNeoForgePermissions2641.OLD_RESOLVE));
            return host;
        }

        static Map<String, ClassNode> neoForge26434() {
            Map<String, ClassNode> host = common();
            put(host, HUD_LAYER, true, method("render", "(Lnet/minecraft/client/gui/GuiGraphicsExtractor;)V"));
            put(host, NEO + "client/event/RegisterHudLayersEvent", false);
            put(host, VANILLA_HUD, false, layerIds());
            put(host, MENU_SUPPLIER, true);
            put(host, TAGS_ITEMS, false);
            put(host, TAGS_BLOCKS, false);
            put(host, LegacyNeoForgeBeta34.PLAYER_EXTENSION, true);
            put(host, CLONE, false, method("getOriginal", "()L" + SERVER_PLAYER + ";"));
            put(host, ARROW_LOOSE, false);
            put(host, LegacyNeoForgeBeta34.HOLDER_EXTENSION, true);
            put(host, LegacyNeoForgeBeta34.ITEM_EXTENSION, true, method("getCreatorModId", LegacyNeoForgeBeta34.NEW_CREATOR));
            put(host, LegacyNeoForgeBeta34.ITEM_EXTENSIONS, true, method("applyCustomHandTransform", LegacyNeoForgeBeta34.HAND_TRANSFORM));
            put(host, LegacyNeoForgeBeta34.DECORATOR, true, method("extractMainDecorations", LegacyNeoForgeBeta34Overrides.DECORATE_NEW));
            put(host, LegacyNeoForgeBeta34.FLUID_TINT, true, method("colorAsStack", LegacyNeoForgeBeta34.NEW_TINT));
            put(host, LegacyNeoForgeBeta34.BLOCK_EXTENSION, true, method("getBurnOdds", FIRE),
                    method("handlesAnalogSignal", LegacyNeoForgeBeta34Overrides.ANALOG));
            put(host, LegacyNeoForgeBeta34.RAIL_EXTENSION, true, method("getRailShape", LegacyNeoForgeBeta34.RAIL_SHAPE));
            put(host, LegacyNeoForgeBeta34.FIRE_BLOCK_EXTENSION, true, method("canBurn", LegacyNeoForgeBeta34.CATCH_FIRE));
            put(host, RESOLVER, true, method("resolve", LegacyNeoForgePermissions2641.OLD_RESOLVE));
            return host;
        }

        static Map<String, ClassNode> neoForge2641() {
            Map<String, ClassNode> host = neoForge26434();
            put(host, RESOLVER, true, method("resolve", LegacyNeoForgePermissions2641.NEW_RESOLVE));
            return host;
        }

        // What every 26.4 build has: NeoForge itself and the tag pairs.
        private static Map<String, ClassNode> common() {
            Map<String, ClassNode> host = new HashMap<>();
            put(host, NEO + "common/NeoForge", false);
            put(host, TAGS_PAIRS, false, fields(PAIR));
            put(host, MENU_TYPE_EXT, true);
            return host;
        }

        // The layer ids 26.4 has: the merged contextual bar and the demo overlay stand where 1.21.6 dropped older ids.
        private static Object[] layerIds() {
            return java.util.stream.Stream.of("HOTBAR", "CONTEXTUAL_INFO_BAR", "DEMO_OVERLAY")
                    .map(name -> new FieldNode(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC | Opcodes.ACC_FINAL, name, LAYER_ID, null, null))
                    .toArray();
        }

        // The pairs as fields of one type; a varargs call spreads them into the class's members.
        private static Object[] fields(String desc) {
            return PAIRS.stream().map(name -> new FieldNode(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC | Opcodes.ACC_FINAL, name, desc, null, null))
                    .toArray();
        }

        private static MethodNode method(String name, String desc) {
            return new MethodNode(Opcodes.ACC_PUBLIC, name, desc, null, null);
        }

        private static void put(Map<String, ClassNode> host, String name, boolean itf, Object... members) {
            ClassNode node = new ClassNode();
            node.version = Opcodes.V17;
            node.name = name;
            node.superName = "java/lang/Object";
            node.access = Opcodes.ACC_PUBLIC | (itf ? Opcodes.ACC_INTERFACE | Opcodes.ACC_ABSTRACT : 0);
            for (Object member : members) {
                if (member instanceof MethodNode method) {
                    method.access |= itf ? Opcodes.ACC_ABSTRACT : 0;
                    node.methods.add(method);
                } else if (member instanceof FieldNode field) {
                    node.fields.add(field);
                }
            }
            host.put(name, node);
        }

        static ClassLoader loader(Map<String, ClassNode> host) {
            Map<String, byte[]> bytes = new HashMap<>();
            host.forEach((name, node) -> {
                ClassWriter writer = new ClassWriter(0);
                node.accept(writer);
                bytes.put(name + ".class", writer.toByteArray());
            });
            return new ClassLoader(null) {
                @Override
                public InputStream getResourceAsStream(String resource) {
                    byte[] found = bytes.get(resource);
                    return found == null ? null : new ByteArrayInputStream(found);
                }
            };
        }

        /** The stand-in as the host reader sees it. */
        static Function<String, ClassNode> reader(Map<String, ClassNode> host) {
            return host::get;
        }
    }

    /** A NeoForge 26.3 mod's calls to everything 26.4.0.34 and 26.4.1 changed, as javac compiles them. */
    static final class Probe {
        static final String NAME = "probe/BetaMod";

        static byte[] mod() {
            ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
            cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, NAME, null, "java/lang/Object", null);
            hud(cw);
            menus(cw);
            reads(cw);
            permissionNode(cw);
            patched(cw);
            cw.visitEnd();
            return cw.toByteArray();
        }

        // onLayers(RegisterGuiLayersEvent): registerAbove(VanillaGuiLayers.HOTBAR, id, (graphics) -> {}).
        private static void hud(ClassWriter cw) {
            MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "onLayers", "(L" + REGISTER + ";)V", null, null);
            mv.visitCode();
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitFieldInsn(Opcodes.GETSTATIC, VANILLA_LAYERS, "HOTBAR", "Lnet/minecraft/resources/Identifier;");
            mv.visitInsn(Opcodes.ACONST_NULL);
            mv.visitInvokeDynamicInsn("render", "()L" + GUI_LAYER + ";", metafactory(),
                    Type.getType("(Lnet/minecraft/client/gui/GuiGraphicsExtractor;)V"),
                    new Handle(Opcodes.H_INVOKESTATIC, NAME, "draw", "(Lnet/minecraft/client/gui/GuiGraphicsExtractor;)V", false),
                    Type.getType("(Lnet/minecraft/client/gui/GuiGraphicsExtractor;)V"));
            mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, REGISTER, "registerAbove", "(Lnet/minecraft/resources/Identifier;"
                    + "Lnet/minecraft/resources/Identifier;L" + GUI_LAYER + ";)V", false);
            // A second layer in 26.3's shape, which also took the frame's delta tracker.
            String tracked = "(Lnet/minecraft/client/gui/GuiGraphicsExtractor;Lnet/minecraft/client/DeltaTracker;)V";
            mv.visitInvokeDynamicInsn("render", "()L" + GUI_LAYER + ";", metafactory(), Type.getType(tracked),
                    new Handle(Opcodes.H_INVOKESTATIC, NAME, "drawTracked", tracked, false), Type.getType(tracked));
            mv.visitInsn(Opcodes.POP);
            // A HUD cache posts its own 26.3 layer event, with the tracker 26.4 dropped.
            String event = NEO + "client/event/RenderGuiLayerEvent$Pre";
            mv.visitTypeInsn(Opcodes.NEW, event);
            mv.visitInsn(Opcodes.DUP);
            for (int i = 0; i < 4; i++) mv.visitInsn(Opcodes.ACONST_NULL);
            mv.visitMethodInsn(Opcodes.INVOKESPECIAL, event, "<init>", "(Lnet/minecraft/client/gui/GuiGraphicsExtractor;"
                    + "Lnet/minecraft/client/DeltaTracker;Lnet/minecraft/resources/Identifier;L" + GUI_LAYER + ";)V", false);
            mv.visitInsn(Opcodes.POP);
            mv.visitInsn(Opcodes.RETURN);
            mv.visitMaxs(0, 0);
            mv.visitEnd();
            for (String[] target : new String[][] {{"draw", "(Lnet/minecraft/client/gui/GuiGraphicsExtractor;)V"},
                    {"drawTracked", "(Lnet/minecraft/client/gui/GuiGraphicsExtractor;Lnet/minecraft/client/DeltaTracker;)V"}}) {
                MethodVisitor draw = cw.visitMethod(Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC, target[0], target[1], null, null);
                draw.visitCode();
                draw.visitInsn(Opcodes.RETURN);
                draw.visitMaxs(0, 0);
                draw.visitEnd();
            }
        }

        // menuType(): IMenuTypeExtension.create(factory); open(player, provider): player.openMenu(provider, data).
        private static void menus(ClassWriter cw) {
            MethodVisitor type = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "menuType", "(L" + FACTORY + ";)Ljava/lang/Object;", null, null);
            type.visitCode();
            type.visitVarInsn(Opcodes.ALOAD, 0);
            type.visitMethodInsn(Opcodes.INVOKESTATIC, MENU_TYPE_EXT, "create", "(L" + FACTORY + ";)Lnet/minecraft/world/inventory/MenuType;", true);
            type.visitInsn(Opcodes.ARETURN);
            type.visitMaxs(0, 0);
            type.visitEnd();
            MethodVisitor open = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "open", "(L" + SERVER_PLAYER
                    + ";Lnet/minecraft/world/MenuProvider;Ljava/util/function/Consumer;)V", null, null);
            open.visitCode();
            open.visitVarInsn(Opcodes.ALOAD, 0);
            open.visitVarInsn(Opcodes.ALOAD, 1);
            open.visitVarInsn(Opcodes.ALOAD, 2);
            open.visitMethodInsn(Opcodes.INVOKEVIRTUAL, SERVER_PLAYER, "openMenu", LegacyNeoForgeBeta34.OPEN_WITH_DATA, false);
            open.visitInsn(Opcodes.POP);
            open.visitInsn(Opcodes.RETURN);
            open.visitMaxs(0, 0);
            open.visitEnd();
        }

        // reads(...): a tag view, a clone's original, a holder's key, an item's creator and a tooltip font.
        private static void reads(ClassWriter cw) {
            MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "reads", "(L" + CLONE
                    + ";Lnet/minecraft/core/Holder;Lnet/minecraft/world/item/Item;Lnet/minecraft/core/HolderLookup$Provider;"
                    + Hosts.STACK + Hosts.FONT + ")V", null, null);
            mv.visitCode();
            mv.visitFieldInsn(Opcodes.GETSTATIC, TAGS_ITEMS, "CHESTS", TAG_KEY);
            mv.visitInsn(Opcodes.POP);
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, CLONE, "getOriginal", "()Lnet/minecraft/world/entity/player/Player;", false);
            mv.visitInsn(Opcodes.POP);
            mv.visitVarInsn(Opcodes.ALOAD, 1);
            mv.visitMethodInsn(Opcodes.INVOKEINTERFACE, "net/minecraft/core/Holder", "getKey", LegacyNeoForgeBeta34.KEY_GETTER, true);
            mv.visitInsn(Opcodes.POP);
            mv.visitVarInsn(Opcodes.ALOAD, 2);
            mv.visitVarInsn(Opcodes.ALOAD, 3);
            mv.visitVarInsn(Opcodes.ALOAD, 4);
            mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "net/minecraft/world/item/Item", "getCreatorModId", LegacyNeoForgeBeta34.OLD_CREATOR, false);
            mv.visitInsn(Opcodes.POP);
            mv.visitVarInsn(Opcodes.ALOAD, 4);
            mv.visitVarInsn(Opcodes.ALOAD, 5);
            mv.visitMethodInsn(Opcodes.INVOKESTATIC, LegacyNeoForgeBeta34.CLIENT_HOOKS, "getTooltipFont", "(" + Hosts.STACK + Hosts.FONT + ")"
                    + Hosts.FONT, false);
            mv.visitInsn(Opcodes.POP);
            mv.visitInsn(Opcodes.RETURN);
            mv.visitMaxs(0, 0);
            mv.visitEnd();
        }

        // permissionNode(): a resolver lambda as a NeoForge 26.3 mod compiles one.
        private static void permissionNode(ClassWriter cw) {
            MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "permissionNode", "()Ljava/lang/Object;", null, null);
            mv.visitCode();
            mv.visitInvokeDynamicInsn("resolve", "()L" + RESOLVER + ";", metafactory(),
                    Type.getType(LegacyNeoForgePermissions2641.OLD_RESOLVE),
                    new Handle(Opcodes.H_INVOKESTATIC, NAME, "allow", LegacyNeoForgePermissions2641.OLD_RESOLVE.replace(")Ljava/lang/Object;",
                            ")Ljava/lang/Boolean;"), false),
                    Type.getType(LegacyNeoForgePermissions2641.OLD_RESOLVE.replace(")Ljava/lang/Object;", ")Ljava/lang/Boolean;")));
            mv.visitInsn(Opcodes.ARETURN);
            mv.visitMaxs(0, 0);
            mv.visitEnd();
            MethodVisitor allow = cw.visitMethod(Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC, "allow",
                    LegacyNeoForgePermissions2641.OLD_RESOLVE.replace(")Ljava/lang/Object;", ")Ljava/lang/Boolean;"), null, null);
            allow.visitCode();
            allow.visitFieldInsn(Opcodes.GETSTATIC, "java/lang/Boolean", "TRUE", "Ljava/lang/Boolean;");
            allow.visitInsn(Opcodes.ARETURN);
            allow.visitMaxs(0, 0);
            allow.visitEnd();
        }

        // patched(...): NeoForge's own members in vanilla classes, as a 26.3 mod calls them.
        private static void patched(ClassWriter cw) {
            String level = "Lnet/minecraft/server/level/ServerLevel;";
            String storage = "L" + LegacyNeoForgeBeta34.SAVED_DATA_STORAGE + ";";
            MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "patched", "(" + L_BUILDER
                    + "Lnet/minecraft/world/level/block/FireBlock;Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;"
                    + "Lnet/minecraft/core/Direction;Lnet/minecraft/world/item/BucketItem;Lnet/minecraft/resources/Identifier;" + storage + ")V",
                    null, null);
            mv.visitCode();
            // builder.setTrackingRange(64).setUpdateInterval(1).setShouldReceiveVelocityUpdates(true)
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitIntInsn(Opcodes.BIPUSH, 64);
            mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, BUILDER, "setTrackingRange", "(I)" + L_BUILDER, false);
            mv.visitInsn(Opcodes.ICONST_1);
            mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, BUILDER, "setUpdateInterval", "(I)" + L_BUILDER, false);
            mv.visitInsn(Opcodes.ICONST_1);
            mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, BUILDER, "setShouldReceiveVelocityUpdates", "(Z)" + L_BUILDER, false);
            mv.visitInsn(Opcodes.POP);
            // fire.canCatchFire(level, pos, side)
            mv.visitVarInsn(Opcodes.ALOAD, 1);
            mv.visitVarInsn(Opcodes.ALOAD, 2);
            mv.visitVarInsn(Opcodes.ALOAD, 3);
            mv.visitVarInsn(Opcodes.ALOAD, 4);
            mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, LegacyNeoForgeBeta34.FIRE_BLOCK, "canCatchFire", LegacyNeoForgeBeta34.CATCH_FIRE, false);
            mv.visitInsn(Opcodes.POP);
            // bucket.content
            mv.visitVarInsn(Opcodes.ALOAD, 5);
            mv.visitFieldInsn(Opcodes.GETFIELD, LegacyNeoForgeBeta34.BUCKET_ITEM, "content", "Lnet/minecraft/world/level/material/Fluid;");
            mv.visitInsn(Opcodes.POP);
            // storage.computeIfAbsent(new SavedDataType(id, level -> data, level -> codec))
            mv.visitVarInsn(Opcodes.ALOAD, 7);
            mv.visitTypeInsn(Opcodes.NEW, LegacyNeoForgeBeta34.SAVED_DATA_TYPE);
            mv.visitInsn(Opcodes.DUP);
            mv.visitVarInsn(Opcodes.ALOAD, 6);
            for (int i = 0; i < 2; i++) {
                mv.visitInvokeDynamicInsn("create", "()L" + OLD_FACTORY + ";", metafactory(), Type.getType("(" + level + ")Ljava/lang/Object;"),
                        new Handle(Opcodes.H_INVOKESTATIC, NAME, "make", "(" + level + ")Ljava/lang/Object;", false),
                        Type.getType("(" + level + ")Ljava/lang/Object;"));
            }
            mv.visitMethodInsn(Opcodes.INVOKESPECIAL, LegacyNeoForgeBeta34.SAVED_DATA_TYPE, "<init>", "(Lnet/minecraft/resources/Identifier;L"
                    + OLD_FACTORY + ";L" + OLD_FACTORY + ";)V", false);
            mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, LegacyNeoForgeBeta34.SAVED_DATA_STORAGE, "computeIfAbsent", "(L"
                    + LegacyNeoForgeBeta34.SAVED_DATA_TYPE + ";)L" + LegacyNeoForgeBeta34.SAVED_DATA + ";", false);
            mv.visitInsn(Opcodes.POP);
            mv.visitInsn(Opcodes.RETURN);
            mv.visitMaxs(0, 0);
            mv.visitEnd();
            MethodVisitor make = cw.visitMethod(Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC, "make", "(" + level + ")Ljava/lang/Object;", null, null);
            make.visitCode();
            make.visitInsn(Opcodes.ACONST_NULL);
            make.visitInsn(Opcodes.ARETURN);
            make.visitMaxs(0, 0);
            make.visitEnd();
        }

        private static Handle metafactory() {
            return new Handle(Opcodes.H_INVOKESTATIC, "java/lang/invoke/LambdaMetafactory", "metafactory",
                    "(Ljava/lang/invoke/MethodHandles$Lookup;Ljava/lang/String;Ljava/lang/invoke/MethodType;Ljava/lang/invoke/MethodType;"
                            + "Ljava/lang/invoke/MethodHandle;Ljava/lang/invoke/MethodType;)Ljava/lang/invoke/CallSite;", false);
        }
    }
}
