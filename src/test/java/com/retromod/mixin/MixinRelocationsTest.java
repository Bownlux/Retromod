/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.mixin;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.retromod.core.RetromodTransformer;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class MixinRelocationsTest {

    private static final Path WORK = Path.of(System.getProperty("user.home"), "Development/Minecraft/RetroMod/.retromod-work");
    private static final Path FABRIC_264 = WORK.resolve("issuetest/v264/h264fab");
    private static final Path NEO_264 = WORK.resolve("issuetest/v264/h264neo");
    private static final Path FABRIC_263 = WORK.resolve("issuetest/v264/h263fab");
    private static final String LISTENER = "net/minecraft/client/multiplayer/ClientPacketListener";
    private static final String COMMON_LISTENER = "net/minecraft/client/multiplayer/ClientCommonPacketListenerImpl";
    private static final String HANDLE_COMMANDS = "handleCommands(Lnet/minecraft/network/protocol/game/ClientboundCommandsPacket;)V";
    private static final String INJECT = "Lorg/spongepowered/asm/mixin/injection/Inject;";

    @Test
    @DisplayName("MiniHUD's command tree hook moves into a new client mixin on ClientCommonPacketListenerImpl, limited to the play listener")
    void miniHudCommandTreeHook() throws Exception {
        Path jar = WORK.resolve("survey/dl-fabric263x/minihud-fabric-26.3-0.41.3.jar");
        Map<String, byte[]> out = translate(jar, null, FABRIC_264, "26.3");
        String moved = "fi/dy/masa/minihud/mixin/network/MixinClientPacketListenerRetromodMoved";
        assertCommandTreeHookMoved(out, "fi/dy/masa/minihud/mixin/network/MixinClientPacketListener", moved, "minihud_onCommandTree",
                "mixins.minihud.json", "network.MixinClientPacketListenerRetromodMoved");
        link(out.get(moved + ".class"), moved, FABRIC_264, jar);
    }

    @Test
    @DisplayName("Tweakeroo's and Litematica's copies of the hook move the same way")
    void tweakerooAndLitematica() throws Exception {
        Path tweakeroo = WORK.resolve("survey/dl-fabric263x/tweakeroo-fabric-26.3-0.30.2.jar");
        Map<String, byte[]> out = translate(tweakeroo, null, FABRIC_264, "26.3");
        String moved = "fi/dy/masa/tweakeroo/mixin/network/MixinClientPacketListenerRetromodMoved";
        assertCommandTreeHookMoved(out, "fi/dy/masa/tweakeroo/mixin/network/MixinClientPacketListener", moved, "tweakeroo_onCommandTree",
                "mixins.tweakeroo.json", "network.MixinClientPacketListenerRetromodMoved");
        link(out.get(moved + ".class"), moved, FABRIC_264, tweakeroo);
        Path litematica = WORK.resolve("survey/dl-fabric263x/litematica-fabric-26.3-0.29.2.jar");
        out = translate(litematica, null, FABRIC_264, "26.3");
        moved = "fi/dy/masa/litematica/mixin/network/MixinClientPacketListenerRetromodMoved";
        assertCommandTreeHookMoved(out, "fi/dy/masa/litematica/mixin/network/MixinClientPacketListener", moved, "minihud_onCommandTree",
                "mixins.litematica.json", "network.MixinClientPacketListenerRetromodMoved");
        link(out.get(moved + ".class"), moved, FABRIC_264, litematica);
    }

    @Test
    @DisplayName("Silk's client command mixin applies again, and its tree hook moves, reading the suggestion box's dispatcher")
    void silkClientCommands() throws Exception {
        Path jar = WORK.resolve("survey/dl-fabric263x/silk-all-1.12.1.jar");
        Map<String, byte[]> out = translate(jar, "META-INF/jars/silk-commands-1.12.1.jar", FABRIC_264, "26.3");
        String old = "net/silkmc/silk/commands/mixin/client/MixinClientPacketListener";
        String moved = old + "RetromodMoved";
        ClassNode oldMixin = node(out.get(old + ".class"));
        // The dispatcher shadow is gone, so the shadow gate keeps the login and send hooks on ClientPacketListener.
        assertEquals(LISTENER, MixinRelocatedHandlers.soleTarget(oldMixin));
        assertTrue(oldMixin.fields.isEmpty(), "the dispatcher shadow is bridged away");
        assertNotNull(method(oldMixin, "onHandleLogin"));
        assertNotNull(method(oldMixin, "onSendCommand"));
        assertNull(method(oldMixin, "onHandleCommands"));
        ClassNode newMixin = node(out.get(moved + ".class"));
        assertEquals(COMMON_LISTENER, MixinRelocatedHandlers.soleTarget(newMixin));
        MethodNode hook = method(newMixin, "onHandleCommands");
        assertEquals(List.of(HANDLE_COMMANDS), value(annotation(hook, INJECT), "method"));
        // The instance is passed to the rebuilt getter as the play listener it is after the guard.
        List<AbstractInsnNode> code = real(hook);
        assertTrue(code.get(1) instanceof TypeInsnNode guard && guard.getOpcode() == Opcodes.INSTANCEOF && guard.desc.equals(LISTENER));
        boolean castThenGet = false;
        for (int i = 0; i + 1 < code.size(); i++) {
            if (code.get(i) instanceof TypeInsnNode cast && cast.getOpcode() == Opcodes.CHECKCAST && cast.desc.equals(LISTENER)
                    && code.get(i + 1) instanceof MethodInsnNode call && call.name.equals("getCommands")
                    && call.desc.equals("(L" + LISTENER + ";)Lcom/mojang/brigadier/CommandDispatcher;")) {
                castThenGet = true;
            }
        }
        assertTrue(castThenGet, "the shadow read became the rebuilt getter on the cast instance");
        JsonObject json = JsonParser.parseString(new String(out.get("silk-commands.mixins.json"), StandardCharsets.UTF_8)).getAsJsonObject();
        assertTrue(json.getAsJsonArray("client").toString().contains("\"client.MixinClientPacketListenerRetromodMoved\""));
        link(out.get(moved + ".class"), moved, FABRIC_264, nestedJar(jar, "META-INF/jars/silk-commands-1.12.1.jar"));
    }

    @Test
    @DisplayName("PuzzlesLib's /enchant hook stays: its config plugin keeps it out of production by name, which a new mixin would escape")
    void puzzlesLibEnchantHook() throws Exception {
        for (Path host : List.of(FABRIC_264, NEO_264)) {
            String loader = host.equals(FABRIC_264) ? "fabric" : "neoforge";
            Path jar = WORK.resolve("survey/dl-" + loader + "263x/puzzleslib-v26.3.19-mc26.3.x+" + loader + ".jar");
            Map<String, byte[]> out = translate(jar, null, host, "26.3");
            String old = "fuzs/puzzleslib/common/mixin/EnchantCommandMixin";
            assertNull(out.get(old + "RetromodMoved.class"), loader + ": no new mixin escapes the plugin's list of development mixins");
            assertNotNull(method(node(out.get(old + ".class")), "register"), loader + ": the hook stays where the plugin skips it");
            JsonObject json = JsonParser.parseString(new String(out.get("puzzleslib.common.mixins.json"), StandardCharsets.UTF_8))
                    .getAsJsonObject();
            assertFalse(json.toString().contains("RetromodMoved"), loader + ": the config is unchanged");
        }
    }

    @Test
    @DisplayName("Without a name-keyed plugin, the /enchant hook moves to the call in registerVanillaCommands, with the caller's build context")
    void enchantHookMovesToTheCaller() throws Exception {
        for (Path host : List.of(FABRIC_264, NEO_264)) {
            String loader = host.equals(FABRIC_264) ? "fabric" : "neoforge";
            Path jar = WORK.resolve("survey/dl-" + loader + "263x/puzzleslib-v26.3.19-mc26.3.x+" + loader + ".jar");
            // PuzzlesLib's hook with its plugin taken out stands in for a mod whose /enchant hook runs in production.
            Map<String, byte[]> out = translate(jar, null, host, "26.3", files -> {
                JsonObject config = JsonParser.parseString(new String(files.get("puzzleslib.common.mixins.json"), StandardCharsets.UTF_8))
                        .getAsJsonObject();
                config.remove("plugin");
                files.put("puzzleslib.common.mixins.json", config.toString().getBytes(StandardCharsets.UTF_8));
            });
            String old = "fuzs/puzzleslib/common/mixin/EnchantCommandMixin";
            String moved = old + "RetromodMoved";
            assertNull(method(node(out.get(old + ".class")), "register"), loader + ": the old mixin no longer carries the hook");
            ClassNode newMixin = node(out.get(moved + ".class"));
            assertEquals("net/minecraft/commands/Commands", MixinRelocatedHandlers.soleTarget(newMixin));
            MethodNode redirect = method(newMixin, "retromod$register");
            String dispatcher = "Lcom/mojang/brigadier/CommandDispatcher;";
            String context = "Lnet/minecraft/commands/CommandBuildContext;";
            assertEquals("(" + dispatcher + dispatcher + "Lnet/minecraft/commands/Commands$CommandSelection;" + context + ")V", redirect.desc);
            assertTrue((redirect.access & Opcodes.ACC_STATIC) != 0 && (redirect.access & Opcodes.ACC_PRIVATE) != 0);
            AnnotationNode annotation = annotation(redirect, "Lorg/spongepowered/asm/mixin/injection/Redirect;");
            assertEquals(List.of("registerVanillaCommands(" + dispatcher + "Lnet/minecraft/commands/Commands$CommandSelection;" + context + ")V"),
                    value(annotation, "method"));
            AnnotationNode at = (AnnotationNode) ((List<?>) value(annotation, "at")).get(0);
            assertEquals("Lnet/minecraft/server/commands/EnchantCommand;register(" + dispatcher + ")V", value(at, "target"));
            // The old body is a unique helper the redirect calls with the call's dispatcher and the caller's context.
            MethodNode helper = method(newMixin, "register");
            assertEquals("(" + dispatcher + context + "Lorg/spongepowered/asm/mixin/injection/callback/CallbackInfo;)V", helper.desc);
            assertNotNull(annotation(helper, "Lorg/spongepowered/asm/mixin/Unique;"));
            JsonObject json = JsonParser.parseString(new String(out.get("puzzleslib.common.mixins.json"), StandardCharsets.UTF_8))
                    .getAsJsonObject();
            assertTrue(json.getAsJsonArray("mixins").toString().contains("\"EnchantCommandMixinRetromodMoved\""));
            link(out.get(moved + ".class"), moved, host, jar);
        }
    }

    @Test
    @DisplayName("Nerb's recipe book visibility check moves to AbstractWidget; Controlify's overridable splash handler stays")
    void recipeBookHookMovesAndOverridableHandlerStays() throws Exception {
        for (Path host : List.of(FABRIC_264, NEO_264)) {
            String loader = host.equals(FABRIC_264) ? "fabric" : "neoforge";
            // Controlify's Player hook is an empty protected handler that its LocalPlayer mixin overrides to rumble.
            Path controlify = WORK.resolve("survey/dl-" + loader + "263/controlify-4.0.0-beta.1+mc26.3-universal.jar");
            Map<String, byte[]> out = translate(controlify, null, host, "26.3");
            String old = "dev/isxander/controlify/mixins/feature/rumble/waterland/PlayerMixin";
            assertNull(out.get(old + "RetromodMoved.class"), loader + ": an overridable handler does not move");
            assertNotNull(method(node(out.get(old + ".class")), "splashRumble"), loader + ": and stays in its mixin");
            Path nerb = WORK.resolve("survey/dl-" + loader + "263x/nerb-" + loader + "-0.6.2+26.3.jar");
            out = translate(nerb, null, host, "26.3");
            String moved = "it/hurts/shatterbyte/nerb/common/mixin/RecipeBookComponentMixinRetromodMoved";
            ClassNode node = node(out.get(moved + ".class"));
            assertNotNull(node, loader + ": the visibility hook moved");
            assertEquals("net/minecraft/client/gui/components/AbstractWidget", MixinRelocatedHandlers.soleTarget(node));
            MethodNode hook = method(node, "onIsVisible");
            assertEquals(Boolean.TRUE, value(annotation(hook, INJECT), "cancellable"));
            assertGuard(hook, "net/minecraft/client/gui/screens/recipebook/RecipeBookComponent", Opcodes.RETURN);
            link(out.get(moved + ".class"), moved, host, nerb);
        }
    }

    @Test
    @DisplayName("Snowball hooks move to ThrowableBallProjectile: a cast of this, a field that holds this, and a wrapped method")
    void snowballHooks() throws Exception {
        String snowball = "net/minecraft/world/entity/projectile/throwableitemprojectile/Snowball";
        String ball = "net/minecraft/world/entity/projectile/throwableitemprojectile/ThrowableBallProjectile";
        Path snow = WORK.resolve("survey/dl-fabric263x/SnowRealMagic-mc26.3-Fabric-26.3.5.jar");
        Map<String, byte[]> out = translate(snow, null, FABRIC_264, "26.3");
        String moved = "snownee/snow/mixin/SnowballMixinRetromodMoved";
        ClassNode node = node(out.get(moved + ".class"));
        assertEquals(ball, MixinRelocatedHandlers.soleTarget(node));
        assertGuard(method(node, "srm_addSnowToLeaves"), snowball, Opcodes.RETURN);
        link(out.get(moved + ".class"), moved, FABRIC_264, snow);
        // Subtle Effects reads a final field it set to this cast to Snowball; the moved hook reads this cast instead.
        Path subtle = WORK.resolve("survey/dl-fabric263x/SubtleEffects-fabric-26.3-1.15.3.jar");
        out = translate(subtle, null, FABRIC_264, "26.3");
        moved = "einstein/subtle_effects/mixin/client/entity/SnowballMixinRetromodMoved";
        node = node(out.get(moved + ".class"));
        MethodNode hook = method(node, "handleEntityEvent");
        assertGuard(hook, snowball, Opcodes.RETURN);
        assertTrue(node.fields.isEmpty(), "the field that held the instance stays with the old mixin");
        for (AbstractInsnNode insn : hook.instructions) {
            assertFalse(insn instanceof FieldInsnNode field && field.name.equals("subtleEffects$me"), "no read of the old field is left");
        }
        link(out.get(moved + ".class"), moved, FABRIC_264, subtle);
        assertNotNull(method(node(out.get("einstein/subtle_effects/mixin/client/entity/SnowballMixin.class")), "<init>"),
                "the old mixin keeps its constructor, which sets the field for its other code");
        // Friends and Foes wraps the whole method; another instance runs it through the wrapper's operation untouched.
        Path friends = WORK.resolve("survey/dl-fabric263x/friendsandfoes-fabric-5.0.7+mc26.3.jar");
        out = translate(friends, null, FABRIC_264, "26.3");
        moved = "com/faboslav/friendsandfoes/common/mixin/SnowballEntityMixinRetromodMoved";
        node = node(out.get(moved + ".class"));
        hook = method(node, "friendsandfoes$snowballDamage");
        List<AbstractInsnNode> code = real(hook);
        assertTrue(code.get(1) instanceof TypeInsnNode guard && guard.getOpcode() == Opcodes.INSTANCEOF && guard.desc.equals(snowball));
        boolean callsOriginal = false;
        for (AbstractInsnNode insn : code.subList(0, 12)) {
            if (insn instanceof MethodInsnNode call && call.name.equals("call")) callsOriginal = true;
        }
        assertTrue(callsOriginal, "the guard hands another instance to the operation");
        link(out.get(moved + ".class"), moved, FABRIC_264, friends);
    }

    @Test
    @DisplayName("Yumi's crash report hook follows populateBlockDetails, static and unchanged, to CrashReportUtil")
    void staticMoveToAnotherClass() throws Exception {
        Path jar = WORK.resolve("survey/dl-fabric263x/lambdynamiclights-4.13.1+26.3.jar");
        Map<String, byte[]> out = translate(jar, "META-INF/jars/yumi-mc-foundation-1.1.3+26.2.jar", FABRIC_264, "26.2");
        String moved = "dev/yumi/mc/core/mixin/crash/CrashReportCategoryMixinRetromodMoved";
        ClassNode node = node(out.get(moved + ".class"));
        assertEquals("net/minecraft/CrashReportUtil", MixinRelocatedHandlers.soleTarget(node));
        MethodNode hook = method(node, "yumi$onPopulateBlockCrashDetails");
        assertTrue((hook.access & Opcodes.ACC_STATIC) != 0 && (hook.access & Opcodes.ACC_PRIVATE) != 0);
        assertEquals(List.of("populateBlockDetails(Lnet/minecraft/CrashReportCategory;Lnet/minecraft/world/level/LevelHeightAccessor;"
                + "Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)V"), value(annotation(hook, INJECT), "method"));
        assertFalse(real(hook).get(0) instanceof TypeInsnNode, "a static hook has no instance to check");
        JsonObject json = JsonParser.parseString(new String(out.get("yumi_mc_core.mixins.json"), StandardCharsets.UTF_8)).getAsJsonObject();
        assertTrue(json.getAsJsonArray("mixins").toString().contains("\"crash.CrashReportCategoryMixinRetromodMoved\""));
        link(out.get(moved + ".class"), moved, FABRIC_264, nestedJar(jar, "META-INF/jars/yumi-mc-foundation-1.1.3+26.2.jar"));
    }

    /** A jar nested in another, written out so a class loader can read it. */
    private static Path nestedJar(Path outer, String entry) throws IOException {
        Path nested = Files.createTempFile("retromod-nested", ".jar");
        nested.toFile().deleteOnExit();
        Files.write(nested, entries(Files.readAllBytes(outer)).get(entry));
        return nested;
    }

    private static void assertGuard(MethodNode hook, String old, int otherwise) {
        assertNotNull(hook);
        List<AbstractInsnNode> code = real(hook);
        assertEquals(Opcodes.ALOAD, code.get(0).getOpcode());
        assertTrue(code.get(1) instanceof TypeInsnNode type && type.getOpcode() == Opcodes.INSTANCEOF && type.desc.equals(old),
                "the hook first checks the instance is " + old);
        assertEquals(Opcodes.IFNE, code.get(2).getOpcode());
        assertEquals(otherwise, code.get(3).getOpcode());
    }

    @Test
    @DisplayName("On a 26.3 host nothing moves: the method is still where the mixin names it")
    void leaves263HostAlone() throws Exception {
        Path jar = WORK.resolve("survey/dl-fabric263x/minihud-fabric-26.3-0.41.3.jar");
        Path client = FABRIC_263.resolve("client-26.3.jar");
        assumeTrue(Files.isRegularFile(jar) && Files.isRegularFile(client), "local test material");
        RetromodTransformer t = transformerOn(client);
        // A 26.3 host takes no 26.3 to 26.4 step, so nothing registers a move; register one anyway to prove the host check.
        MixinRelocations.registerSuperclassMove(t, LISTENER, "handleCommands",
                "(Lnet/minecraft/network/protocol/game/ClientboundCommandsPacket;)V", COMMON_LISTENER);
        byte[] bytes = Files.readAllBytes(jar);
        assertTrue(MixinRelocations.applyToJarBytes(bytes, t) == bytes, "a 26.3 host keeps the jar as it was");
    }

    // ---- assertions ----

    private static void assertCommandTreeHookMoved(Map<String, byte[]> out, String old, String moved, String handler, String config,
            String entry) {
        ClassNode oldMixin = node(out.get(old + ".class"));
        assertNull(method(oldMixin, handler), "the old mixin no longer carries the hook");
        assertNotNull(method(oldMixin, "<init>"), "the old mixin keeps its other members");
        ClassNode newMixin = node(out.get(moved + ".class"));
        assertNotNull(newMixin, "the new mixin is in the jar");
        assertEquals(COMMON_LISTENER, MixinRelocatedHandlers.soleTarget(newMixin));
        assertEquals("java/lang/Object", newMixin.superName);
        MethodNode hook = method(newMixin, handler);
        assertNotNull(hook);
        AnnotationNode inject = annotation(hook, INJECT);
        assertEquals(List.of(HANDLE_COMMANDS), value(inject, "method"));
        // The guard: this instanceof ClientPacketListener, or return.
        List<AbstractInsnNode> code = real(hook);
        assertEquals(Opcodes.ALOAD, code.get(0).getOpcode());
        assertTrue(code.get(1) instanceof TypeInsnNode type && type.getOpcode() == Opcodes.INSTANCEOF && type.desc.equals(LISTENER));
        assertEquals(Opcodes.IFNE, code.get(2).getOpcode());
        assertEquals(Opcodes.RETURN, code.get(3).getOpcode());
        JsonObject json = JsonParser.parseString(new String(out.get(config), StandardCharsets.UTF_8)).getAsJsonObject();
        assertTrue(json.getAsJsonArray("client").toString().contains("\"" + entry + "\""), "the config lists the new mixin on the client side");
        assertFalse(json.getAsJsonArray("mixins").toString().contains(entry), "and only there");
    }

    // ---- the real path ----

    @Test
    @DisplayName("A mod declared for 26.4 takes no 26.3 to 26.4 step, so the step's moves leave its jar as it was")
    void modDeclaredFor264TakesNoMove() throws Exception {
        Path jar = WORK.resolve("survey/dl-fabric263x/minihud-fabric-26.3-0.41.3.jar");
        Path client = FABRIC_264.resolve("client-26.4.jar");
        assumeTrue(Files.isRegularFile(jar) && Files.isRegularFile(client), "local test material");
        String target = com.retromod.core.RetromodVersion.TARGET_MC_VERSION;
        RetromodTransformer t = transformerOn(client);
        try {
            com.retromod.core.RetromodVersion.TARGET_MC_VERSION = "26.4";
            registerChain(t, "fabric", "26.3");
            byte[] bytes = Files.readAllBytes(jar);
            t.setModSourceVersion("26.4");
            assertTrue(MixinRelocations.applyToJarBytes(bytes, t) == bytes, "a 26.4 mod's chain registered no move");
            // The same transformer moves the hook for a mod whose chain holds the step, so the check above is not empty.
            t.setModSourceVersion("26.3");
            assertFalse(MixinRelocations.applyToJarBytes(bytes, t) == bytes, "a 26.3 mod's chain holds the step's moves");
        } finally {
            com.retromod.core.RetromodVersion.TARGET_MC_VERSION = target;
        }
    }

    /** A mod's jar as the real path translates it for 26.4: the mod's chain, every mixin through the class passes, then this pass. */
    static Map<String, byte[]> translate(Path jar, String nested, Path hostDir, String source) throws Exception {
        return translate(jar, nested, hostDir, source, files -> { });
    }

    /** As above, after {@code edit} changes the mod's files. */
    static Map<String, byte[]> translate(Path jar, String nested, Path hostDir, String source,
            java.util.function.Consumer<Map<String, byte[]>> edit) throws Exception {
        Path client = hostDir.resolve("client-26.4.jar");
        assumeTrue(Files.isRegularFile(jar) && Files.isRegularFile(client), jar + " and the 26.4 host are local test material");
        byte[] bytes = Files.readAllBytes(jar);
        if (nested != null) bytes = entries(bytes).get(nested);
        Map<String, byte[]> entries = entries(bytes);
        edit.accept(entries);
        String loader = hostDir.equals(NEO_264) ? "neoforge" : "fabric";
        String target = com.retromod.core.RetromodVersion.TARGET_MC_VERSION;
        RetromodTransformer t = transformerOn(client);
        try {
            com.retromod.core.RetromodVersion.TARGET_MC_VERSION = "26.4";
            if (loader.equals("fabric") && !com.retromod.core.RetromodVersion.isUnobfuscatedTarget(source)) {
                com.retromod.mapping.IntermediaryToMojangMapper.applyTo(t);
            }
            registerChain(t, loader, source);
            t.setModSourceVersion(source);
            Map<String, byte[]> classes = new LinkedHashMap<>();
            for (Map.Entry<String, byte[]> entry : entries.entrySet()) {
                if (entry.getKey().endsWith(".class")) classes.put(entry.getKey().substring(0, entry.getKey().length() - 6), entry.getValue());
            }
            MixinCompatibilityTransformer mixins = new MixinCompatibilityTransformer(t);
            try (var scope = t.pushJarClassBytesProvider(classes::get);
                    var shared = RetromodTransformer.getInstance().pushJarClassBytesProvider(classes::get)) {
                for (Map.Entry<String, byte[]> entry : classes.entrySet()) {
                    if (!new String(entry.getValue(), StandardCharsets.ISO_8859_1).contains("Lorg/spongepowered/asm/mixin/Mixin;")) continue;
                    byte[] data = mixins.transformMixinClass(entry.getValue());
                    data = t.transformClass(data, entry.getKey() + ".class");
                    entries.put(entry.getKey() + ".class", mixins.applyPostRemapRepairs(data));
                }
            }
            return entries(MixinRelocations.applyToJarBytes(jarOf(entries), t));
        } finally {
            com.retromod.core.RetromodVersion.TARGET_MC_VERSION = target;
        }
    }

    /** Registers each step of the loader's chain from {@code source} to 26.4 as its own step, as the game and the CLI do. */
    private static void registerChain(RetromodTransformer t, String loader, String source) {
        com.retromod.shim.ShimRegistry registry = new com.retromod.shim.ShimRegistry();
        java.util.ServiceLoader.load(com.retromod.core.VersionShim.class).forEach(registry::register);
        for (com.retromod.core.VersionShim shim : registry.findShimChain(loader, source, "26.4")) {
            try (var step = t.registeringStep(shim)) {
                shim.registerRedirects(t);
            }
        }
    }

    /** Loads a class over the host's jars and the mod's jar, and links it, which runs the JVM's verifier. */
    static void link(byte[] bytes, String name, Path hostDir, Path modJar) throws Exception {
        List<URL> urls = new ArrayList<>();
        try (var files = Files.list(hostDir)) {
            for (Path file : files.filter(f -> f.toString().endsWith(".jar")).toList()) urls.add(file.toUri().toURL());
        }
        urls.add(modJar.toUri().toURL());
        urls.add(org.spongepowered.asm.mixin.injection.callback.CallbackInfo.class.getProtectionDomain().getCodeSource().getLocation());
        try (URLClassLoader host = new URLClassLoader(urls.toArray(URL[]::new), ClassLoader.getPlatformClassLoader())) {
            String binary = name.replace('/', '.');
            // MixinExtras ships inside the loaders, which the host folders do not hold; a stand-in of its Operation serves.
            String operation = "com.llamalad7.mixinextras.injector.wrapoperation.Operation";
            ClassLoader child = new ClassLoader(host) {
                @Override
                protected Class<?> loadClass(String className, boolean resolve) throws ClassNotFoundException {
                    if (!className.equals(binary) && !className.equals(operation)) return super.loadClass(className, resolve);
                    synchronized (getClassLoadingLock(className)) {
                        Class<?> loaded = findLoadedClass(className);
                        if (loaded != null) return loaded;
                        byte[] defined = className.equals(binary) ? bytes : operationStandIn();
                        return defineClass(className, defined, 0, defined.length);
                    }
                }
            };
            assertTrue(Class.forName(binary, false, child).getDeclaredMethods().length > 0);
        }
    }

    private static byte[] operationStandIn() {
        org.objectweb.asm.ClassWriter cw = new org.objectweb.asm.ClassWriter(0);
        cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC | Opcodes.ACC_INTERFACE | Opcodes.ACC_ABSTRACT,
                "com/llamalad7/mixinextras/injector/wrapoperation/Operation", null, "java/lang/Object", null);
        cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT | Opcodes.ACC_VARARGS, "call", "([Ljava/lang/Object;)Ljava/lang/Object;",
                null, null).visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    static RetromodTransformer transformerOn(Path jar) throws Exception {
        java.lang.reflect.Constructor<RetromodTransformer> constructor = RetromodTransformer.class.getDeclaredConstructor();
        constructor.setAccessible(true);
        RetromodTransformer transformer = constructor.newInstance();
        transformer.initFuzzyResolver(jar);
        return transformer;
    }

    static Map<String, byte[]> entries(byte[] jar) throws IOException {
        Map<String, byte[]> entries = new LinkedHashMap<>();
        try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(jar))) {
            for (ZipEntry entry; (entry = in.getNextEntry()) != null; ) {
                if (!entry.isDirectory()) entries.putIfAbsent(entry.getName(), in.readAllBytes());
            }
        }
        return entries;
    }

    static byte[] jarOf(Map<String, byte[]> entries) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream out = new ZipOutputStream(bytes)) {
            for (Map.Entry<String, byte[]> entry : entries.entrySet()) {
                out.putNextEntry(new ZipEntry(entry.getKey()));
                out.write(entry.getValue());
                out.closeEntry();
            }
        }
        return bytes.toByteArray();
    }

    static ClassNode node(byte[] bytes) {
        if (bytes == null) return null;
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        return node;
    }

    static MethodNode method(ClassNode node, String name) {
        for (MethodNode method : node.methods) if (method.name.equals(name)) return method;
        return null;
    }

    static AnnotationNode annotation(MethodNode method, String desc) {
        for (List<AnnotationNode> list : java.util.Arrays.asList(method.visibleAnnotations, method.invisibleAnnotations)) {
            if (list == null) continue;
            for (AnnotationNode annotation : list) if (annotation.desc.equals(desc)) return annotation;
        }
        return null;
    }

    static Object value(AnnotationNode annotation, String key) {
        for (int i = 0; annotation.values != null && i + 1 < annotation.values.size(); i += 2) {
            if (key.equals(annotation.values.get(i))) return annotation.values.get(i + 1);
        }
        return null;
    }

    static List<AbstractInsnNode> real(MethodNode method) {
        List<AbstractInsnNode> code = new ArrayList<>();
        for (AbstractInsnNode insn : method.instructions) if (insn.getOpcode() >= 0) code.add(insn);
        return code;
    }
}
