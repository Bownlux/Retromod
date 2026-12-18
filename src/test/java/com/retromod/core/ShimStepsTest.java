/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. MIT License.
 */
package com.retromod.core;

import com.retromod.shim.ShimRegistration;
import com.retromod.util.McReflect;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.Consumer;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A game registration of every shim step gives each mod only the steps its own chain holds, as the CLI does. */
class ShimStepsTest {

    private static final String OLD = "net/minecraft/probe/OldHelper";
    private static final String OLDER_STEP = "net/minecraft/probe/OlderStepHelper";
    private static final String NEWER_STEP = "net/minecraft/probe/NewerStepHelper";
    private static final String EVERY_MOD = "net/minecraft/probe/EveryModHelper";
    private static final String FLAG = "shim-steps-test-flag";

    private final RetromodTransformer t = RetromodTransformer.getInstance();
    private final String host = RetromodVersion.TARGET_MC_VERSION;

    @AfterEach
    void reset() {
        t.clearRedirectsForTesting();
        McReflect.setForceNeoForge(false);
        RetromodVersion.TARGET_MC_VERSION = host;
    }

    @Test
    void anOldStepsRedirectSkipsAModItsVersionAlreadyPassed() {
        ShimRegistration.register(step("fabric", "1.21.11", "26.1", r -> redirect(r, OLDER_STEP)), t);

        assertEquals(OLDER_STEP, calledOwner("1.21.1"), "a 1.21.1 mod still crosses the 26.1 step");
        assertEquals(OLD, calledOwner("26.3"), "a 26.3 mod's chain starts after 26.1, so its call stays as built");
        assertEquals(OLD, calledOwner("26.1"), "the step's own target version already has the new shape");
        assertEquals(OLDER_STEP, calledOwner(null), "a mod whose version is unknown keeps every shim");
    }

    @Test
    void aNewerModKeepsTheNewerStepsValueWhenAnOlderStepRegistersTheSameKeyLater() {
        ShimRegistration.register(step("fabric", "26.3", "26.4", r -> redirect(r, NEWER_STEP)), t);
        ShimRegistration.register(step("fabric", "1.21.11", "26.1", r -> redirect(r, OLDER_STEP)), t);

        assertEquals(NEWER_STEP, calledOwner("26.3"), "the CLI registers only the 26.4 step for a 26.3 mod");
        assertEquals(OLDER_STEP, calledOwner("1.21.1"), "a mod that takes both steps keeps the later registration");
    }

    @Test
    void aRegistrationEveryModTakesReplacesWhatTheStepsRegisteredBeforeIt() {
        ShimRegistration.register(step("fabric", "1.21.11", "26.1", r -> redirect(r, OLDER_STEP)), t);
        // Polyfills, the intermediary names and the loader API runtime register outside any step.
        redirect(t, EVERY_MOD);

        assertEquals(EVERY_MOD, calledOwner("26.3"));
        assertEquals(EVERY_MOD, calledOwner("1.21.1"));
    }

    @Test
    void aSharedPassAnOldStepRunsReachesEveryMod() {
        ShimRegistration.register(step("fabric", "1.21.11", "26.1", r -> {
            try (var everyMod = r.registeringForEveryMod()) {
                redirect(r, EVERY_MOD);
            }
        }), t);

        assertEquals(EVERY_MOD, calledOwner("26.3"), "the CLI registers the shared 26.1 moves for every 26.x mod");
    }

    @Test
    void anApiShimsRegistrationsReachEveryMod() {
        ShimRegistration.register(new ApiProbe(), t);

        assertEquals(EVERY_MOD, calledOwner("26.3"), "API shims are registered for every mod on both paths");
    }

    @Test
    void anAdapterAnOldStepTurnedOnStaysOffForANewerMod() {
        ShimRegistration.register(step("fabric", "1.21.11", "26.1", r -> r.enablePostProcess(FLAG)), t);

        t.setModSourceVersion("26.3");
        assertFalse(t.isPostProcessEnabled(FLAG), "a 26.3 mod's chain never turns the 26.1 step's adapter on");
        t.setModSourceVersion("1.21.1");
        assertTrue(t.isPostProcessEnabled(FLAG));
        t.setModSourceVersion(null);
        assertTrue(t.isPostProcessEnabled(FLAG), "registration and unknown mods see every adapter");
    }

    @Test
    void anAdapterTwoStepsTurnOnFollowsTheNewerOne() {
        ShimRegistration.register(step("fabric", "1.21.11", "26.1", r -> r.enablePostProcess(FLAG)), t);
        ShimRegistration.register(step("fabric", "26.3", "26.4", r -> r.enablePostProcess(FLAG)), t);

        t.setModSourceVersion("26.3");
        assertTrue(t.isPostProcessEnabled(FLAG), "the 26.4 step turns it on for a 26.3 mod too");
    }

    @Test
    void onNeoForgeANeoForgeModSkipsForgeStepsWhileAForgeModTakesEveryStep(@TempDir Path dir) throws IOException {
        McReflect.setForceNeoForge(true);
        RetromodVersion.TARGET_MC_VERSION = "26.4";
        ShimRegistration.register(step("forge", "26.3", "26.4", r -> redirect(r, OLDER_STEP)), t);
        Path neoForgeMod = modJar(dir.resolve("neo.jar"), "META-INF/neoforge.mods.toml", "[26.3,)");
        Path forgeMod = modJar(dir.resolve("forge.jar"), "META-INF/mods.toml", "[1.20.1,1.21)");

        assertEquals(OLD, calledOwner("26.3", neoForgeMod), "a NeoForge mod's CLI chain holds only NeoForge steps");
        assertEquals(OLDER_STEP, calledOwner("26.3", forgeMod),
                "the CLI gives a Forge mod on NeoForge every shim the entry point registers");
    }

    @Test
    void onNeoForgeANeoForgeModTakesTheNeoForgeStepsAfterItsVersion(@TempDir Path dir) throws IOException {
        McReflect.setForceNeoForge(true);
        RetromodVersion.TARGET_MC_VERSION = "26.4";
        ShimRegistration.register(step("neoforge", "1.21.1", "1.21.2", r -> redirect(r, OLDER_STEP)), t);
        Path neoForgeMod = modJar(dir.resolve("neo.jar"), "META-INF/neoforge.mods.toml", "[1.21.1,)");

        assertEquals(OLDER_STEP, calledOwner("1.21.1", neoForgeMod));
        assertEquals(OLD, calledOwner("26.3", neoForgeMod));
    }

    // A caller of OLD.call(), transformed as a mod of the given version.
    private String calledOwner(String version) {
        return calledOwner(version, null);
    }

    private String calledOwner(String version, Path jar) {
        t.setModSourceVersion(version);
        t.setModSourceJar(jar);
        try {
            ClassNode node = new ClassNode();
            new ClassReader(t.transformClass(caller(), "probe/Caller")).accept(node, 0);
            for (MethodNode method : node.methods) {
                for (AbstractInsnNode insn : method.instructions.toArray()) {
                    if (insn instanceof MethodInsnNode call && call.name.equals("call")) return call.owner;
                }
            }
            throw new AssertionError("the probe lost its call");
        } finally {
            t.setModSourceVersion(null);
        }
    }

    private static void redirect(RetromodTransformer r, String newOwner) {
        r.registerMethodRedirect(OLD, "call", "()V", newOwner, "call", "()V");
    }

    private static byte[] caller() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "probe/Caller", null, "java/lang/Object", null);
        MethodVisitor run = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "run", "()V", null, null);
        run.visitCode();
        run.visitMethodInsn(Opcodes.INVOKESTATIC, OLD, "call", "()V", false);
        run.visitInsn(Opcodes.RETURN);
        run.visitMaxs(0, 0);
        run.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static Path modJar(Path jar, String tomlEntry, String minecraftRange) throws IOException {
        String toml = "modLoader=\"javafml\"\nloaderVersion=\"[1,)\"\nlicense=\"MIT\"\n"
                + "[[mods]]\nmodId=\"stepprobe\"\nversion=\"1.0\"\n"
                + "[[dependencies.stepprobe]]\nmodId=\"minecraft\"\n"
                + "mandatory=true\ntype=\"required\"\nversionRange=\"" + minecraftRange + "\"\n";
        try (OutputStream out = Files.newOutputStream(jar); JarOutputStream zip = new JarOutputStream(out)) {
            zip.putNextEntry(new JarEntry(tomlEntry));
            zip.write(toml.getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        }
        return jar;
    }

    private static VersionShim step(String loader, String source, String target, Consumer<RetromodTransformer> body) {
        return new VersionShim() {
            @Override public String getShimName() { return loader + " " + source + " to " + target; }
            @Override public String getSourceVersion() { return source; }
            @Override public String getTargetVersion() { return target; }
            @Override public String getModLoaderType() { return loader; }
            @Override public void registerRedirects(RetromodTransformer transformer) { body.accept(transformer); }
        };
    }

    /** An API shim in the Minecraft version domain, which both paths register for every mod. */
    private static final class ApiProbe implements AuxiliaryVersionShim {
        @Override public String getShimName() { return "api probe"; }
        @Override public String getSourceVersion() { return "1.21.1"; }
        @Override public String getTargetVersion() { return "1.21.2"; }
        @Override public String getModLoaderType() { return "common"; }
        @Override public void registerRedirects(RetromodTransformer transformer) { redirect(transformer, EVERY_MOD); }
    }
}
