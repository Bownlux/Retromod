/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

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
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Requirement lambdas old mods pass to {@code requires}, as the 26.4 adapter rewrites them. */
class LegacyCommandRequirement264AdapterTest {

    private static final String OWNER = "fixture/req/Commands";
    private static final String SOURCE = "net/minecraft/commands/CommandSourceStack";
    private static final String CLIENT_SOURCE = "net/fabricmc/fabric/api/client/command/v2/FabricClientCommandSource";
    private static final String SET = "net/minecraft/server/permissions/PermissionSet";
    private static final String BUILDER = "com/mojang/brigadier/builder/LiteralArgumentBuilder";
    private static final String NODES = "com/retromod/legacyapi/minecraft/commands/LegacyCommandNodes";
    private static final String LEVEL_BRIDGE = "com/retromod/shim/fabric/embedded/ItemSafetyShim";
    private static final String REQUIRES = "(Ljava/util/function/Predicate;)Lcom/mojang/brigadier/builder/ArgumentBuilder;";
    private static final String REQUIRES_HELPER = "(Lcom/mojang/brigadier/builder/ArgumentBuilder;"
            + "Ljava/util/function/Predicate;)Lcom/mojang/brigadier/builder/ArgumentBuilder;";
    private static final String SERVER_REQUIREMENT = NODES + ".serverRequirement(Ljava/util/function/Predicate;"
            + "Ljava/lang/String;I)Ljava/util/function/Predicate;";
    private static final String PERMISSION_REQUIREMENT = NODES
            + ".permissionRequirement(Ljava/util/function/Predicate;)Ljava/util/function/Predicate;";

    @Test
    @DisplayName("An old hasPermission(level) lambda becomes a permission check that asks the set for the level")
    void levelCheckBecomesAPermissionCheck() {
        ClassNode out = adapt(new Fixture(body -> {
            body.visitVarInsn(Opcodes.ALOAD, 0);
            body.visitInsn(Opcodes.ICONST_2);
            levelCheck(body);
        }));
        MethodNode copy = method(out, "lambda$build$0$retromodPermissions");
        assertNotNull(copy, "the lambda body is copied to take the permission set");
        assertEquals("(L" + SET + ";)Z", copy.desc);
        assertEquals(List.of(NODES + ".hasPermission(Ljava/lang/Object;I)Z"), calls(copy));
        InvokeDynamicInsnNode lambda = lambda(out);
        assertEquals(copy.name, ((Handle) lambda.bsmArgs[1]).getName());
        assertEquals(Type.getMethodType("(L" + SET + ";)Z"), lambda.bsmArgs[2]);
        assertEquals(List.of(PERMISSION_REQUIREMENT, BUILDER + ".requires" + REQUIRES), calls(method(out, "build")));
    }

    @Test
    @DisplayName("A lambda that reads more than the permissions and names no level needs the owners' level")
    void otherReadsFallBackToTheOwnerLevel() {
        ClassNode out = adapt(new Fixture(body -> {
            body.visitVarInsn(Opcodes.ALOAD, 0);
            body.visitMethodInsn(Opcodes.INVOKEVIRTUAL, SOURCE, "isPlayer", "()Z", false);
        }));
        assertNull(method(out, "lambda$build$0$retromodPermissions"), "nothing to copy");
        assertEquals(List.of(SERVER_REQUIREMENT, BUILDER + ".requires" + REQUIRES), calls(method(out, "build")));
        assertEquals(Opcodes.ICONST_4, opcodeBefore(method(out, "build"), SERVER_REQUIREMENT));
    }

    @Test
    @DisplayName("A lambda that checks a level and more keeps that level, never the gamemasters' below it")
    void otherReadsKeepTheLevelTheyAskFor() {
        ClassNode out = adapt(new Fixture(body -> {
            body.visitVarInsn(Opcodes.ALOAD, 0);
            body.visitInsn(Opcodes.ICONST_3);
            body.visitMethodInsn(Opcodes.INVOKESTATIC, LEVEL_BRIDGE, "hasPermission", "(Ljava/lang/Object;I)Z", false);
            body.visitVarInsn(Opcodes.ALOAD, 0);
            body.visitMethodInsn(Opcodes.INVOKEVIRTUAL, SOURCE, "isPlayer", "()Z", false);
            body.visitInsn(Opcodes.IAND);
        }));
        assertEquals(Opcodes.ICONST_3, opcodeBefore(method(out, "build"), SERVER_REQUIREMENT));
    }

    @Test
    @DisplayName("A permission lambda kept in a field becomes a permission check where it is made, captured level included")
    void lambdaKeptInAFieldBecomesAPermissionCheck() {
        Fixture fixture = new Fixture(body -> {
            body.visitVarInsn(Opcodes.ALOAD, 1);
            body.visitVarInsn(Opcodes.ILOAD, 0);
            levelCheck(body);
        });
        fixture.captured = "I";
        fixture.afterLambda = build -> build.visitFieldInsn(Opcodes.PUTSTATIC, OWNER, "OPS", "Ljava/util/function/Predicate;");
        ClassNode out = adapt(fixture);
        MethodNode copy = method(out, "lambda$build$0$retromodPermissions");
        assertNotNull(copy, "a lambda that never meets requires here is copied all the same");
        assertEquals("(IL" + SET + ";)Z", copy.desc);
        assertEquals(List.of(PERMISSION_REQUIREMENT), calls(method(out, "build")));
    }

    @Test
    @DisplayName("A client command requirement keeps the host's requires call and its exact check")
    void clientRequirementKeepsTheHostCall() {
        Fixture fixture = new Fixture(body -> body.visitInsn(Opcodes.ICONST_1));
        fixture.source = CLIENT_SOURCE;
        fixture.requiresHelper = true;
        ClassNode out = adapt(fixture);
        assertEquals(List.of("com/mojang/brigadier/builder/ArgumentBuilder.requires" + REQUIRES),
                calls(method(out, "build")));
        for (AbstractInsnNode insn : method(out, "build").instructions) {
            if (insn instanceof MethodInsnNode call) assertEquals(Opcodes.INVOKEVIRTUAL, call.getOpcode());
        }
    }

    @Test
    @DisplayName("An Object lambda that never reads its source, passed to requires, becomes the same check on any set")
    void widerLambdaThatIgnoresItsSourceIsExact() {
        Fixture fixture = new Fixture(body -> body.visitFieldInsn(Opcodes.GETSTATIC, OWNER, "ENABLED", "Z"));
        fixture.source = "java/lang/Object";
        fixture.requiresHelper = true;
        ClassNode out = adapt(fixture);
        assertEquals("(L" + SET + ";)Z", method(out, "lambda$build$0$retromodPermissions").desc);
        assertEquals(List.of(PERMISSION_REQUIREMENT, NODES + ".requires" + REQUIRES_HELPER), calls(method(out, "build")));
    }

    @Test
    @DisplayName("An Object lambda kept elsewhere is left to the requires helper, since it may not be a requirement")
    void widerLambdaKeptElsewhereIsLeftAlone() {
        Fixture fixture = new Fixture(body -> body.visitFieldInsn(Opcodes.GETSTATIC, OWNER, "ENABLED", "Z"));
        fixture.source = "java/lang/Object";
        fixture.afterLambda = build -> build.visitFieldInsn(Opcodes.PUTSTATIC, OWNER, "ANY", "Ljava/util/function/Predicate;");
        byte[] bytes = fixture.bytes();
        assertSame(bytes, LegacyCommandRequirement264Adapter.apply(bytes));
    }

    @Test
    @DisplayName("A server lambda passed to the requires helper keeps the helper behind its own check")
    void serverRequirementKeepsTheHelper() {
        Fixture fixture = new Fixture(body -> {
            body.visitVarInsn(Opcodes.ALOAD, 0);
            body.visitMethodInsn(Opcodes.INVOKEVIRTUAL, SOURCE, "isPlayer", "()Z", false);
        });
        fixture.requiresHelper = true;
        ClassNode out = adapt(fixture);
        assertEquals(List.of(SERVER_REQUIREMENT, NODES + ".requires" + REQUIRES_HELPER), calls(method(out, "build")));
    }

    @Test
    @DisplayName("A predicate class whose test reads only permissions gets a public copy on the permission set")
    void predicateClassGetsAPermissionForm() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL, OWNER, null, "java/lang/Object",
                new String[] {"java/util/function/Predicate"});
        cw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "level", "I", null, null).visitEnd();
        MethodVisitor test = cw.visitMethod(Opcodes.ACC_PUBLIC, "test", "(L" + SOURCE + ";)Z", null, null);
        test.visitCode();
        test.visitVarInsn(Opcodes.ALOAD, 1);
        test.visitVarInsn(Opcodes.ALOAD, 0);
        test.visitFieldInsn(Opcodes.GETFIELD, OWNER, "level", "I");
        levelCheck(test);
        test.visitInsn(Opcodes.IRETURN);
        test.visitMaxs(0, 0);
        test.visitEnd();
        cw.visitEnd();
        ClassNode out = read(LegacyCommandRequirement264Adapter.apply(cw.toByteArray()));
        MethodNode copy = method(out, LegacyCommandRequirement264Adapter.PERMISSION_FORM);
        assertNotNull(copy, "the requires helper looks this copy up on the class");
        assertEquals("(L" + SET + ";)Z", copy.desc);
        assertTrue((copy.access & Opcodes.ACC_PUBLIC) != 0 && (copy.access & Opcodes.ACC_STATIC) == 0);
        assertEquals(List.of(NODES + ".hasPermission(Ljava/lang/Object;I)Z"), calls(copy));
    }

    @Test
    @DisplayName("A mixin class is left alone, because its methods merge into a vanilla class")
    void mixinsAreLeftAlone() {
        Fixture fixture = new Fixture(body -> {
            body.visitVarInsn(Opcodes.ALOAD, 0);
            body.visitMethodInsn(Opcodes.INVOKEVIRTUAL, SOURCE, "isPlayer", "()Z", false);
        });
        fixture.mixin = true;
        byte[] bytes = fixture.bytes();
        assertSame(bytes, LegacyCommandRequirement264Adapter.apply(bytes));
    }

    @Test
    @DisplayName("Chunky's this::hasPermission on its own abstract method keeps its dispatch and gets no copy without code")
    void abstractMethodReferenceIsNotCopied() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, OWNER, null, "java/lang/Object", null);
        cw.visitMethod(Opcodes.ACC_PROTECTED | Opcodes.ACC_ABSTRACT, "hasPermission", "(Ljava/lang/Object;)Z", null, null).visitEnd();
        MethodVisitor build = cw.visitMethod(Opcodes.ACC_PUBLIC, "build", "(L" + BUILDER + ";)Ljava/lang/Object;", null, null);
        build.visitCode();
        build.visitVarInsn(Opcodes.ALOAD, 1);
        build.visitVarInsn(Opcodes.ALOAD, 0);
        build.visitInvokeDynamicInsn("test", "(L" + OWNER + ";)Ljava/util/function/Predicate;",
                new Handle(Opcodes.H_INVOKESTATIC, "java/lang/invoke/LambdaMetafactory", "metafactory",
                        "(Ljava/lang/invoke/MethodHandles$Lookup;Ljava/lang/String;Ljava/lang/invoke/MethodType;"
                                + "Ljava/lang/invoke/MethodType;Ljava/lang/invoke/MethodHandle;Ljava/lang/invoke/MethodType;)"
                                + "Ljava/lang/invoke/CallSite;", false),
                Type.getType("(Ljava/lang/Object;)Z"),
                new Handle(Opcodes.H_INVOKEVIRTUAL, OWNER, "hasPermission", "(Ljava/lang/Object;)Z", false),
                Type.getType("(Ljava/lang/Object;)Z"));
        // The main transform has already sent the requires call to Retromod's helper, as it does for Chunky.
        build.visitMethodInsn(Opcodes.INVOKESTATIC, NODES, "requires", REQUIRES_HELPER, false);
        build.visitInsn(Opcodes.ARETURN);
        build.visitMaxs(0, 0);
        build.visitEnd();
        cw.visitEnd();
        ClassNode out = read(LegacyCommandRequirement264Adapter.apply(cw.toByteArray()));
        assertNull(method(out, "hasPermission$retromodPermissions"), "an abstract method has no body to copy");
        for (MethodNode method : out.methods) {
            assertTrue((method.access & Opcodes.ACC_ABSTRACT) != 0 || method.instructions.size() > 0,
                    method.name + " must have code, or the class fails to load with ClassFormatError");
        }
        assertEquals(List.of(SERVER_REQUIREMENT, NODES + ".requires" + REQUIRES_HELPER), calls(method(out, "build")));
        assertEquals("hasPermission", ((Handle) lambda(out).bsmArgs[1]).getName());
    }

    @Test
    @DisplayName("this::canUse on an overridable method with code is still copied, so a configured level stays as set")
    void overridableMethodReferenceWithCodeIsCopied() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, OWNER, null, "java/lang/Object", null);
        cw.visitField(Opcodes.ACC_PRIVATE, "level", "I", null, null).visitEnd();
        // canUse(source) is source.hasPermission(this.level), on a public method a subclass could override.
        MethodVisitor canUse = cw.visitMethod(Opcodes.ACC_PUBLIC, "canUse", "(L" + SOURCE + ";)Z", null, null);
        canUse.visitCode();
        canUse.visitVarInsn(Opcodes.ALOAD, 1);
        canUse.visitVarInsn(Opcodes.ALOAD, 0);
        canUse.visitFieldInsn(Opcodes.GETFIELD, OWNER, "level", "I");
        levelCheck(canUse);
        canUse.visitInsn(Opcodes.IRETURN);
        canUse.visitMaxs(0, 0);
        canUse.visitEnd();
        MethodVisitor build = cw.visitMethod(Opcodes.ACC_PUBLIC, "build", "(L" + BUILDER + ";)Ljava/lang/Object;", null, null);
        build.visitCode();
        build.visitVarInsn(Opcodes.ALOAD, 1);
        build.visitVarInsn(Opcodes.ALOAD, 0);
        build.visitInvokeDynamicInsn("test", "(L" + OWNER + ";)Ljava/util/function/Predicate;",
                new Handle(Opcodes.H_INVOKESTATIC, "java/lang/invoke/LambdaMetafactory", "metafactory",
                        "(Ljava/lang/invoke/MethodHandles$Lookup;Ljava/lang/String;Ljava/lang/invoke/MethodType;"
                                + "Ljava/lang/invoke/MethodType;Ljava/lang/invoke/MethodHandle;Ljava/lang/invoke/MethodType;)"
                                + "Ljava/lang/invoke/CallSite;", false),
                Type.getType("(Ljava/lang/Object;)Z"),
                new Handle(Opcodes.H_INVOKEVIRTUAL, OWNER, "canUse", "(L" + SOURCE + ";)Z", false),
                Type.getType("(L" + SOURCE + ";)Z"));
        build.visitMethodInsn(Opcodes.INVOKEVIRTUAL, BUILDER, "requires", REQUIRES, false);
        build.visitInsn(Opcodes.ARETURN);
        build.visitMaxs(0, 0);
        build.visitEnd();
        cw.visitEnd();
        ClassNode out = read(LegacyCommandRequirement264Adapter.apply(cw.toByteArray()));
        MethodNode copy = method(out, "canUse$retromodPermissions");
        assertNotNull(copy, "a body that reads only permissions and its own field is copied to take the permission set");
        assertEquals(List.of(NODES + ".hasPermission(Ljava/lang/Object;I)Z"), calls(copy));
        assertEquals(copy.name, ((Handle) lambda(out).bsmArgs[1]).getName());
        assertEquals(List.of(PERMISSION_REQUIREMENT, BUILDER + ".requires" + REQUIRES), calls(method(out, "build")));
    }

    // ---- fixtures ----

    /** {@code build(builder)} makes a requirement lambda on {@code source} and passes it on as configured. */
    private static final class Fixture {
        final Consumer<MethodVisitor> lambdaBody;
        String source = SOURCE;
        String captured = "";
        boolean mixin;
        boolean requiresHelper;
        Consumer<MethodVisitor> afterLambda;

        Fixture(Consumer<MethodVisitor> lambdaBody) {
            this.lambdaBody = lambdaBody;
        }

        byte[] bytes() {
            ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
            cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, OWNER, null, "java/lang/Object", null);
            if (mixin) cw.visitAnnotation("Lorg/spongepowered/asm/mixin/Mixin;", false).visitEnd();
            MethodVisitor build = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "build",
                    "(L" + BUILDER + ";)Ljava/lang/Object;", null, null);
            build.visitCode();
            build.visitVarInsn(Opcodes.ALOAD, 0);
            if (!captured.isEmpty()) build.visitInsn(Opcodes.ICONST_2);
            String bodyDesc = "(" + captured + "L" + source + ";)Z";
            build.visitInvokeDynamicInsn("test", "(" + captured + ")Ljava/util/function/Predicate;",
                    new Handle(Opcodes.H_INVOKESTATIC, "java/lang/invoke/LambdaMetafactory", "metafactory",
                            "(Ljava/lang/invoke/MethodHandles$Lookup;Ljava/lang/String;Ljava/lang/invoke/MethodType;"
                                    + "Ljava/lang/invoke/MethodType;Ljava/lang/invoke/MethodHandle;Ljava/lang/invoke/MethodType;)"
                                    + "Ljava/lang/invoke/CallSite;", false),
                    Type.getType("(Ljava/lang/Object;)Z"),
                    new Handle(Opcodes.H_INVOKESTATIC, OWNER, "lambda$build$0", bodyDesc, false),
                    Type.getType("(L" + source + ";)Z"));
            if (afterLambda != null) {
                afterLambda.accept(build);
            } else if (requiresHelper) {
                build.visitMethodInsn(Opcodes.INVOKESTATIC, NODES, "requires", REQUIRES_HELPER, false);
            } else {
                build.visitMethodInsn(Opcodes.INVOKEVIRTUAL, BUILDER, "requires", REQUIRES, false);
            }
            build.visitInsn(Opcodes.ARETURN);
            build.visitMaxs(0, 0);
            build.visitEnd();
            MethodVisitor body = cw.visitMethod(Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC | Opcodes.ACC_SYNTHETIC,
                    "lambda$build$0", bodyDesc, null, null);
            body.visitCode();
            lambdaBody.accept(body);
            body.visitInsn(Opcodes.IRETURN);
            body.visitMaxs(0, 0);
            body.visitEnd();
            cw.visitEnd();
            return cw.toByteArray();
        }
    }

    private static void levelCheck(MethodVisitor body) {
        body.visitMethodInsn(Opcodes.INVOKESTATIC, LEVEL_BRIDGE, "hasPermission", "(Ljava/lang/Object;I)Z", false);
    }

    private static ClassNode adapt(Fixture fixture) {
        return read(LegacyCommandRequirement264Adapter.apply(fixture.bytes()));
    }

    private static ClassNode read(byte[] bytes) {
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        return node;
    }

    private static MethodNode method(ClassNode node, String name) {
        return node.methods.stream().filter(method -> method.name.equals(name)).findFirst().orElse(null);
    }

    private static InvokeDynamicInsnNode lambda(ClassNode node) {
        for (AbstractInsnNode insn : method(node, "build").instructions) {
            if (insn instanceof InvokeDynamicInsnNode indy) return indy;
        }
        throw new AssertionError("no lambda in build");
    }

    private static int opcodeBefore(MethodNode method, String call) {
        for (AbstractInsnNode insn : method.instructions) {
            if (insn instanceof MethodInsnNode found && (found.owner + "." + found.name + found.desc).equals(call)) {
                return insn.getPrevious().getOpcode();
            }
        }
        throw new AssertionError(call + " is not called in " + method.name);
    }

    private static List<String> calls(MethodNode method) {
        List<String> calls = new ArrayList<>();
        for (AbstractInsnNode insn : method.instructions) {
            if (insn instanceof MethodInsnNode call) calls.add(call.owner + "." + call.name + call.desc);
        }
        return calls;
    }
}
