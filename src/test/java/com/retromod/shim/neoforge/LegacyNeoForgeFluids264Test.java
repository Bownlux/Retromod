/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.neoforge;

import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import com.retromod.util.McReflect;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.commons.Remapper;
import org.objectweb.asm.commons.SimpleRemapper;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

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

import static com.retromod.shim.neoforge.LegacyNeoForgeFluids264.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.objectweb.asm.Opcodes.*;

/** A NeoForge 26.3 mod's fluid types and flowing fluids reach the rebuilt classes on 26.4, and only members they declare. */
class LegacyNeoForgeFluids264Test {

    private static final String MOD = "mod/ModFluids";
    private static final String OLD_TYPE = NEO + "fluids/FluidType";
    private static final String OLD_FLOWING = NEO + "fluids/BaseFlowingFluid";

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
    void onlyHostsWithoutFluidTypesTakeTheRebuild() {
        RetromodVersion.TARGET_MC_VERSION = "26.4";
        assertTrue(hostTakesBridge(host(Map.of(ANCHOR, new ClassNode(), NEW_SETTINGS, new ClassNode()))), "NeoForge 26.4");
        assertFalse(hostTakesBridge(host(Map.of(ANCHOR, new ClassNode(), OLD_TYPE_CLASS, new ClassNode()))), "NeoForge 26.3");
        assertTrue(hostTakesBridge(host(Map.of())), "an offline 26.4 target");
        RetromodVersion.TARGET_MC_VERSION = "26.3";
        assertFalse(hostTakesBridge(host(Map.of())), "an offline 26.3 target");
    }

    @Test
    void realNeoForgeJars() throws Exception {
        Path work = Path.of(System.getProperty("user.home"), "Development/Minecraft/RetroMod/.retromod-work/issuetest/v264");
        Path neo263 = work.resolve("h263neo/neoforge-26.3.0.43-beta-universal.jar");
        Path neo264 = work.resolve("h264neo/neoforge-26.4.0.0-beta-universal.jar");
        Assumptions.assumeTrue(Files.isRegularFile(neo263) && Files.isRegularFile(neo264), "no NeoForge host jars");
        try (ZipFile jar = new ZipFile(neo263.toFile())) {
            assertFalse(hostTakesBridge(jarHost(jar)), "NeoForge 26.3 still has fluid types");
            assertFalse(hostHasFluidHooks(jarHost(jar)), "NeoForge 26.3's entities still take fluid types");
        }
        try (ZipFile jar = new ZipFile(neo264.toFile())) {
            assertTrue(hostTakesBridge(jarHost(jar)), "NeoForge 26.4 keeps the settings on the fluid");
            assertTrue(hostHasFluidHooks(jarHost(jar)), "NeoForge 26.4's entities ask per fluid");
        }
    }

    @Test
    void theRebuiltTypeHasEveryPublicMemberOfTheRealOldOne() throws Exception {
        Path neo263 = Path.of(System.getProperty("user.home"),
                "Development/Minecraft/RetroMod/.retromod-work/issuetest/v264/h263neo/neoforge-26.3.0.43-beta-universal.jar");
        Assumptions.assumeTrue(Files.isRegularFile(neo263), "no NeoForge 26.3 host jar");
        RetromodVersion.TARGET_MC_VERSION = "26.4";
        register(transformer, host(Map.of()));
        Remapper names = new SimpleRemapper(transformer.getClassRedirects());
        try (ZipFile jar = new ZipFile(neo263.toFile())) {
            for (String old : List.of(OLD_TYPE, OLD_TYPE + "$Properties", OLD_TYPE + "$DripstoneDripInfo")) {
                ClassNode real = jarHost(jar).apply(old);
                assertNotNull(real, old + " is in NeoForge 26.3");
                byte[] bytes = transformer.getSyntheticClasses().get(names.map(old));
                assertNotNull(bytes, old + " has a rebuilt class");
                ClassNode rebuilt = node(bytes);
                for (MethodNode method : real.methods) {
                    if ((method.access & ACC_PUBLIC) == 0) continue;
                    String desc = names.mapMethodDesc(method.desc);
                    assertTrue(rebuilt.methods.stream().anyMatch(m -> m.name.equals(method.name) && m.desc.equals(desc)
                            && (m.access & ACC_PUBLIC) != 0), rebuilt.name + " declares " + method.name + desc);
                }
                for (FieldNode field : real.fields) {
                    if ((field.access & ACC_PUBLIC) == 0) continue;
                    String desc = names.mapDesc(field.desc);
                    assertTrue(rebuilt.fields.stream().anyMatch(f -> f.name.equals(field.name) && f.desc.equals(desc)),
                            rebuilt.name + " declares the field " + field.name);
                }
            }
        }
    }

    @Test
    void anOldEntitysFluidCallsReachTheHelpersAndItsOverridesTheHooks() {
        RetromodVersion.TARGET_MC_VERSION = "26.4";
        register(transformer, host(Map.of()));
        assertTrue(transformer.isPostProcessEnabled(LegacyFluidHookAdapter.FLAG), "an offline 26.4 target takes the hook repair");
        transformer.setModSourceVersion("1.21.1");
        byte[] translated = transformer.transformClass(oldEntity(), ENTITY_MOD + ".class");
        ClassNode out = node(translated);

        assertEquals(List.of(TYPES + ".isInFluidType(Lnet/minecraft/world/entity/Entity;)Z"), calls(method(out, "tick", "()V")),
                "a removed call on the entity itself goes to the helper");
        assertEquals(List.of(TYPES + ".superIsPushedByFluid(Lnet/minecraft/world/entity/Entity;L" + TYPE + ";)Z"),
                calls(method(out, "isPushedByFluid", "(L" + TYPE + ";)Z")), "the override's super call takes the helper's super form");

        ClassNode adapted = node(LegacyFluidHookAdapter.apply(translated, (child, ancestor) -> ancestor.equals("net/minecraft/world/entity/Entity")));
        assertEquals(List.of(TYPES + ".forFluid(Lnet/minecraft/world/level/material/Fluid;)L" + TYPE + ";",
                ENTITY_MOD + ".isPushedByFluid(L" + TYPE + ";)Z"), calls(method(adapted, "isPushedByFluid",
                "(Lnet/minecraft/world/level/material/Fluid;)Z")), "26.4's hook asks the old override");
        assertEquals(List.of(TYPES + ".fluidOf(L" + TYPE + ";)Lnet/minecraft/world/level/material/Fluid;",
                "net/minecraft/world/entity/animal/Animal.isPushedByFluid(Lnet/minecraft/world/level/material/Fluid;)Z"),
                calls(method(adapted, "isPushedByFluid", "(L" + TYPE + ";)Z")), "and the old super call reaches the parent's hook");
    }

    @Test
    void aModsFluidSetupNamesOnlyWhatTheRebuiltClassesDeclare() {
        RetromodVersion.TARGET_MC_VERSION = "26.4";
        register(transformer, host(Map.of()));
        transformer.setModSourceVersion("26.3");
        ClassNode out = node(transformer.transformClass(modFluids(), MOD + ".class"));

        List<String> references = new ArrayList<>();
        for (MethodNode method : out.methods) {
            for (AbstractInsnNode insn : method.instructions) {
                if (insn instanceof MethodInsnNode call) references.add(call.owner + "." + call.name + call.desc);
                if (insn instanceof FieldInsnNode field) references.add(field.owner + "." + field.name + ":" + field.desc);
            }
        }
        for (String reference : references) {
            assertFalse(reference.contains(OLD_TYPE) || reference.contains(OLD_FLOWING + "$") || reference.startsWith(OLD_FLOWING + "."),
                    "no removed fluid class is left: " + reference);
            assertFalse(reference.startsWith(NEO + "common/SoundActions.BUCKET_FILL"), "the fill action is rebuilt: " + reference);
            assertFalse(reference.startsWith(NEO + "registries/NeoForgeRegistries"), "the fluid type key is rebuilt: " + reference);
            if (reference.startsWith(ROOT)) assertDeclared(reference);
        }
        assertTrue(references.contains(TYPES + ".create(Lnet/minecraft/resources/ResourceKey;Ljava/lang/String;)"
                + "Lnet/neoforged/neoforge/registries/DeferredRegister;"), "a register for the old key comes from the rebuilt lookups");
        assertTrue(references.contains(TYPES + ".forFluid(Lnet/minecraft/world/level/material/Fluid;)L" + TYPE + ";"),
                "a fluid's type is read through the rebuilt lookups");
        assertTrue(references.contains(FLOWING + "$Source.<init>(L" + FLOWING + "$Properties;)V"), "the source form is rebuilt");
        assertTrue(references.contains(TYPES + ".isEyeInFluidType(Lnet/minecraft/world/entity/Entity;L" + TYPE + ";)Z"),
                "an entity's fluid type query goes through the type's fluids");
    }

    @Test
    void aSubclassOfTheOldFlowingFluidTurnsTheAdapterOn() {
        RetromodVersion.TARGET_MC_VERSION = "26.4";
        register(transformer, host(Map.of()));
        assertTrue(transformer.isPostProcessEnabled(LegacyFlowingFluidAdapter.FLAG));
        transformer.clearRedirectsForTesting();
        RetromodVersion.TARGET_MC_VERSION = "26.3";
        register(transformer, host(Map.of()));
        assertNull(transformer.getClassRedirects().get(OLD_TYPE), "a 26.3 target keeps fluid types");
    }

    // ---- helpers ----

    private static final String ENTITY_MOD = "mod/OldCrab";

    // An old mob that is pushed by no fluid type but water's and asks whether it stands in any fluid.
    private static byte[] oldEntity() {
        String animal = "net/minecraft/world/entity/animal/Animal";
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V21, ACC_PUBLIC | ACC_SUPER, ENTITY_MOD, null, animal, null);
        MethodVisitor pushed = cw.visitMethod(ACC_PUBLIC, "isPushedByFluid", "(L" + OLD_TYPE + ";)Z", null, null);
        pushed.visitCode();
        pushed.visitVarInsn(ALOAD, 0);
        pushed.visitVarInsn(ALOAD, 1);
        pushed.visitMethodInsn(INVOKESPECIAL, animal, "isPushedByFluid", "(L" + OLD_TYPE + ";)Z", false);
        pushed.visitInsn(IRETURN);
        pushed.visitMaxs(0, 0);
        pushed.visitEnd();
        MethodVisitor tick = cw.visitMethod(ACC_PUBLIC, "tick", "()V", null, null);
        tick.visitCode();
        tick.visitVarInsn(ALOAD, 0);
        tick.visitMethodInsn(INVOKEVIRTUAL, animal, "isInFluidType", "()Z", false);
        tick.visitInsn(POP);
        tick.visitInsn(RETURN);
        tick.visitMaxs(0, 0);
        tick.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static MethodNode method(ClassNode node, String name, String desc) {
        return node.methods.stream().filter(m -> m.name.equals(name) && m.desc.equals(desc)).findFirst()
                .orElseThrow(() -> new AssertionError(node.name + " has no " + name + desc));
    }

    private static List<String> calls(MethodNode method) {
        List<String> calls = new ArrayList<>();
        for (AbstractInsnNode insn : method.instructions) {
            if (insn instanceof MethodInsnNode call) calls.add(call.owner + "." + call.name + call.desc);
        }
        return calls;
    }

    // A NeoForge 26.3 mod's fluid setup, one call of each kind the rebuild answers.
    private static byte[] modFluids() {
        String props = OLD_TYPE + "$Properties";
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V21, ACC_PUBLIC | ACC_SUPER, MOD, null, "java/lang/Object", null);
        MethodVisitor mv = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "setup", "()V", null, null);
        mv.visitCode();
        mv.visitFieldInsn(GETSTATIC, NEO + "registries/NeoForgeRegistries$Keys", "FLUID_TYPES", "Lnet/minecraft/resources/ResourceKey;");
        mv.visitLdcInsn("oldmod");
        mv.visitMethodInsn(INVOKESTATIC, NEO + "registries/DeferredRegister", "create",
                "(Lnet/minecraft/resources/ResourceKey;Ljava/lang/String;)Lnet/neoforged/neoforge/registries/DeferredRegister;", false);
        mv.visitInsn(POP);
        mv.visitTypeInsn(NEW, OLD_TYPE);
        mv.visitInsn(DUP);
        mv.visitMethodInsn(INVOKESTATIC, props, "create", "()L" + props + ";", false);
        mv.visitIntInsn(BIPUSH, 10);
        mv.visitMethodInsn(INVOKEVIRTUAL, props, "lightLevel", "(I)L" + props + ";", false);
        mv.visitFieldInsn(GETSTATIC, NEO + "common/SoundActions", "BUCKET_FILL", "L" + NEO + "common/SoundAction;");
        mv.visitInsn(ACONST_NULL);
        mv.visitMethodInsn(INVOKEVIRTUAL, props, "sound",
                "(L" + NEO + "common/SoundAction;Lnet/minecraft/sounds/SoundEvent;)L" + props + ";", false);
        mv.visitMethodInsn(INVOKESPECIAL, OLD_TYPE, "<init>", "(L" + props + ";)V", false);
        mv.visitMethodInsn(INVOKEVIRTUAL, OLD_TYPE, "isLighterThanAir", "()Z", false);
        mv.visitInsn(POP);
        mv.visitTypeInsn(NEW, OLD_FLOWING + "$Source");
        mv.visitInsn(DUP);
        mv.visitInsn(ACONST_NULL);
        mv.visitMethodInsn(INVOKESPECIAL, OLD_FLOWING + "$Source", "<init>", "(L" + OLD_FLOWING + "$Properties;)V", false);
        mv.visitMethodInsn(INVOKEVIRTUAL, "net/minecraft/world/level/material/Fluid", "getFluidType", "()L" + OLD_TYPE + ";", false);
        mv.visitFieldInsn(GETSTATIC, NEO + "common/NeoForgeMod", "WATER_TYPE", "Lnet/minecraft/core/Holder;");
        mv.visitInsn(POP2);
        mv.visitInsn(ACONST_NULL);
        mv.visitInsn(ACONST_NULL);
        mv.visitMethodInsn(INVOKEVIRTUAL, "net/minecraft/world/entity/player/Player", "isEyeInFluidType", "(L" + OLD_TYPE + ";)Z", false);
        mv.visitInsn(POP);
        mv.visitInsn(RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    // A call or field read into a rebuilt class names a member that class, or the class it extends, declares.
    private void assertDeclared(String reference) {
        boolean field = reference.contains(":");
        String owner = reference.substring(0, reference.indexOf('.'));
        String member = reference.substring(reference.indexOf('.') + 1);
        String current = owner;
        while (current != null && current.startsWith(ROOT)) {
            byte[] bytes = transformer.getSyntheticClasses().get(current);
            assertNotNull(bytes, current + " is embedded for " + reference);
            ClassNode node = node(bytes);
            boolean found = field
                    ? node.fields.stream().anyMatch(f -> (f.name + ":" + f.desc).equals(member))
                    : node.methods.stream().anyMatch(m -> (m.name + m.desc).equals(member));
            if (found) return;
            current = node.superName;
        }
        fail(owner + " declares no " + member);
    }

    private static Function<String, ClassNode> host(Map<String, ClassNode> present) {
        return present::get;
    }

    private static Function<String, ClassNode> jarHost(ZipFile jar) {
        Map<String, ClassNode> cache = new HashMap<>();
        return name -> cache.computeIfAbsent(name, key -> {
            ZipEntry entry = jar.getEntry(key + ".class");
            if (entry == null) return null;
            try (InputStream in = jar.getInputStream(entry)) {
                return node(in.readAllBytes());
            } catch (Exception unreadable) {
                return null;
            }
        });
    }

    private static ClassNode node(byte[] bytes) {
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        return node;
    }
}
