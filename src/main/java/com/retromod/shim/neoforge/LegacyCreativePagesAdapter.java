/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.neoforge;

import com.retromod.core.RetromodTransformer;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/** Replaces a 26.3 accessor of the creative screen's page list, a field 26.4 turned into a page manager, with the rebuilt pages. */
public final class LegacyCreativePagesAdapter {

    /** Turned on by {@link LegacyNeoForgeGui264} on NeoForge 26.4. */
    public static final String FLAG = "creative-pages-264";
    static final String SCREEN = "net/minecraft/client/gui/screens/inventory/CreativeModeInventoryScreen";
    static final String PAGES_FIELD = "pages";
    private static final String LIST_GETTER = "()Ljava/util/List;";
    private static final String MIXIN = "Lorg/spongepowered/asm/mixin/Mixin;";
    private static final String ACCESSOR = "Lorg/spongepowered/asm/mixin/gen/Accessor;";

    private LegacyCreativePagesAdapter() {}

    /** Applies to a transformed class when the creative page repair is on. */
    public static byte[] apply(byte[] classBytes) {
        if (classBytes == null) return classBytes;
        // Only the accessor and code that holds the creative screen are read: the accessor names it in its @Mixin.
        String text = new String(classBytes, StandardCharsets.ISO_8859_1);
        if (!text.contains(LIST_GETTER) || !(text.contains(SCREEN) || text.contains(SCREEN.replace('/', '.')))) return classBytes;
        return apply(classBytes, RetromodTransformer::readCurrentJarClassForAdapter);
    }

    static byte[] apply(byte[] classBytes, Function<String, byte[]> jarClasses) {
        ClassNode node = new ClassNode();
        new ClassReader(classBytes).accept(node, 0);
        int changes = 0;
        // The accessor itself goes: Mixin cannot fit a list getter to 26.4's page manager field, and nothing calls it now.
        if (accessesScreen(node)) changes += node.methods.removeIf(LegacyCreativePagesAdapter::isPagesAccessor) ? 1 : 0;
        changes += rewriteCalls(node, jarClasses);
        if (changes == 0) return classBytes;
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        node.accept(writer);
        return writer.toByteArray();
    }

    // A call to the page list accessor reads the rebuilt pages from the screen instead.
    private static int rewriteCalls(ClassNode node, Function<String, byte[]> jarClasses) {
        int changes = 0;
        for (MethodNode method : node.methods) {
            if (method.instructions == null) continue;
            for (AbstractInsnNode insn : method.instructions.toArray()) {
                if (!(insn instanceof MethodInsnNode call) || call.getOpcode() != Opcodes.INVOKEINTERFACE
                        || !call.desc.equals(LIST_GETTER) || !callsPagesAccessor(call, node, jarClasses)) {
                    continue;
                }
                call.setOpcode(Opcodes.INVOKESTATIC);
                call.owner = LegacyNeoForgeGui264.CREATIVE_PAGES;
                call.name = "pages";
                call.desc = "(Ljava/lang/Object;)Ljava/util/List;";
                call.itf = false;
                changes++;
            }
        }
        return changes;
    }

    // The call's owner is a mixin interface on the creative screen whose method of that name accesses the page list.
    private static boolean callsPagesAccessor(MethodInsnNode call, ClassNode self, Function<String, byte[]> jarClasses) {
        ClassNode owner = call.owner.equals(self.name) ? null : read(call.owner, jarClasses);
        if (owner == null || !accessesScreen(owner)) return false;
        for (MethodNode method : owner.methods) {
            if (method.name.equals(call.name) && isPagesAccessor(method)) return true;
        }
        return false;
    }

    // An interface mixin whose targets include the creative screen.
    private static boolean accessesScreen(ClassNode node) {
        if ((node.access & Opcodes.ACC_INTERFACE) == 0) return false;
        for (AnnotationNode annotation : annotations(node.visibleAnnotations, node.invisibleAnnotations)) {
            if (!MIXIN.equals(annotation.desc) || annotation.values == null) continue;
            for (int i = 0; i + 1 < annotation.values.size(); i += 2) {
                if (!(annotation.values.get(i + 1) instanceof List<?> targets)) continue;
                for (Object target : targets) {
                    if (target instanceof Type type && type.getInternalName().equals(SCREEN)) return true;
                    if (target instanceof String name && name.replace('.', '/').equals(SCREEN)) return true;
                }
            }
        }
        return false;
    }

    // An abstract list getter whose @Accessor names the page field, by its value or by the getter's own name.
    private static boolean isPagesAccessor(MethodNode method) {
        if ((method.access & Opcodes.ACC_ABSTRACT) == 0 || !method.desc.equals(LIST_GETTER)) return false;
        for (AnnotationNode annotation : annotations(method.visibleAnnotations, method.invisibleAnnotations)) {
            if (!ACCESSOR.equals(annotation.desc)) continue;
            String named = annotation.values == null ? null : (String) value(annotation, "value");
            return PAGES_FIELD.equals(named != null && !named.isEmpty() ? named : fieldOf(method.name));
        }
        return false;
    }

    // Mixin's own rule: getPages and isPages access pages, any other name accesses the field it spells.
    private static String fieldOf(String getter) {
        for (String prefix : new String[] {"get", "is"}) {
            if (getter.length() > prefix.length() && getter.startsWith(prefix)) {
                String rest = getter.substring(prefix.length());
                return Character.toLowerCase(rest.charAt(0)) + rest.substring(1);
            }
        }
        return getter;
    }

    private static Object value(AnnotationNode annotation, String key) {
        for (int i = 0; i + 1 < annotation.values.size(); i += 2) {
            if (key.equals(annotation.values.get(i))) return annotation.values.get(i + 1);
        }
        return null;
    }

    private static List<AnnotationNode> annotations(List<AnnotationNode> visible, List<AnnotationNode> invisible) {
        List<AnnotationNode> all = new ArrayList<>();
        if (visible != null) all.addAll(visible);
        if (invisible != null) all.addAll(invisible);
        return all;
    }

    private static ClassNode read(String name, Function<String, byte[]> jarClasses) {
        byte[] bytes = jarClasses.apply(name);
        if (bytes == null) return null;
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        return node;
    }
}
