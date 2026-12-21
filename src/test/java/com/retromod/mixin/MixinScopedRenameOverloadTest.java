/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.mixin;

import com.retromod.core.RetromodTransformer;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.AnnotationVisitor;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** A same-owner rename keyed by name stays off a selector whose exact method the host still has. */
class MixinScopedRenameOverloadTest {

    private static final String CHAT = "net/minecraft/client/gui/components/ChatComponent";
    private static final String COMPONENT = "Lnet/minecraft/network/chat/Component;";
    private static final String ONE_ARG = "(" + COMPONENT + ")V";
    private static final String FOUR_ARGS = "(" + COMPONENT + "Lnet/minecraft/network/chat/MessageSignature;"
            + "Lnet/minecraft/client/multiplayer/chat/GuiMessageSource;Lnet/minecraft/client/multiplayer/chat/GuiMessageTag;)V";

    @TempDir
    Path dir;

    @Test
    @DisplayName("Chat Patches' hook on the private four-argument addMessage keeps its name on 26.4")
    void exactHostMethodKeepsItsName() throws Exception {
        MixinCompatibilityTransformer mixins = new MixinCompatibilityTransformer(transformer());

        String selector = selector(mixins.transformMixinClass(chatMixin("addMessage" + FOUR_ARGS)));

        assertEquals("addMessage" + FOUR_ARGS, selector, "26.4 still declares this addMessage, so the old name is right");
    }

    @Test
    @DisplayName("A hook on the one-argument addMessage, which 26.4 renamed, still follows the rename")
    void renamedOverloadStillFollows() throws Exception {
        MixinCompatibilityTransformer mixins = new MixinCompatibilityTransformer(transformer());

        String selector = selector(mixins.transformMixinClass(chatMixin("addMessage" + ONE_ARG)));

        assertEquals("addClientSystemMessage" + ONE_ARG, selector);
    }

    @Test
    @DisplayName("Chat Heads' bare addMessage selector keeps its name for a 26.3 mod, and follows the rename for a 1.21.1 mod")
    void bareSelectorFollowsTheModsOwnNames() throws Exception {
        RetromodTransformer current = transformer();
        current.setModSourceVersion("26.3");
        assertEquals("addMessage", selector(new MixinCompatibilityTransformer(current).transformMixinClass(chatMixin("addMessage"))),
                "a 26.3 mod's addMessage is the private method 26.4 still has");

        RetromodTransformer older = transformer();
        older.setModSourceVersion("1.21.1");
        assertEquals("addClientSystemMessage", selector(new MixinCompatibilityTransformer(older).transformMixinClass(chatMixin("addMessage"))),
                "a 1.21.1 mod's addMessage was the one-argument method 26.1 renamed");
    }

    /** A transformer on a 26.4-shaped host with the 26.1 rename of addMessage(Component) registered, as the shim does. */
    private RetromodTransformer transformer() throws Exception {
        java.lang.reflect.Constructor<RetromodTransformer> constructor = RetromodTransformer.class.getDeclaredConstructor();
        constructor.setAccessible(true);
        RetromodTransformer transformer = constructor.newInstance();
        transformer.initFuzzyResolver(hostJar());
        transformer.registerMethodRedirect(CHAT, "addMessage", ONE_ARG, CHAT, "addClientSystemMessage", ONE_ARG);
        return transformer;
    }

    private Path hostJar() throws Exception {
        Path jar = dir.resolve("client-26.4.jar");
        ClassWriter chat = new ClassWriter(0);
        chat.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, CHAT, null, "java/lang/Object", null);
        chat.visitMethod(Opcodes.ACC_PUBLIC, "addClientSystemMessage", ONE_ARG, null, null).visitEnd();
        chat.visitMethod(Opcodes.ACC_PRIVATE, "addMessage", FOUR_ARGS, null, null).visitEnd();
        chat.visitEnd();
        try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(jar))) {
            out.putNextEntry(new JarEntry(CHAT + ".class"));
            out.write(chat.toByteArray());
            out.closeEntry();
        }
        return jar;
    }

    /** A HEAD hook on ChatComponent with {@code selector}, as a 26.3 Mojang-named mod ships it. */
    private static byte[] chatMixin(String selector) {
        ClassWriter cw = new ClassWriter(0);
        cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, "com/example/mixin/ChatMixin", null, "java/lang/Object", null);
        AnnotationVisitor mixin = cw.visitAnnotation("Lorg/spongepowered/asm/mixin/Mixin;", false);
        AnnotationVisitor value = mixin.visitArray("value");
        value.visit(null, Type.getObjectType(CHAT));
        value.visitEnd();
        mixin.visitEnd();
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PRIVATE, "mod$hook",
                "(Lorg/spongepowered/asm/mixin/injection/callback/CallbackInfo;)V", null, null);
        AnnotationVisitor inject = mv.visitAnnotation("Lorg/spongepowered/asm/mixin/injection/Inject;", false);
        AnnotationVisitor method = inject.visitArray("method");
        method.visit(null, selector);
        method.visitEnd();
        AnnotationVisitor at = inject.visitArray("at");
        AnnotationVisitor head = at.visitAnnotation(null, "Lorg/spongepowered/asm/mixin/injection/At;");
        head.visit("value", "HEAD");
        head.visitEnd();
        at.visitEnd();
        inject.visitEnd();
        mv.visitCode();
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(0, 2);
        mv.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static String selector(byte[] classBytes) {
        ClassNode node = new ClassNode();
        new ClassReader(classBytes).accept(node, 0);
        MethodNode hook = node.methods.stream().filter(m -> m.name.equals("mod$hook")).findFirst().orElseThrow();
        for (AnnotationNode annotation : hook.invisibleAnnotations) {
            for (int i = 0; i + 1 < annotation.values.size(); i += 2) {
                if ("method".equals(annotation.values.get(i))) return String.valueOf(((List<?>) annotation.values.get(i + 1)).get(0));
            }
        }
        return null;
    }
}
