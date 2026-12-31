/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim;

import com.retromod.core.ClassResourceInspector;
import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import com.retromod.mixin.MixinCompatibilityTransformer;
import com.retromod.shim.common.Mc26_2To26_3CoreMoves;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.AnnotationVisitor;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Handle;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.zip.ZipFile;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Minecraft 26.3 repackaged its rendering library and renamed a handful of vanilla classes. A class
 * move is only correct when the old name really is gone and the new one really exists, so these
 * tests check the shipped table against the 26.2 and 26.3 jars rather than trusting the harvester.
 */
class Mc26_2To26_3CoreMovesTest {

    private static final String OVERLAY = "net/minecraft/client/gui/screens/Overlay";
    private static final String SCREEN = "net/minecraft/client/gui/screens/Screen";
    private static final String SHADER_MANAGER = "net/minecraft/client/renderer/ShaderManager";
    private static final String MINECRAFT = "net/minecraft/client/Minecraft";
    private static final String GUI = "net/minecraft/client/gui/Gui";
    private static final String CHAT_LISTENER = "Lnet/minecraft/client/multiplayer/chat/ChatListener;";
    private static final String MOD = "mod/Calls";
    private static final String MOD_OVERLAY = "mod/ModOverlay";

    private final String savedTarget = RetromodVersion.TARGET_MC_VERSION;
    private final ClassLoader savedHost = ClassResourceInspector.offlineHost();

    @TempDir
    Path dir;

    @AfterEach
    void clearRedirects() {
        RetromodTransformer.getInstance().clearRedirectsForTesting();
        RetromodVersion.TARGET_MC_VERSION = savedTarget;
        ClassResourceInspector.setOfflineHost(savedHost);
    }

    private static Map<String, String> moves() {
        RetromodTransformer t = RetromodTransformer.getInstance();
        t.clearRedirectsForTesting();
        Mc26_2To26_3CoreMoves.register(t);
        return t.getClassRedirects();
    }

    @Test
    @DisplayName("The rendering repackage and the vanilla renames are both registered")
    void tableCoversBothHalvesOfTheJump() {
        Map<String, String> moves = moves();

        assertEquals("com/mojang/renderpearl/api/GpuFormat",
                moves.get("com/mojang/blaze3d/GpuFormat"),
                "the rendering library moved to renderpearl");
        assertEquals("net/minecraft/world/entity/monster/Enderman",
                moves.get("net/minecraft/world/entity/monster/EnderMan"),
                "26.3 corrected this capitalization, and mods reference it constantly");
        assertEquals("net/minecraft/world/level/block/RedstoneWireBlock",
                moves.get("net/minecraft/world/level/block/RedStoneWireBlock"));

        long renderpearl = moves.values().stream()
                .filter(v -> v.startsWith("com/mojang/renderpearl/")).count();
        assertTrue(renderpearl >= 150,
                "the repackage is the bulk of the jump, saw " + renderpearl);
    }

    @Test
    @DisplayName("No move collides with a class 26.3 still ships under its old name")
    void noMoveHijacksALiveClass() throws Exception {
        Path host = hostJar("26.3");
        Assumptions.assumeTrue(host != null, "26.3 jar present");
        Set<String> present = classNames(host);
        present.addAll(authlibClasses("26.3"));

        for (Map.Entry<String, String> move : moves().entrySet()) {
            assertFalse(present.contains(move.getKey()),
                    "26.3 still declares " + move.getKey()
                            + ", so redirecting it would hijack a live class");
            // A removed class may point at a stand-in, such as a generated base or the loot number
            // provider, which Retromod embeds into the mod itself.
            boolean standIn = move.getValue().startsWith("com/retromod/")
                    && RetromodTransformer.getInstance().getSyntheticClasses()
                            .containsKey(move.getValue());
            assertTrue(present.contains(move.getValue()) || standIn,
                    "26.3 does not declare " + move.getValue() + ", so the move points nowhere");
        }
    }

    @Test
    @DisplayName("Every move starts from a class 26.2 actually had")
    void everyMoveStartsFromARealOldClass() throws Exception {
        Path host = hostJar("26.2");
        Assumptions.assumeTrue(host != null, "26.2 jar present");
        Set<String> present = classNames(host);
        present.addAll(authlibClasses("26.2"));

        for (String old : moves().keySet()) {
            assertTrue(present.contains(old),
                    old + " is not in 26.2, so nothing would ever match this move");
        }
    }

    @Test
    @DisplayName("SignText.setColor is pinned to 26.3's withColor, which the fuzzy resolver will not guess")
    void signTextSetColorBecomesWithColor() throws Exception {
        moves();
        String signText = "net/minecraft/world/level/block/entity/SignText";
        String desc = "(Lnet/minecraft/world/item/DyeColor;)L" + signText + ";";
        RetromodTransformer.MethodTarget target = RetromodTransformer.getInstance().getMethodRedirects()
                .get(new RetromodTransformer.MethodKey(signText, "setColor", desc));
        assertNotNull(target, "SignText.setColor must be redirected on 26.3");
        assertEquals(new RetromodTransformer.MethodTarget(signText, "withColor", desc, false), target);

        // When the jars are here, the old name must be 26.2's and the new one 26.3's.
        for (String[] side : new String[][]{{"26.2", "setColor"}, {"26.3", "withColor"}}) {
            Path jar = hostJar(side[0]);
            if (jar == null) continue;
            assertTrue(declaresMethod(jar, signText, side[1], desc),
                    side[0] + " must declare SignText." + side[1] + desc);
        }
    }

    @Test
    @DisplayName("Calls to Overlay.isPauseScreen, also through a mod's own overlay, reach 26.3's isPausing; Screen keeps its method")
    void overlayPauseCallsFollowTheRename() {
        RetromodVersion.TARGET_MC_VERSION = "26.4.1";
        moves();

        MethodNode paused = method(transform(Map.of(MOD, modCalls(), MOD_OVERLAY, modOverlay())).get(MOD), "paused");

        assertEquals(List.of(OVERLAY + ".isPausing()Z", OVERLAY + ".isPausing()Z", SCREEN + ".isPauseScreen()Z"), calls(paused),
                "the mod's overlay inherits the check, so its call goes to the overlay's new method");
    }

    @Test
    @DisplayName("A method reference to Overlay.isPauseScreen names 26.3's isPausing")
    void overlayPauseReferenceFollowsTheRename() {
        RetromodVersion.TARGET_MC_VERSION = "26.4.1";
        moves();

        MethodNode check = method(transform(Map.of(MOD, modCalls())).get(MOD), "pauseCheck");

        InvokeDynamicInsnNode reference = null;
        for (AbstractInsnNode insn : check.instructions) if (insn instanceof InvokeDynamicInsnNode indy) reference = indy;
        assertNotNull(reference);
        Handle target = (Handle) reference.bsmArgs[1];
        assertEquals(OVERLAY + ".isPausing()Z", target.getOwner() + "." + target.getName() + target.getDesc());
    }

    @Test
    @DisplayName("A bare mixin selector on Overlay.isPauseScreen names 26.3's isPausing")
    void overlayPauseSelectorFollowsTheRename() {
        RetromodVersion.TARGET_MC_VERSION = "26.4.1";
        moves();

        byte[] out = new MixinCompatibilityTransformer(RetromodTransformer.getInstance()).transformMixinClass(pauseMixin());

        assertEquals(List.of("isPausing"), selector(out));
    }

    @Test
    @DisplayName("A read of ShaderManager.compilationCache becomes 26.3's postChains, typed as its renamed cache")
    void shaderCacheFieldFollowsTheRename() {
        RetromodVersion.TARGET_MC_VERSION = "26.4.1";
        moves();

        MethodNode cache = method(transform(Map.of(MOD, modCalls())).get(MOD), "cache");

        FieldInsnNode read = null;
        for (AbstractInsnNode insn : cache.instructions) if (insn instanceof FieldInsnNode field) read = field;
        assertNotNull(read);
        assertEquals(SHADER_MANAGER + ".postChains:L" + SHADER_MANAGER + "$PostChainCache;", read.owner + "." + read.name + ":" + read.desc);
    }

    @Test
    @DisplayName("On a host shaped like 26.4, where Minecraft reaches the chat listener through gui, the old getter goes to the helper")
    void chatListenerGetterReachesGuiOn264() throws Exception {
        RetromodVersion.TARGET_MC_VERSION = "26.4.1";
        ClassResourceInspector.setOfflineHost(new URLClassLoader(new URL[] {host264().toUri().toURL()}, null));
        moves();

        MethodNode listener = method(transform(Map.of(MOD, modCalls())).get(MOD), "listener");

        assertEquals(List.of("com/retromod/generated/LegacyMovedMembers263.chatListener(L" + MINECRAFT + ";)" + CHAT_LISTENER),
                calls(listener));
    }

    /** The mod's calls: the pause check on an overlay, its own overlay and a screen, as a reference, the shader cache and the chat listener. */
    private static byte[] modCalls() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC | Opcodes.ACC_SUPER, MOD, null, "java/lang/Object", null);
        MethodVisitor paused = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "paused",
                "(L" + OVERLAY + ";L" + MOD_OVERLAY + ";L" + SCREEN + ";)V", null, null);
        paused.visitCode();
        String[] owners = {OVERLAY, MOD_OVERLAY, SCREEN};
        for (int i = 0; i < owners.length; i++) {
            paused.visitVarInsn(Opcodes.ALOAD, i);
            paused.visitMethodInsn(Opcodes.INVOKEVIRTUAL, owners[i], "isPauseScreen", "()Z", false);
            paused.visitInsn(Opcodes.POP);
        }
        paused.visitInsn(Opcodes.RETURN);
        paused.visitMaxs(0, 0);
        paused.visitEnd();
        // Overlay::isPauseScreen as a predicate.
        MethodVisitor reference = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "pauseCheck", "()Ljava/util/function/Predicate;",
                null, null);
        reference.visitCode();
        Handle metafactory = new Handle(Opcodes.H_INVOKESTATIC, "java/lang/invoke/LambdaMetafactory", "metafactory",
                "(Ljava/lang/invoke/MethodHandles$Lookup;Ljava/lang/String;Ljava/lang/invoke/MethodType;Ljava/lang/invoke/MethodType;"
                        + "Ljava/lang/invoke/MethodHandle;Ljava/lang/invoke/MethodType;)Ljava/lang/invoke/CallSite;", false);
        reference.visitInvokeDynamicInsn("test", "()Ljava/util/function/Predicate;", metafactory, Type.getType("(Ljava/lang/Object;)Z"),
                new Handle(Opcodes.H_INVOKEVIRTUAL, OVERLAY, "isPauseScreen", "()Z", false), Type.getType("(L" + OVERLAY + ";)Z"));
        reference.visitInsn(Opcodes.ARETURN);
        reference.visitMaxs(0, 0);
        reference.visitEnd();
        MethodVisitor cache = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "cache", "(L" + SHADER_MANAGER + ";)Ljava/lang/Object;",
                null, null);
        cache.visitCode();
        cache.visitVarInsn(Opcodes.ALOAD, 0);
        cache.visitFieldInsn(Opcodes.GETFIELD, SHADER_MANAGER, "compilationCache", "L" + SHADER_MANAGER + "$CompilationCache;");
        cache.visitInsn(Opcodes.ARETURN);
        cache.visitMaxs(0, 0);
        cache.visitEnd();
        MethodVisitor listener = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "listener", "(L" + MINECRAFT + ";)" + CHAT_LISTENER,
                null, null);
        listener.visitCode();
        listener.visitVarInsn(Opcodes.ALOAD, 0);
        listener.visitMethodInsn(Opcodes.INVOKEVIRTUAL, MINECRAFT, "getChatListener", "()" + CHAT_LISTENER, false);
        listener.visitInsn(Opcodes.ARETURN);
        listener.visitMaxs(0, 0);
        listener.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    /** A mod's loading overlay that inherits the pause check. */
    private static byte[] modOverlay() {
        ClassWriter cw = new ClassWriter(0);
        cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC | Opcodes.ACC_SUPER, MOD_OVERLAY, null, OVERLAY, null);
        cw.visitEnd();
        return cw.toByteArray();
    }

    /** {@code @Mixin(Overlay.class)} with {@code @ModifyReturnValue(method = "isPauseScreen", at = @At("RETURN"))}. */
    private static byte[] pauseMixin() {
        ClassWriter cw = new ClassWriter(0);
        cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, "mod/mixin/OverlayMixin", null, "java/lang/Object", null);
        AnnotationVisitor mixin = cw.visitAnnotation("Lorg/spongepowered/asm/mixin/Mixin;", false);
        AnnotationVisitor targets = mixin.visitArray("value");
        targets.visit(null, Type.getObjectType(OVERLAY));
        targets.visitEnd();
        mixin.visitEnd();
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PRIVATE, "mod$pause", "(Z)Z", null, null);
        AnnotationVisitor modify = mv.visitAnnotation("Lcom/llamalad7/mixinextras/injector/ModifyReturnValue;", false);
        AnnotationVisitor method = modify.visitArray("method");
        method.visit(null, "isPauseScreen");
        method.visitEnd();
        AnnotationVisitor at = modify.visitArray("at");
        AnnotationVisitor point = at.visitAnnotation(null, "Lorg/spongepowered/asm/mixin/injection/At;");
        point.visit("value", "RETURN");
        point.visitEnd();
        at.visitEnd();
        modify.visitEnd();
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ILOAD, 1);
        mv.visitInsn(Opcodes.IRETURN);
        mv.visitMaxs(1, 2);
        mv.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    /** A host jar shaped like 26.4: Minecraft has a public gui and no getChatListener, and Gui has chatListener(). */
    private Path host264() throws Exception {
        ClassWriter minecraft = new ClassWriter(0);
        minecraft.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, MINECRAFT, null, "java/lang/Object", null);
        minecraft.visitField(Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL, "gui", "L" + GUI + ";", null, null).visitEnd();
        minecraft.visitEnd();
        ClassWriter gui = new ClassWriter(0);
        gui.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, GUI, null, "java/lang/Object", null);
        gui.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, "chatListener", "()" + CHAT_LISTENER, null, null).visitEnd();
        gui.visitEnd();
        Path jar = dir.resolve("client-26.4.jar");
        try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(jar))) {
            for (ClassWriter cw : List.of(minecraft, gui)) {
                byte[] bytes = cw.toByteArray();
                out.putNextEntry(new JarEntry(new ClassReader(bytes).getClassName() + ".class"));
                out.write(bytes);
                out.closeEntry();
            }
        }
        return jar;
    }

    /** The mod's classes transformed together, so a call through the mod's own overlay finds its superclass. */
    private static Map<String, byte[]> transform(Map<String, byte[]> mod) {
        RetromodTransformer t = RetromodTransformer.getInstance();
        Map<String, byte[]> out = new java.util.HashMap<>();
        try (var scope = t.pushJarClassBytesProvider(mod::get)) {
            mod.forEach((name, bytes) -> out.put(name, t.transformClass(bytes, name + ".class")));
        }
        return out;
    }

    private static List<String> calls(MethodNode method) {
        List<String> calls = new ArrayList<>();
        for (AbstractInsnNode insn : method.instructions) {
            if (insn instanceof MethodInsnNode call) calls.add(call.owner + "." + call.name + call.desc);
        }
        return calls;
    }

    private static List<?> selector(byte[] mixin) {
        ClassNode node = new ClassNode();
        new ClassReader(mixin).accept(node, 0);
        for (MethodNode method : node.methods) {
            if (method.invisibleAnnotations == null) continue;
            for (AnnotationNode annotation : method.invisibleAnnotations) {
                for (int i = 0; i + 1 < annotation.values.size(); i += 2) {
                    if (annotation.values.get(i).equals("method")) return (List<?>) annotation.values.get(i + 1);
                }
            }
        }
        return null;
    }

    private static MethodNode method(byte[] bytes, String name) {
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        return node.methods.stream().filter(m -> m.name.equals(name)).findFirst().orElseThrow();
    }

    private static boolean declaresMethod(Path jar, String owner, String name, String desc) throws Exception {
        try (ZipFile zip = new ZipFile(jar.toFile())) {
            var entry = zip.getEntry(owner + ".class");
            if (entry == null) return false;
            org.objectweb.asm.tree.ClassNode node = new org.objectweb.asm.tree.ClassNode();
            try (var in = zip.getInputStream(entry)) {
                new org.objectweb.asm.ClassReader(in).accept(node, org.objectweb.asm.ClassReader.SKIP_CODE);
            }
            return node.methods.stream().anyMatch(m -> m.name.equals(name) && m.desc.equals(desc));
        }
    }

    private static Path hostJar(String version) {
        // A pre-release wins over a plain jar of the same version. While a version is still in
        // development the newest build is the authority, and an older snapshot sitting under the
        // plain name reports a correct move as a hijack.
        Path preRelease = newestPreRelease(version);
        if (preRelease != null) return preRelease;

        String home = System.getProperty("user.home", "");
        for (Path candidate : java.util.List.of(
                Path.of(home, "Library/Application Support/PrismLauncher/libraries",
                        "com/mojang/minecraft", version, "minecraft-" + version + "-client.jar"),
                Path.of("test-jars-mixin/minecraft-" + version + "-client.jar"))) {
            if (Files.isRegularFile(candidate)) return candidate;
        }
        return null;
    }

    /**
     * The highest {@code -pre-N} jar for a version still in pre-release.
     *
     * <p>A version under development moves, and the moves table has to track the newest build
     * rather than whichever snapshot happened to be downloaded first. 26.3 moved the loot number
     * providers between snapshot 10 and pre-release 1, so validating against the older jar reported
     * a correct move as a hijack of a live class.
     */
    private static Path newestPreRelease(String version) {
        Path dir = Path.of("test-jars-mixin");
        if (!Files.isDirectory(dir)) return null;
        Path best = null;
        int bestNumber = -1;
        try (var entries = Files.list(dir)) {
            for (Path candidate : entries.toList()) {
                String name = candidate.getFileName().toString();
                java.util.regex.Matcher m = java.util.regex.Pattern
                        .compile("^minecraft-" + java.util.regex.Pattern.quote(version)
                                + "-pre-(\\d+)-client\\.jar$")
                        .matcher(name);
                if (!m.matches()) continue;
                int number = Integer.parseInt(m.group(1));
                if (number > bestNumber) { bestNumber = number; best = candidate; }
            }
        } catch (Exception ignored) {
            return null;
        }
        return best;
    }

    /**
     * The authlib moves point into the authlib jar the version ships, not the client jar: 9.0.75
     * with 26.2 and 10.0.77 with 26.3. Missing jars contribute nothing, so those moves then fail
     * loudly rather than pass unchecked.
     */
    private static Set<String> authlibClasses(String version) throws Exception {
        String authlib = switch (version) {
            case "26.2" -> "9.0.75";
            case "26.3" -> "10.0.77";
            default -> null;
        };
        if (authlib == null) return Set.of();
        Path jar = Path.of(System.getProperty("user.home", ""),
                "Library/Application Support/PrismLauncher/libraries/com/mojang/authlib",
                authlib, "authlib-" + authlib + ".jar");
        return Files.isRegularFile(jar) ? classNames(jar) : Set.of();
    }

    private static Set<String> classNames(Path jar) throws Exception {
        Set<String> names = new HashSet<>();
        try (ZipFile zip = new ZipFile(jar.toFile())) {
            zip.stream().map(java.util.zip.ZipEntry::getName)
                    .filter(n -> n.endsWith(".class"))
                    .forEach(n -> names.add(n.substring(0, n.length() - 6)));
        }
        return names;
    }
}
