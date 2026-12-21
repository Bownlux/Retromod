/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.neoforge;

import org.objectweb.asm.AnnotationVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;

/** The mixin that tells a mod's old NeoForge command event view which source each command runs as on 26.4. */
public final class CommandSourceMixin264 {

    /** The mixin's simple name, in the package Retromod gives it inside the mod. */
    public static final String SIMPLE_NAME = "CommandSource264";
    static final String COMMANDS = "net/minecraft/commands/Commands";
    static final String SOURCE = "Lnet/minecraft/commands/CommandSourceStack;";
    static final String RESULT = "Lnet/minecraft/commands/ParseBox$Result;";
    // NeoForge 26.4's performCommand posts the command event with the parse result alone, then runs it as this source.
    static final String PERFORM = "performCommand(" + SOURCE + RESULT + "Ljava/lang/String;)V";
    static final String HANDLER = "retromod$rememberSource";
    static final String HANDLER_DESC = "(" + SOURCE + RESULT + "Ljava/lang/String;Lorg/spongepowered/asm/mixin/injection/callback/CallbackInfo;)V";
    static final String REMEMBER_DESC = "(" + RESULT + SOURCE + ")V";

    private CommandSourceMixin264() {}

    /** The mixin class {@code name}: at the head of {@code performCommand} it hands the source to {@code view}'s remember. */
    public static byte[] generate(String name, String view) {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT | Opcodes.ACC_SUPER, name, null, "java/lang/Object", null);
        // Mojang names on NeoForge 26.4, so nothing goes through a refmap.
        AnnotationVisitor mixin = cw.visitAnnotation("Lorg/spongepowered/asm/mixin/Mixin;", false);
        AnnotationVisitor targets = mixin.visitArray("value");
        targets.visit(null, Type.getObjectType(COMMANDS));
        targets.visitEnd();
        mixin.visit("remap", false);
        mixin.visitEnd();

        MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();

        // Private, as Mixin requires of a static mixin method; the target is static.
        MethodVisitor handler = cw.visitMethod(Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC, HANDLER, HANDLER_DESC, null, null);
        AnnotationVisitor inject = handler.visitAnnotation("Lorg/spongepowered/asm/mixin/injection/Inject;", true);
        AnnotationVisitor method = inject.visitArray("method");
        method.visit(null, PERFORM);
        method.visitEnd();
        AnnotationVisitor ats = inject.visitArray("at");
        AnnotationVisitor at = ats.visitAnnotation(null, "Lorg/spongepowered/asm/mixin/injection/At;");
        at.visit("value", "HEAD");
        at.visitEnd();
        ats.visitEnd();
        // A NeoForge that moves performCommand again skips the hook, and old listeners see no source, as before.
        inject.visit("require", 0);
        inject.visitEnd();
        handler.visitCode();
        handler.visitVarInsn(Opcodes.ALOAD, 1);
        handler.visitVarInsn(Opcodes.ALOAD, 0);
        handler.visitMethodInsn(Opcodes.INVOKESTATIC, view, "remember", REMEMBER_DESC, false);
        handler.visitInsn(Opcodes.RETURN);
        handler.visitMaxs(0, 0);
        handler.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }
}
