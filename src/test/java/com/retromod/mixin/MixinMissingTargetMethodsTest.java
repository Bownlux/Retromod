/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.mixin;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.AnnotationVisitor;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;

import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A container screen's scroll hook, a MixinExtras injector on a method 26.4's container screen no longer declares. */
class MixinMissingTargetMethodsTest {

    private static final String SCREEN = "net/minecraft/client/gui/screens/inventory/AbstractContainerScreen";
    private static final String MODIFY_EXPRESSION = "Lcom/llamalad7/mixinextras/injector/ModifyExpressionValue;";
    private static final String INJECT = "Lorg/spongepowered/asm/mixin/injection/Inject;";

    @Test
    @DisplayName("on 26.4, whose container screen leaves scrolling to its slot widgets, the scroll hook fails softly")
    void softensAHookWhoseMethodNoTargetDeclares() {
        ClassNode mixin = scrollMixin();

        assertTrue(MixinMissingTargetMethods.apply(mixin, host(screen("render"))));

        assertEquals(0, require(handler(mixin, "onScroll")), "with require 1 the missing method would stop the game");
        assertNull(require(handler(mixin, "onRender")), "a hook whose method the screen still declares keeps the mod's require");
        assertNull(require(handler(mixin, "onScrollCore")), "Retromod gives core injectors require = 0 elsewhere");
    }

    @Test
    @DisplayName("on 26.3, whose container screen still declares mouseScrolled, the mixin stays as it was")
    void leavesAHookWhoseMethodATargetDeclaresAlone() {
        ClassNode mixin = scrollMixin();

        assertFalse(MixinMissingTargetMethods.apply(mixin, host(screen("render", "mouseScrolled"))));
        assertNull(require(handler(mixin, "onScroll")));
    }

    @Test
    @DisplayName("a target the host cannot show may still hold the method, so the mod's require stays")
    void leavesAHookAloneWhenTheHostCannotShowTheTarget() {
        ClassNode mixin = scrollMixin();

        assertFalse(MixinMissingTargetMethods.apply(mixin, name -> null));
        assertNull(require(handler(mixin, "onScroll")));
    }

    private static Function<String, ClassNode> host(ClassNode screen) {
        return name -> name.equals(screen.name) ? screen : null;
    }

    private static ClassNode screen(String... methods) {
        ClassNode screen = new ClassNode();
        screen.name = SCREEN;
        for (String name : methods) screen.methods.add(new MethodNode(Opcodes.ACC_PUBLIC, name, "(DDDD)Z", null, null));
        return screen;
    }

    /** A mixin on the container screen with MixinExtras hooks on mouseScrolled and render, and a core one on mouseScrolled. */
    private static ClassNode scrollMixin() {
        ClassWriter writer = new ClassWriter(0);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, "test/mixin/ContainerScrollMixin", null,
                "java/lang/Object", null);
        AnnotationVisitor mixin = writer.visitAnnotation("Lorg/spongepowered/asm/mixin/Mixin;", false);
        AnnotationVisitor targets = mixin.visitArray("value");
        targets.visit(null, Type.getObjectType(SCREEN));
        targets.visitEnd();
        mixin.visitEnd();
        hook(writer, "onScroll", MODIFY_EXPRESSION, "mouseScrolled");
        hook(writer, "onRender", MODIFY_EXPRESSION, "render");
        hook(writer, "onScrollCore", INJECT, "mouseScrolled");
        writer.visitEnd();
        ClassNode node = new ClassNode();
        new ClassReader(writer.toByteArray()).accept(node, 0);
        return node;
    }

    private static void hook(ClassWriter writer, String name, String injector, String selector) {
        MethodVisitor handler = writer.visitMethod(Opcodes.ACC_PRIVATE | Opcodes.ACC_ABSTRACT, name, "(Z)Z", null, null);
        AnnotationVisitor annotation = handler.visitAnnotation(injector, true);
        AnnotationVisitor methods = annotation.visitArray("method");
        methods.visit(null, selector);
        methods.visitEnd();
        annotation.visitEnd();
        handler.visitEnd();
    }

    private static MethodNode handler(ClassNode mixin, String name) {
        return mixin.methods.stream().filter(method -> method.name.equals(name)).findFirst().orElseThrow();
    }

    /** The {@code require} the handler's injector sets, or null when it keeps the config's. */
    private static Object require(MethodNode handler) {
        AnnotationNode injector = handler.visibleAnnotations.get(0);
        if (injector.values == null) return null;
        for (int i = 0; i + 1 < injector.values.size(); i += 2) {
            if (injector.values.get(i).equals("require")) return injector.values.get(i + 1);
        }
        return null;
    }
}
