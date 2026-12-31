/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.RetromodTransformer;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** Rewrites old client code 26.4 refuses: outside widget visibility, old sound resolution, outside-click tests, narration priorities. */
public final class LegacyOldClient264Adapter {

    private static final Logger LOGGER = LoggerFactory.getLogger("retromod-old-client-264");

    public static final String FLAG = "old-client-264";
    static final String EMPTY_SOUNDS = RebuiltApiClasses.ROOT + "minecraft/client/sounds/LegacyEmptySounds";
    private static final String GUI_PACKAGE = "net/minecraft/client/gui/";
    // Its private flag is its own, so an access widener's read of it stays a field read.
    private static final String TAB_OVERLAY = GUI_PACKAGE + "components/PlayerTabOverlay";
    private static final String SOUND_MANAGER = "Lnet/minecraft/client/sounds/SoundManager;";
    private static final String OLD_RESOLVE = "(" + SOUND_MANAGER + ")Lnet/minecraft/client/sounds/WeighedSoundEvents;";
    private static final String NEW_RESOLVE = "(" + SOUND_MANAGER + ")Z";
    private static final String SOUND_INSTANCE = "Lnet/minecraft/client/resources/sounds/SoundInstance;";
    private static final String SELECTED = "(" + SOUND_INSTANCE + "Lnet/minecraft/client/sounds/WeighedSoundEvents;)Z";
    private static final String HELPER_RESOLVE = "(" + SOUND_INSTANCE + SOUND_MANAGER + ")Lnet/minecraft/client/sounds/WeighedSoundEvents;";
    private static final String SUPER_RESOLVE = "superGetOrResolve";
    // The sound classes whose 26.3 getOrResolve a mod calls; a mod's own sound class takes the hierarchy-checked redirect.
    private static final String[] SOUND_OWNERS = {"SoundInstance", "TickableSoundInstance", "AbstractSoundInstance",
            "AbstractTickableSoundInstance", "SimpleSoundInstance", "EntityBoundSoundInstance"};
    private static final String CONTAINER_SCREENS = "net/minecraft/client/gui/screens/inventory/";
    private static final String OUTSIDE = "hasClickedOutside";
    private static final String OLD_OUTSIDE = "(DDII)Z";
    private static final String NEW_OUTSIDE = "(DD)Z";
    private static final String PRIORITY = "narrationPriority";
    private static final String NARRATION = "net/minecraft/client/gui/narration/";
    private static final String TRIGGER = NARRATION + "NarrationTrigger";
    private static final String OLD_PRIORITY = "()L" + NARRATION + "NarratableEntry$NarrationPriority;";
    private static final String NEW_PRIORITY = "(L" + TRIGGER + ";)L" + NARRATION + "NarratableEntry$NarrationPriority;";
    private static final String SUPER_PRIORITY = "superNarrationPriority";

    private LegacyOldClient264Adapter() {}

    /** Turns the adapter on for mods and Retromod's own rebuilt classes; the 26.4 shim calls it. */
    public static void register(RetromodTransformer t) {
        RebuiltApiClasses.registerTree(t, EMPTY_SOUNDS);
        // A call to 26.3's getOrResolve resolves the sound 26.4's way. A super call goes to a marker this adapter
        // turns back into a super call, since the helper would reach the caller's own override again.
        for (String owner : SOUND_OWNERS) {
            t.registerInheritedMethodRedirect("net/minecraft/client/resources/sounds/" + owner, "getOrResolve", OLD_RESOLVE,
                    EMPTY_SOUNDS, "getOrResolve", HELPER_RESOLVE);
        }
        t.registerSuperCallHelper(EMPTY_SOUNDS, "getOrResolve", HELPER_RESOLVE, SUPER_RESOLVE);
        t.enablePostProcess(FLAG);
        t.registerHostCodeAdapter(FLAG, LegacyOldClient264Adapter::apply);
    }

    /** Returns the original bytes when the class has nothing to rewrite or rewriting fails. */
    public static byte[] apply(byte[] classBytes) {
        if (classBytes == null) return null;
        classBytes = LegacyClientGui264Adapter.apply(classBytes);
        String text = new String(classBytes, StandardCharsets.ISO_8859_1);
        boolean visible = text.contains("visible");
        boolean sound = text.contains("getOrResolve") || text.contains(SUPER_RESOLVE);
        boolean outside = text.contains(OUTSIDE);
        boolean narration = text.contains(PRIORITY) || text.contains(SUPER_PRIORITY);
        if (!visible && !sound && !outside && !narration) return classBytes;
        try {
            ClassReader reader = new ClassReader(classBytes);
            ClassNode node = new ClassNode();
            reader.accept(node, 0);
            int changes = visible ? rewriteVisible(node) : 0;
            if (sound) changes += restoreSuperResolve(node) + addResolveBridge(node);
            if (outside) changes += adaptClickedOutside(node);
            if (narration) changes += restoreSuperPriority(node) + addPriorityBridge(node);
            if (changes == 0) return classBytes;
            // No rewrite adds a branch or changes the stack between instructions, so the class's frames stay valid.
            ClassWriter writer = new ClassWriter(reader, ClassWriter.COMPUTE_MAXS);
            node.accept(writer);
            LOGGER.debug("Adapted {} old client access(es) in {}", changes, node.name);
            return writer.toByteArray();
        } catch (Throwable t) {
            LOGGER.debug("Old client adaptation skipped ({}); left unchanged", t.toString());
            return classBytes;
        }
    }

    // 26.4 made AbstractWidget.visible protected, so a read or write from outside the widget's own class
    // fails with IllegalAccessError. Those go through isVisible and setVisible, which do the same.
    private static int rewriteVisible(ClassNode node) {
        int changes = 0;
        for (MethodNode method : node.methods) {
            if (method.instructions == null) continue;
            for (AbstractInsnNode insn : method.instructions.toArray()) {
                if (!(insn instanceof FieldInsnNode field) || !field.name.equals("visible") || !field.desc.equals("Z")) {
                    continue;
                }
                boolean read = field.getOpcode() == Opcodes.GETFIELD;
                if (!read && field.getOpcode() != Opcodes.PUTFIELD) continue;
                if (!isOutsideWidgetAccess(field.owner, node.name)) continue;
                MethodInsnNode call = read
                        ? new MethodInsnNode(Opcodes.INVOKEVIRTUAL, field.owner, "isVisible", "()Z", false)
                        : new MethodInsnNode(Opcodes.INVOKEVIRTUAL, field.owner, "setVisible", "(Z)V", false);
                method.instructions.set(field, call);
                changes++;
            }
        }
        return changes;
    }

    // Whether the access names a widget's flag and comes from a class the JVM refuses it to on 26.4.
    private static boolean isOutsideWidgetAccess(String owner, String self) {
        String current = owner;
        for (int depth = 0; current != null && depth < 32; depth++) {
            // A widget's own class, or one above the access's owner, may still use the protected field.
            if (current.equals(self)) return false;
            if (current.startsWith(GUI_PACKAGE)) return !current.equals(TAB_OVERLAY);
            if (current.startsWith("net/minecraft/") || current.startsWith("com/mojang/") || current.startsWith("java/")) {
                return false;
            }
            ClassNode shape = shape(current);
            // An unreadable class proves nothing, and a mod's own visible field is not the widget's.
            if (shape == null || declaresVisible(shape)) return false;
            current = shape.superName;
        }
        return false;
    }

    private static ClassNode shape(String name) {
        ClassNode node = RetromodTransformer.readCurrentJarClassShapeForAdapter(name);
        if (node != null) return node;
        byte[] library = RetromodTransformer.readLinkedLibraryClassForAdapter(name);
        if (library == null) return null;
        ClassNode linked = new ClassNode();
        new ClassReader(library).accept(linked, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        return linked;
    }

    private static boolean declaresVisible(ClassNode node) {
        for (FieldNode field : node.fields) {
            if (field.name.equals("visible") && field.desc.equals("Z")) return true;
        }
        return false;
    }

    // 26.4 plays a sound only when resolveAndSelectSound succeeds, so a sound that still implements 26.3's
    // getOrResolve gets one that calls it and applies 26.3's own checks to what it picked.
    private static int addResolveBridge(ClassNode node) {
        if ((node.access & Opcodes.ACC_INTERFACE) != 0 || StaticFieldIdStamper.isMixin(node)) return 0;
        MethodNode old = declared(node, "getOrResolve", OLD_RESOLVE);
        if (old == null || (old.access & (Opcodes.ACC_STATIC | Opcodes.ACC_ABSTRACT)) != 0) return 0;
        if (declared(node, "resolveAndSelectSound", NEW_RESOLVE) != null) return 0;
        MethodNode bridge = new MethodNode(Opcodes.ACC_PUBLIC, "resolveAndSelectSound", NEW_RESOLVE, null, null);
        InsnList code = bridge.instructions;
        code.add(new VarInsnNode(Opcodes.ALOAD, 0));
        code.add(new VarInsnNode(Opcodes.ALOAD, 0));
        code.add(new VarInsnNode(Opcodes.ALOAD, 1));
        code.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, node.name, "getOrResolve", OLD_RESOLVE, false));
        code.add(new MethodInsnNode(Opcodes.INVOKESTATIC, EMPTY_SOUNDS, "selected", SELECTED, false));
        code.add(new InsnNode(Opcodes.IRETURN));
        node.methods.add(bridge);
        return 1;
    }

    // A super.getOrResolve(manager) the redirect pass marked runs the superclass's 26.4 resolution instead, and
    // answers what 26.3's returned: the chosen sound event, or null when nothing resolved.
    private static int restoreSuperResolve(ClassNode node) {
        int changes = 0;
        for (MethodNode method : node.methods) {
            for (AbstractInsnNode insn : calls(node, method, EMPTY_SOUNDS, SUPER_RESOLVE)) {
                InsnList code = new InsnList();
                code.add(new MethodInsnNode(Opcodes.INVOKESPECIAL, node.superName, "resolveAndSelectSound", NEW_RESOLVE, false));
                code.add(new VarInsnNode(Opcodes.ALOAD, 0));
                code.add(new MethodInsnNode(Opcodes.INVOKESTATIC, EMPTY_SOUNDS, "resolved",
                        "(Z" + SOUND_INSTANCE + ")Lnet/minecraft/client/sounds/WeighedSoundEvents;", false));
                method.instructions.insert(insn, code);
                method.instructions.remove(insn);
                changes++;
            }
        }
        return changes;
    }

    // 26.4 narrates through narrationPriority(trigger), so an old class that implements only narrationPriority(), such as
    // a list entry, gets the new form, which calls it. Without it 26.4 throws AbstractMethodError or skips the override.
    private static int addPriorityBridge(ClassNode node) {
        if ((node.access & Opcodes.ACC_INTERFACE) != 0 || StaticFieldIdStamper.isMixin(node)) return 0;
        MethodNode old = declared(node, PRIORITY, OLD_PRIORITY);
        if (old == null || (old.access & (Opcodes.ACC_STATIC | Opcodes.ACC_ABSTRACT | Opcodes.ACC_PRIVATE)) != 0) return 0;
        if (declared(node, PRIORITY, NEW_PRIORITY) != null) return 0;
        MethodNode bridge = new MethodNode(Opcodes.ACC_PUBLIC, PRIORITY, NEW_PRIORITY, null, null);
        bridge.instructions.add(new VarInsnNode(Opcodes.ALOAD, 0));
        bridge.instructions.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, node.name, PRIORITY, OLD_PRIORITY, false));
        bridge.instructions.add(new InsnNode(Opcodes.ARETURN));
        node.methods.add(bridge);
        return 1;
    }

    // A super.narrationPriority() the redirect pass marked asks the superclass's 26.4 form with the trigger 26.3's
    // answer matches, instead of going back through the receiver's own override.
    private static int restoreSuperPriority(ClassNode node) {
        int changes = 0;
        for (MethodNode method : node.methods) {
            for (AbstractInsnNode insn : calls(node, method, LegacyOldGui264.HELPER, SUPER_PRIORITY)) {
                InsnList code = new InsnList();
                code.add(new FieldInsnNode(Opcodes.GETSTATIC, TRIGGER, "SYSTEM", "L" + TRIGGER + ";"));
                code.add(new MethodInsnNode(Opcodes.INVOKESPECIAL, node.superName, PRIORITY, NEW_PRIORITY, false));
                method.instructions.insert(insn, code);
                method.instructions.remove(insn);
                changes++;
            }
        }
        return changes;
    }

    // The marker calls in one method. A mixin is left alone, since its superclass is not the one its code runs in.
    private static List<AbstractInsnNode> calls(ClassNode node, MethodNode method, String owner, String name) {
        List<AbstractInsnNode> found = new ArrayList<>();
        if (method.instructions == null || StaticFieldIdStamper.isMixin(node)) return found;
        for (AbstractInsnNode insn : method.instructions.toArray()) {
            if (insn instanceof MethodInsnNode call && call.getOpcode() == Opcodes.INVOKESTATIC
                    && call.owner.equals(owner) && call.name.equals(name)) {
                found.add(insn);
            }
        }
        return found;
    }

    // 26.4's container screen tests an outside click from its own position: hasClickedOutside(x, y). A call to the old
    // vanilla form drops the position it passed, and an old override gets the new form, which calls it with that position.
    private static int adaptClickedOutside(ClassNode node) {
        int changes = 0;
        for (MethodNode method : node.methods) {
            if (method.instructions == null) continue;
            for (AbstractInsnNode insn : method.instructions.toArray()) {
                if (!(insn instanceof MethodInsnNode call) || !call.name.equals(OUTSIDE) || !call.desc.equals(OLD_OUTSIDE)) continue;
                if (call.getOpcode() != Opcodes.INVOKEVIRTUAL && call.getOpcode() != Opcodes.INVOKESPECIAL) continue;
                if (!reachesVanillaOutsideTest(call.owner, node)) continue;
                InsnList pops = new InsnList();
                pops.add(new InsnNode(Opcodes.POP));
                pops.add(new InsnNode(Opcodes.POP));
                method.instructions.insertBefore(call, pops);
                call.desc = NEW_OUTSIDE;
                changes++;
            }
        }
        return changes + addOutsideBridge(node) + adaptOutsideShadow(node);
    }

    // A mixin on a container screen that shadows the old test gets the same rule: the shadow becomes the screen's own new
    // test, and each of the mixin's calls to it drops the position it passed. Mixin finds a shadow only in the target itself.
    private static int adaptOutsideShadow(ClassNode node) {
        if (!StaticFieldIdStamper.isMixin(node)) return 0;
        MethodNode shadow = declared(node, OUTSIDE, OLD_OUTSIDE);
        String target = soleMixinTarget(node);
        if (shadow == null || !isShadow(shadow) || declared(node, OUTSIDE, NEW_OUTSIDE) != null
                || target == null || !target.startsWith(CONTAINER_SCREENS)) {
            return 0;
        }
        ClassNode host = com.retromod.core.ClassResourceInspector.read(target);
        if (host == null || declared(host, OUTSIDE, NEW_OUTSIDE) == null || declared(host, OUTSIDE, OLD_OUTSIDE) != null) return 0;
        shadow.desc = NEW_OUTSIDE;
        shadow.signature = null;
        shadow.parameters = null;
        shadow.visibleParameterAnnotations = null;
        shadow.invisibleParameterAnnotations = null;
        int changes = 1;
        for (MethodNode method : node.methods) {
            for (AbstractInsnNode insn : method.instructions.toArray()) {
                if (insn instanceof MethodInsnNode call && call.owner.equals(node.name) && call.name.equals(OUTSIDE)
                        && call.desc.equals(OLD_OUTSIDE)) {
                    method.instructions.insertBefore(call, new InsnNode(Opcodes.POP));
                    method.instructions.insertBefore(call, new InsnNode(Opcodes.POP));
                    call.desc = NEW_OUTSIDE;
                    changes++;
                }
            }
        }
        return changes;
    }

    private static boolean isShadow(MethodNode method) {
        for (List<org.objectweb.asm.tree.AnnotationNode> annotations : java.util.Arrays.asList(method.visibleAnnotations,
                method.invisibleAnnotations)) {
            if (annotations == null) continue;
            for (org.objectweb.asm.tree.AnnotationNode annotation : annotations) {
                if (annotation.desc.equals("Lorg/spongepowered/asm/mixin/Shadow;")) return true;
            }
        }
        return false;
    }

    /** The one class the mixin's {@code @Mixin} names, or null. */
    private static String soleMixinTarget(ClassNode node) {
        List<String> targets = new ArrayList<>();
        for (List<org.objectweb.asm.tree.AnnotationNode> annotations : java.util.Arrays.asList(node.visibleAnnotations,
                node.invisibleAnnotations)) {
            if (annotations == null) continue;
            for (org.objectweb.asm.tree.AnnotationNode annotation : annotations) {
                if (!annotation.desc.equals("Lorg/spongepowered/asm/mixin/Mixin;") || annotation.values == null) continue;
                for (int i = 0; i + 1 < annotation.values.size(); i += 2) {
                    if (!(annotation.values.get(i + 1) instanceof List<?> values)) continue;
                    for (Object value : values) {
                        if (value instanceof org.objectweb.asm.Type type) targets.add(type.getInternalName());
                        if (value instanceof String name) targets.add(name.replace('.', '/'));
                    }
                }
            }
        }
        return targets.size() == 1 ? targets.get(0) : null;
    }

    private static int addOutsideBridge(ClassNode node) {
        if ((node.access & Opcodes.ACC_INTERFACE) != 0 || StaticFieldIdStamper.isMixin(node)) return 0;
        MethodNode old = declared(node, OUTSIDE, OLD_OUTSIDE);
        if (old == null || (old.access & (Opcodes.ACC_STATIC | Opcodes.ACC_PRIVATE)) != 0) return 0;
        if (declared(node, OUTSIDE, NEW_OUTSIDE) != null || !isContainerScreen(node.superName, node)) return 0;
        MethodNode bridge = new MethodNode(old.access & (Opcodes.ACC_PUBLIC | Opcodes.ACC_PROTECTED), OUTSIDE, NEW_OUTSIDE,
                null, null);
        InsnList code = bridge.instructions;
        code.add(new VarInsnNode(Opcodes.ALOAD, 0));
        code.add(new VarInsnNode(Opcodes.DLOAD, 1));
        code.add(new VarInsnNode(Opcodes.DLOAD, 3));
        for (String position : new String[] {"leftPos", "topPos"}) {
            code.add(new VarInsnNode(Opcodes.ALOAD, 0));
            code.add(new FieldInsnNode(Opcodes.GETFIELD, node.name, position, "I"));
        }
        code.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, node.name, OUTSIDE, OLD_OUTSIDE, false));
        code.add(new InsnNode(Opcodes.IRETURN));
        node.methods.add(bridge);
        return 1;
    }

    // Whether a call naming this owner ends at the container screen's own test, with no mod class declaring the old form.
    private static boolean reachesVanillaOutsideTest(String owner, ClassNode self) {
        String current = owner;
        for (int depth = 0; current != null && depth < 32; depth++) {
            if (current.startsWith(CONTAINER_SCREENS)) return true;
            if (current.startsWith("net/minecraft/") || current.startsWith("java/")) return false;
            ClassNode shape = current.equals(self.name) ? self : shape(current);
            if (shape == null || declared(shape, OUTSIDE, OLD_OUTSIDE) != null) return false;
            current = shape.superName;
        }
        return false;
    }

    private static boolean isContainerScreen(String superName, ClassNode self) {
        String current = superName;
        for (int depth = 0; current != null && depth < 32; depth++) {
            if (current.startsWith(CONTAINER_SCREENS)) return true;
            if (current.startsWith("net/minecraft/") || current.startsWith("java/")) return false;
            ClassNode shape = shape(current);
            if (shape == null) return false;
            current = shape.superName;
        }
        return false;
    }

    private static MethodNode declared(ClassNode node, String name, String desc) {
        for (MethodNode method : node.methods) {
            if (method.name.equals(name) && method.desc.equals(desc)) return method;
        }
        return null;
    }
}
