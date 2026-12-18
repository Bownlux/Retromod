/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.util.SafeClassWriter;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.IntInsnNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Turns the command requirements of mods made for 26.3 into the permission checks 26.4 keeps in its command tree. */
public final class LegacyCommandRequirement264Adapter {

    private static final Logger LOGGER = LoggerFactory.getLogger("retromod-commands");

    public static final String FLAG = "command-requirement-264";
    // The method LegacyCommandNodes.requires looks for on a predicate class.
    static final String PERMISSION_FORM = "retromod$testPermissions";
    // The level LegacyCommandNodes also falls back to when a requirement shows no level of its own.
    static final int OWNER_LEVEL = 4;
    private static final String SOURCE = "net/minecraft/commands/CommandSourceStack";
    private static final String PERMISSION_SET = "net/minecraft/server/permissions/PermissionSet";
    private static final String PREDICATE = "java/util/function/Predicate";
    private static final String SUPPLIER = "net/minecraft/server/permissions/PermissionSetSupplier";
    private static final String SOURCE_TEST = "(L" + SOURCE + ";)Z";
    private static final String PERMISSIONS = "()L" + PERMISSION_SET + ";";
    // The bridge 26.1 and newer send the old CommandSourceStack.hasPermission(int) to.
    private static final String LEVEL_BRIDGE = "com/retromod/shim/fabric/embedded/ItemSafetyShim";
    private static final String LEVEL_DESC = "(Ljava/lang/Object;I)Z";
    private static final String METAFACTORY = "java/lang/invoke/LambdaMetafactory";
    private static final String MIXIN = "Lorg/spongepowered/asm/mixin/Mixin;";
    private static final String COPY_SUFFIX = "$retromodPermissions";
    // Types a server command source also is, so a lambda on one of them may be a server requirement.
    private static final Set<String> SHARED_SOURCES = Set.of("java/lang/Object", SOURCE, SUPPLIER,
            "net/minecraft/commands/ExecutionCommandSource");
    // The level each named permission constant stands for.
    private static final Map<String, Integer> LEVEL_CONSTANTS = Map.of(
            "net/minecraft/server/permissions/PermissionLevel.MODERATORS", 1,
            "net/minecraft/server/permissions/PermissionLevel.GAMEMASTERS", 2,
            "net/minecraft/server/permissions/PermissionLevel.ADMINS", 3,
            "net/minecraft/server/permissions/PermissionLevel.OWNERS", 4,
            "net/minecraft/server/permissions/Permissions.COMMANDS_MODERATOR", 1,
            "net/minecraft/server/permissions/Permissions.COMMANDS_GAMEMASTER", 2,
            "net/minecraft/server/permissions/Permissions.COMMANDS_ADMIN", 3,
            "net/minecraft/server/permissions/Permissions.COMMANDS_OWNER", 4);

    private LegacyCommandRequirement264Adapter() {}

    /** Returns the original bytes when the class makes no command requirement it can improve, or when rewriting fails. */
    public static byte[] apply(byte[] classBytes) {
        if (classBytes == null) return null;
        String text = new String(classBytes, StandardCharsets.ISO_8859_1);
        if (!text.contains(SOURCE_TEST) && !text.contains(LegacyCommands264.REQUIRES_HELPER)) return classBytes;
        try {
            ClassReader reader = new ClassReader(classBytes);
            ClassNode node = new ClassNode();
            reader.accept(node, 0);
            // A mixin's methods merge into a vanilla class, so its lambdas and their copies are left to it.
            if (isMixin(node)) return classBytes;
            int changes = rewriteRequirements(node);
            if (changes == 0) return classBytes;
            SafeClassWriter writer = new SafeClassWriter(reader, ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
            node.accept(writer);
            LOGGER.debug("Rewrote {} command requirement(s) in {} for 26.4", changes, node.name);
            return writer.toByteArray();
        } catch (Throwable t) {
            LOGGER.debug("Command requirement adaptation skipped ({}); left unchanged", t.toString());
            return classBytes;
        }
    }

    private static int rewriteRequirements(ClassNode node) {
        int changes = 0;
        Map<String, MethodNode> copies = new HashMap<>();
        for (MethodNode method : List.copyOf(node.methods)) {
            if (method.instructions == null) continue;
            for (AbstractInsnNode insn : method.instructions.toArray()) {
                if (insn instanceof InvokeDynamicInsnNode lambda && isSourceLambda(lambda)) {
                    changes += rewriteLambda(node, method, lambda, copies);
                } else if (insn instanceof InvokeDynamicInsnNode lambda && isWiderSourceLambda(lambda)
                        && isRequires(realNext(lambda))) {
                    // A lambda on a wider type, such as Kotlin's Object, is only known to be a requirement here.
                    changes += rewriteLambda(node, method, lambda, copies);
                } else if (insn instanceof MethodInsnNode call && isRequiresHelper(call)
                        && isOtherSourceLambda(realPrevious(call))) {
                    // A requirement on another source, such as a Fabric client command's, goes back to the host call.
                    call.setOpcode(Opcodes.INVOKEVIRTUAL);
                    call.owner = "com/mojang/brigadier/builder/ArgumentBuilder";
                    call.desc = LegacyCommands264.REQUIRES;
                    call.itf = false;
                    changes++;
                }
            }
        }
        return changes + addPermissionForm(node);
    }

    private static int rewriteLambda(ClassNode node, MethodNode method, InvokeDynamicInsnNode lambda,
                                      Map<String, MethodNode> copies) {
        Handle impl = (Handle) lambda.bsmArgs[1];
        MethodNode body = impl.getOwner().equals(node.name) ? find(node, impl.getName(), impl.getDesc()) : null;
        InsnList wrap = new InsnList();
        if (body != null && copiable(body) && readsOnlyPermissions(body)) {
            // A lambda that reads only permissions becomes the same check on the permission set, wherever it is kept.
            MethodNode copy = copies.computeIfAbsent(body.name + body.desc,
                    key -> permissionCopy(node, body, body.name + COPY_SUFFIX, Opcodes.ACC_PRIVATE));
            lambda.bsmArgs[1] = new Handle(impl.getTag(), node.name, copy.name, copy.desc, impl.isInterface());
            lambda.bsmArgs[2] = Type.getMethodType("(L" + PERMISSION_SET + ";)Z");
            wrap.add(new MethodInsnNode(Opcodes.INVOKESTATIC, LegacyCommands264.NODES, "permissionRequirement",
                    "(L" + PREDICATE + ";)L" + PREDICATE + ";", false));
        } else if (isRequires(realNext(lambda))) {
            // One passed straight to requires keeps the highest level its body asks for.
            wrap.add(new LdcInsnNode(node.name.replace('/', '.')));
            wrap.add(new InsnNode(Opcodes.ICONST_0 + fallbackLevel(body)));
            wrap.add(new MethodInsnNode(Opcodes.INVOKESTATIC, LegacyCommands264.NODES, "serverRequirement",
                    "(L" + PREDICATE + ";Ljava/lang/String;I)L" + PREDICATE + ";", false));
        } else {
            // Kept elsewhere: the requires helper turns it into a check where it is passed.
            return 0;
        }
        method.instructions.insert(lambda, wrap);
        return 1;
    }

    // An abstract or native method has no body to copy (Chunky's this::hasPermission); a copy without code fails the class.
    private static boolean copiable(MethodNode body) {
        return (body.access & (Opcodes.ACC_ABSTRACT | Opcodes.ACC_NATIVE)) == 0 && body.instructions.size() > 0;
    }

    // A predicate class whose own test reads only permissions gets a public copy on the permission set.
    private static int addPermissionForm(ClassNode node) {
        if ((node.access & Opcodes.ACC_INTERFACE) != 0 || !node.interfaces.contains(PREDICATE)) return 0;
        MethodNode test = find(node, "test", SOURCE_TEST);
        if (test == null || (test.access & (Opcodes.ACC_STATIC | Opcodes.ACC_ABSTRACT)) != 0) return 0;
        if (find(node, PERMISSION_FORM, "(L" + PERMISSION_SET + ";)Z") != null || !readsOnlyPermissions(test)) return 0;
        permissionCopy(node, test, PERMISSION_FORM, Opcodes.ACC_PUBLIC);
        return 1;
    }

    private static boolean isRequires(AbstractInsnNode insn) {
        if (!(insn instanceof MethodInsnNode call)) return false;
        if (isRequiresHelper(call)) return true;
        return call.name.equals("requires") && call.desc.equals(LegacyCommands264.REQUIRES)
                && call.owner.startsWith("com/mojang/brigadier/builder/");
    }

    private static boolean isRequiresHelper(MethodInsnNode call) {
        return call.getOpcode() == Opcodes.INVOKESTATIC && call.owner.equals(LegacyCommands264.NODES)
                && call.name.equals("requires") && call.desc.equals(LegacyCommands264.REQUIRES_HELPER);
    }

    private static boolean isPredicateLambda(InvokeDynamicInsnNode lambda) {
        return lambda.bsm.getOwner().equals(METAFACTORY) && lambda.bsmArgs.length >= 3
                && Type.getReturnType(lambda.desc).getInternalName().equals(PREDICATE)
                && lambda.bsmArgs[1] instanceof Handle && lambda.bsmArgs[2] instanceof Type;
    }

    private static boolean isSourceLambda(InvokeDynamicInsnNode lambda) {
        return isPredicateLambda(lambda) && ((Type) lambda.bsmArgs[2]).getDescriptor().equals(SOURCE_TEST);
    }

    // A lambda on a type a server command source also is, other than the source itself.
    private static boolean isWiderSourceLambda(InvokeDynamicInsnNode lambda) {
        String source = lambdaSource(lambda);
        return source != null && !source.equals(SOURCE) && SHARED_SOURCES.contains(source);
    }

    // A lambda on a type a server command source is not, which can only be another source's requirement.
    private static boolean isOtherSourceLambda(AbstractInsnNode insn) {
        if (!(insn instanceof InvokeDynamicInsnNode lambda)) return false;
        String source = lambdaSource(lambda);
        return source != null && !SHARED_SOURCES.contains(source);
    }

    private static String lambdaSource(InvokeDynamicInsnNode lambda) {
        if (!isPredicateLambda(lambda)) return null;
        Type[] sources = ((Type) lambda.bsmArgs[2]).getArgumentTypes();
        return sources.length == 1 && sources[0].getSort() == Type.OBJECT ? sources[0].getInternalName() : null;
    }

    // Every use of the source is source.permissions(), or the old level check on it, so a permission set answers the same.
    private static boolean readsOnlyPermissions(MethodNode body) {
        int source = sourceSlot(body);
        for (AbstractInsnNode insn : body.instructions) {
            if (!(insn instanceof VarInsnNode local) || local.var != source) continue;
            if (local.getOpcode() != Opcodes.ALOAD) return false;
            if (isPermissionsCall(realNext(local)) || levelCheckAfter(local, source) != null) continue;
            return false;
        }
        return true;
    }

    // The highest level a requirement's body passes to a level check or names, or the owners' level when it shows none.
    private static int fallbackLevel(MethodNode body) {
        int level = 0;
        if (body != null) {
            for (AbstractInsnNode insn : body.instructions) {
                Integer passed = isLevelCheck(insn) ? intValue(realPrevious(insn)) : null;
                if (passed != null) level = Math.max(level, passed);
                if (insn instanceof FieldInsnNode field && field.getOpcode() == Opcodes.GETSTATIC) {
                    level = Math.max(level, LEVEL_CONSTANTS.getOrDefault(field.owner + "." + field.name, 0));
                }
            }
        }
        return level > 0 && level <= OWNER_LEVEL ? level : OWNER_LEVEL;
    }

    /** A copy of {@code body} named {@code name} that takes the permission set in place of the source. */
    private static MethodNode permissionCopy(ClassNode node, MethodNode body, String name, int visibility) {
        Type[] args = Type.getArgumentTypes(body.desc);
        args[args.length - 1] = Type.getObjectType(PERMISSION_SET);
        String desc = Type.getMethodDescriptor(Type.BOOLEAN_TYPE, args);
        int access = (body.access & Opcodes.ACC_STATIC) | visibility | Opcodes.ACC_SYNTHETIC;
        MethodNode copy = new MethodNode(access, name, desc, null, null);
        body.accept(copy);
        copy.name = name;
        copy.desc = desc;
        copy.access = access;
        copy.signature = null;
        // The source slot now holds the permission set, so its debug entry would lie.
        copy.localVariables = null;
        int source = sourceSlot(body);
        for (AbstractInsnNode insn : copy.instructions.toArray()) {
            if (!(insn instanceof VarInsnNode local) || local.var != source) continue;
            AbstractInsnNode next = realNext(local);
            MethodInsnNode level = levelCheckAfter(local, source);
            if (isPermissionsCall(next)) {
                copy.instructions.remove(next);
            } else if (level != null) {
                level.owner = LegacyCommands264.NODES;
                level.name = "hasPermission";
            }
        }
        node.methods.add(copy);
        return copy;
    }

    // The old level check right after the source and the level it is given.
    private static MethodInsnNode levelCheckAfter(AbstractInsnNode local, int source) {
        AbstractInsnNode level = levelPushEnd(realNext(local), source);
        AbstractInsnNode check = level == null ? null : realNext(level);
        return isLevelCheck(check) ? (MethodInsnNode) check : null;
    }

    // The last instruction of a level push that leaves the source alone: a constant, an int local, or an int field.
    private static AbstractInsnNode levelPushEnd(AbstractInsnNode insn, int source) {
        if (insn == null) return null;
        if (intValue(insn) != null || insn.getOpcode() == Opcodes.ILOAD || isIntField(insn, Opcodes.GETSTATIC)) return insn;
        boolean holder = insn instanceof VarInsnNode local && local.getOpcode() == Opcodes.ALOAD && local.var != source;
        return holder && isIntField(realNext(insn), Opcodes.GETFIELD) ? realNext(insn) : null;
    }

    private static boolean isIntField(AbstractInsnNode insn, int opcode) {
        return insn instanceof FieldInsnNode field && field.getOpcode() == opcode && field.desc.equals("I");
    }

    private static int sourceSlot(MethodNode body) {
        int slot = (body.access & Opcodes.ACC_STATIC) != 0 ? 0 : 1;
        Type[] args = Type.getArgumentTypes(body.desc);
        for (int i = 0; i < args.length - 1; i++) slot += args[i].getSize();
        return slot;
    }

    private static boolean isPermissionsCall(AbstractInsnNode insn) {
        if (!(insn instanceof MethodInsnNode call) || !call.name.equals("permissions") || !call.desc.equals(PERMISSIONS)) {
            return false;
        }
        return call.getOpcode() == Opcodes.INVOKEVIRTUAL && call.owner.equals(SOURCE)
                || call.getOpcode() == Opcodes.INVOKEINTERFACE && call.owner.equals(SUPPLIER);
    }

    private static boolean isLevelCheck(AbstractInsnNode insn) {
        return insn instanceof MethodInsnNode call && call.getOpcode() == Opcodes.INVOKESTATIC
                && call.owner.equals(LEVEL_BRIDGE) && call.name.equals("hasPermission") && call.desc.equals(LEVEL_DESC);
    }

    private static Integer intValue(AbstractInsnNode insn) {
        if (insn == null) return null;
        int op = insn.getOpcode();
        if (op >= Opcodes.ICONST_M1 && op <= Opcodes.ICONST_5) return op - Opcodes.ICONST_0;
        if (insn instanceof IntInsnNode push && (op == Opcodes.BIPUSH || op == Opcodes.SIPUSH)) return push.operand;
        return insn instanceof LdcInsnNode ldc && ldc.cst instanceof Integer value ? value : null;
    }

    private static boolean isMixin(ClassNode node) {
        for (List<AnnotationNode> annotations : java.util.Arrays.asList(node.invisibleAnnotations, node.visibleAnnotations)) {
            if (annotations == null) continue;
            for (AnnotationNode annotation : annotations) {
                if (MIXIN.equals(annotation.desc)) return true;
            }
        }
        return false;
    }

    private static MethodNode find(ClassNode node, String name, String desc) {
        for (MethodNode method : node.methods) {
            if (method.name.equals(name) && method.desc.equals(desc)) return method;
        }
        return null;
    }

    private static AbstractInsnNode realPrevious(AbstractInsnNode insn) {
        AbstractInsnNode previous = insn.getPrevious();
        while (previous != null && previous.getOpcode() < 0) previous = previous.getPrevious();
        return previous;
    }

    private static AbstractInsnNode realNext(AbstractInsnNode insn) {
        AbstractInsnNode next = insn.getNext();
        while (next != null && next.getOpcode() < 0) next = next.getNext();
        return next;
    }
}
