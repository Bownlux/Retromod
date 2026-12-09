/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.ClassResourceInspector;
import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import com.retromod.core.SyntheticEmbedder;
import com.retromod.shim.common.embedded.LegacyLog;
import com.retromod.shim.common.embedded.LegacyServerLevelOverrides;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FrameNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.LabelNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TryCatchBlockNode;
import org.objectweb.asm.tree.TypeInsnNode;
import org.objectweb.asm.tree.VarInsnNode;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BiPredicate;
import java.util.function.Function;

/** Keeps an old mob's doHurtTarget and shouldDropLoot overrides running after the game gave each a server level parameter. */
public final class LegacyServerLevelOverrideAdapter {

    public static final String HURT_FLAG = "entity.server-level-hurt-target";
    public static final String LOOT_FLAG = "entity.server-level-drop-loot";
    static final String LIVING = "net/minecraft/world/entity/LivingEntity";
    static final String ENTITY = "net/minecraft/world/entity/Entity";
    static final String SERVER_LEVEL = "net/minecraft/server/level/ServerLevel";
    static final String HELPER = "com/retromod/shim/common/embedded/LegacyServerLevelOverrides";
    static final String LEGACY_LOG = "com/retromod/shim/common/embedded/LegacyLog";
    static final String MIXIN = "Lorg/spongepowered/asm/mixin/Mixin;";

    /** One method that gained the server level as its first parameter, on the first host named. */
    record Change(String name, String oldDesc, String newDesc, int access, String firstHost, String flag) {}

    static final Change HURT_TARGET = new Change("doHurtTarget", "(L" + ENTITY + ";)Z", "(L" + SERVER_LEVEL + ";L" + ENTITY + ";)Z",
            Opcodes.ACC_PUBLIC, "1.21.2", HURT_FLAG);
    // shouldDropLoot kept no parameter through 1.21.8.
    static final Change DROP_LOOT = new Change("shouldDropLoot", "()Z", "(L" + SERVER_LEVEL + ";)Z", Opcodes.ACC_PROTECTED,
            "1.21.9", LOOT_FLAG);
    static final List<Change> CHANGES = List.of(HURT_TARGET, DROP_LOOT);

    private LegacyServerLevelOverrideAdapter() {}

    public static void register(RetromodTransformer t) {
        register(t, ClassResourceInspector::read);
    }

    /** Turns on each change the host's LivingEntity shows on its own; offline the version decides. */
    static void register(RetromodTransformer t, Function<String, ClassNode> host) {
        ClassNode living = host.apply(LIVING);
        boolean any = false;
        for (Change change : CHANGES) {
            if (!moved(living, change)) continue;
            t.enablePostProcess(change.flag());
            any = true;
        }
        if (!any) return;
        SyntheticEmbedder.registerClassResource(t, HELPER, LegacyServerLevelOverrides.class);
        SyntheticEmbedder.registerClassResource(t, LEGACY_LOG, LegacyLog.class);
    }

    static boolean moved(ClassNode living, Change change) {
        if (living == null) return RetromodVersion.compareMcVersions(RetromodVersion.TARGET_MC_VERSION, change.firstHost()) >= 0;
        return declares(living, change.name(), change.newDesc()) && !declares(living, change.name(), change.oldDesc());
    }

    /** Returns the class unchanged unless the mod was built before a change the host shows and the class calls or overrides it. */
    public static byte[] apply(byte[] bytes, String modSourceVersion, boolean hurtTarget, boolean dropLoot) {
        if (modSourceVersion == null) return bytes;
        List<Change> active = new ArrayList<>();
        for (Change change : CHANGES) {
            boolean on = change == HURT_TARGET ? hurtTarget : dropLoot;
            if (on && RetromodVersion.compareMcVersions(modSourceVersion, change.firstHost()) < 0) active.add(change);
        }
        return active.isEmpty() ? bytes : apply(bytes, active, RetromodTransformer::currentJarClassInheritsFrom);
    }

    static byte[] apply(byte[] bytes, List<Change> active, BiPredicate<String, String> inheritsFrom) {
        String text = new String(bytes, StandardCharsets.ISO_8859_1);
        if (active.stream().noneMatch(change -> text.contains(change.name()))) return bytes;
        ClassReader reader = new ClassReader(bytes);
        if (reader.getClassName().startsWith("net/minecraft/") || (reader.getAccess() & Opcodes.ACC_INTERFACE) != 0) return bytes;
        ClassNode node = new ClassNode();
        reader.accept(node, 0);
        // A mixin's members merge into its target, where an added method would replace the host's own.
        if (isMixin(node)) return bytes;
        boolean changed = false;
        for (MethodNode method : node.methods) changed |= passServerLevel(method, active, inheritsFrom);
        if (isLiving(node.superName, inheritsFrom)) {
            for (Change change : active) changed |= addNewForm(node, change);
        }
        if (!changed) return bytes;
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        node.accept(writer);
        return writer.toByteArray();
    }

    /** An old call, a super call included, gets the entity's own level, which only a server level ever ran these on. */
    private static boolean passServerLevel(MethodNode method, List<Change> active, BiPredicate<String, String> inheritsFrom) {
        // A form this adapter added already calls the old override exactly, so a second pass leaves it alone.
        if ((method.access & Opcodes.ACC_SYNTHETIC) != 0 && active.stream().anyMatch(c -> c.name().equals(method.name)
                && c.newDesc().equals(method.desc))) return false;
        boolean changed = false;
        for (AbstractInsnNode insn : method.instructions.toArray()) {
            if (!(insn instanceof MethodInsnNode call) || (call.getOpcode() != Opcodes.INVOKEVIRTUAL && call.getOpcode() != Opcodes.INVOKESPECIAL)
                    || !isLiving(call.owner, inheritsFrom)) continue;
            Change change = active.stream().filter(c -> c.name().equals(call.name) && c.oldDesc().equals(call.desc)).findFirst().orElse(null);
            if (change == null) continue;
            InsnList level = new InsnList();
            // The target entity, when there is one, waits in a fresh local while the receiver's level goes under it.
            int slot = method.maxLocals;
            boolean target = change == HURT_TARGET;
            if (target) level.add(new VarInsnNode(Opcodes.ASTORE, slot));
            level.add(new InsnNode(Opcodes.DUP));
            level.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, ENTITY, "level", "()Lnet/minecraft/world/level/Level;", false));
            level.add(new TypeInsnNode(Opcodes.CHECKCAST, SERVER_LEVEL));
            if (target) level.add(new VarInsnNode(Opcodes.ALOAD, slot));
            method.instructions.insertBefore(call, level);
            call.desc = change.newDesc();
            if (target) method.maxLocals += 1;
            changed = true;
        }
        return changed;
    }

    /** A class overriding the old form gets the new one, which runs that override, or the game's own method if it fails to link. */
    private static boolean addNewForm(ClassNode node, Change change) {
        MethodNode old = find(node, change.name(), change.oldDesc());
        if (old == null || (old.access & (Opcodes.ACC_ABSTRACT | Opcodes.ACC_PRIVATE)) != 0
                || find(node, change.name(), change.newDesc()) != null) return false;
        boolean target = change == HURT_TARGET;
        MethodNode method = new MethodNode(change.access() | Opcodes.ACC_SYNTHETIC, change.name(), change.newDesc(), null, null);
        InsnList code = method.instructions;
        LabelNode start = new LabelNode();
        LabelNode end = new LabelNode();
        LabelNode failed = new LabelNode();
        code.add(start);
        code.add(new VarInsnNode(Opcodes.ALOAD, 0));
        if (target) code.add(new VarInsnNode(Opcodes.ALOAD, 2));
        // invokespecial on the class itself runs exactly this override, so a subclass's own new form is never re-entered.
        code.add(new MethodInsnNode(Opcodes.INVOKESPECIAL, node.name, change.name(), change.oldDesc(), false));
        code.add(end);
        code.add(new InsnNode(Opcodes.IRETURN));
        code.add(failed);
        Object[] locals = target ? new Object[] {node.name, SERVER_LEVEL, ENTITY} : new Object[] {node.name, SERVER_LEVEL};
        if ((node.version & 0xFFFF) >= Opcodes.V1_6) {
            code.add(new FrameNode(Opcodes.F_FULL, locals.length, locals, 1, new Object[] {"java/lang/LinkageError"}));
        }
        int failure = locals.length;
        code.add(new VarInsnNode(Opcodes.ASTORE, failure));
        code.add(new VarInsnNode(Opcodes.ALOAD, 0));
        code.add(new LdcInsnNode(change.name()));
        code.add(new VarInsnNode(Opcodes.ALOAD, failure));
        code.add(new MethodInsnNode(Opcodes.INVOKESTATIC, HELPER, "fellBack", "(Ljava/lang/Object;Ljava/lang/String;Ljava/lang/Throwable;)V", false));
        code.add(new VarInsnNode(Opcodes.ALOAD, 0));
        code.add(new VarInsnNode(Opcodes.ALOAD, 1));
        if (target) code.add(new VarInsnNode(Opcodes.ALOAD, 2));
        code.add(new MethodInsnNode(Opcodes.INVOKESPECIAL, node.superName, change.name(), change.newDesc(), false));
        code.add(new InsnNode(Opcodes.IRETURN));
        method.tryCatchBlocks.add(new TryCatchBlockNode(start, end, failed, "java/lang/LinkageError"));
        method.maxLocals = failure + 1;
        node.methods.add(method);
        return true;
    }

    private static boolean isLiving(String owner, BiPredicate<String, String> inheritsFrom) {
        return owner != null && (LegacyVanillaMemberBridge.ENTITY_OWNERS.contains(owner) && !owner.equals(ENTITY)
                || inheritsFrom.test(owner, LIVING));
    }

    private static boolean isMixin(ClassNode node) {
        for (List<AnnotationNode> annotations : List.of(
                node.invisibleAnnotations == null ? List.<AnnotationNode>of() : node.invisibleAnnotations,
                node.visibleAnnotations == null ? List.<AnnotationNode>of() : node.visibleAnnotations)) {
            for (AnnotationNode annotation : annotations) {
                if (MIXIN.equals(annotation.desc)) return true;
            }
        }
        return false;
    }

    private static boolean declares(ClassNode node, String name, String desc) {
        return node.methods.stream().anyMatch(m -> m.name.equals(name) && m.desc.equals(desc));
    }

    private static MethodNode find(ClassNode node, String name, String desc) {
        for (MethodNode method : node.methods) {
            if (method.name.equals(name) && method.desc.equals(desc) && (method.access & Opcodes.ACC_STATIC) == 0) return method;
        }
        return null;
    }
}
