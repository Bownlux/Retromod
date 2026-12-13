/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.mixin;

import com.retromod.core.FuzzyMethodResolver;
import com.retromod.util.RetromodLog;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.commons.ClassRemapper;
import org.objectweb.asm.commons.SimpleRemapper;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.IincInsnNode;
import org.objectweb.asm.tree.InnerClassNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.LocalVariableNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;
import org.objectweb.asm.tree.VarInsnNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;

/** Moves an old mixin's redirect of the client's command check onto 26.4's suggestion box, which now makes that check. */
public final class MixinCommandCheckRetarget {

    private static final Logger LOGGER = LoggerFactory.getLogger("retromod-mixin");

    static final String LISTENER = "net/minecraft/client/multiplayer/ClientPacketListener";
    static final String OLD_RESULT = LISTENER + "$CommandCheckResult";
    static final String BOX = "net/minecraft/commands/SuggestionBox";
    static final String NEW_RESULT = BOX + "$CommandCheckResult";
    static final String CONTEXT = "net/minecraft/commands/suggestions/SuggestionContext";
    static final String CLIENT_CONTEXT = "net/minecraft/client/multiplayer/ClientSuggestionContext";
    static final String OLD_CHECK = "(Ljava/lang/String;)L" + OLD_RESULT + ";";
    static final String CHECK = "(Ljava/lang/String;)L" + NEW_RESULT + ";";
    static final String BOX_CHECK = "(Ljava/lang/String;L" + CONTEXT + ";L" + CONTEXT + ";)L" + NEW_RESULT + ";";
    static final String OLD_POINT = "L" + LISTENER + ";verifyCommand" + OLD_CHECK;
    static final String NEW_POINT = "L" + BOX + ";verifyCommand" + BOX_CHECK;
    static final String GET_BOX = "()L" + BOX + ";";
    // 26.4 checks a command with the listener's two suggestion contexts: the full one and the one without restricted commands.
    static final String[] PROVIDERS = {"suggestionsProvider", "restrictedSuggestionsProvider"};

    private static final String REDIRECT = "Lorg/spongepowered/asm/mixin/injection/Redirect;";
    private static final String SHADOW = "Lorg/spongepowered/asm/mixin/Shadow;";
    private static final String UNIQUE = "Lorg/spongepowered/asm/mixin/Unique;";
    private static final String FINAL = "Lorg/spongepowered/asm/mixin/Final;";

    private MixinCommandCheckRetarget() {}

    /** The mixin moved onto the suggestion box, or the input unchanged when the host still checks commands on the listener. */
    public static byte[] apply(byte[] classBytes, FuzzyMethodResolver host) {
        if (classBytes == null || host == null || !host.isIndexed() || !hostMovedCheck(host)) return classBytes;
        ClassNode outline = new ClassNode();
        try {
            new ClassReader(classBytes).accept(outline, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        } catch (RuntimeException unreadable) {
            return classBytes;
        }
        if ((outline.access & Opcodes.ACC_INTERFACE) != 0 || !List.of(LISTENER).equals(MixinMaterialRuleRepair.targets(outline))
                || !namesOldResult(outline)) {
            return classBytes;
        }
        // The result enum kept its four constants and moved to the box; every use in the mixin follows it.
        ClassNode mixin = new ClassNode();
        new ClassReader(classBytes).accept(new ClassRemapper(mixin, new SimpleRemapper(OLD_RESULT, NEW_RESULT)), ClassReader.SKIP_FRAMES);
        if (!retarget(mixin)) return classBytes;
        // Frames are rebuilt, since the redirect handler gained two arguments. Mixin never loads the mixin class itself.
        ClassWriter writer = new com.retromod.util.SafeClassWriter(ClassWriter.COMPUTE_FRAMES);
        mixin.accept(writer);
        LOGGER.debug(RetromodLog.DETAIL, "Moved {}'s command check onto 26.4's SuggestionBox", mixin.name);
        return writer.toByteArray();
    }

    /** Whether the host checks commands on the suggestion box with the listener's contexts and not on the listener. */
    static boolean hostMovedCheck(FuzzyMethodResolver host) {
        if (host.hasMethodName(LISTENER, "verifyCommand") || !host.hasMethod(BOX, "verifyCommand", BOX_CHECK)
                || !host.hasClass(NEW_RESULT) || !host.hasMethod(LISTENER, "commandSuggestions", GET_BOX)) {
            return false;
        }
        for (String provider : PROVIDERS) {
            if (!host.hasField(LISTENER, provider, "L" + CLIENT_CONTEXT + ";")) return false;
        }
        return true;
    }

    private static boolean namesOldResult(ClassNode outline) {
        for (MethodNode method : outline.methods) {
            if (method.desc.contains(OLD_RESULT)) return true;
        }
        return false;
    }

    /** Rebuilds the check shadow and moves each redirect of it, or nothing when a member is of a shape this repair does not read. */
    static boolean retarget(ClassNode mixin) {
        MethodNode shadow = null;
        List<MethodNode> handlers = new ArrayList<>();
        for (MethodNode method : mixin.methods) {
            AnnotationNode redirect = MixinMaterialRuleRepair.annotation(method, REDIRECT);
            if (redirect != null && redirectsOldCheck(redirect)) {
                if (!movableHandler(method)) return false;
                handlers.add(method);
            } else if (MixinMaterialRuleRepair.annotation(method, SHADOW) != null && method.name.equals("verifyCommand")
                    && method.desc.equals(CHECK)) {
                shadow = method;
            }
        }
        if (handlers.isEmpty() && shadow == null) return false;
        if (shadow != null) rebuildCheck(mixin, shadow);
        for (MethodNode handler : handlers) moveHandler(handler);
        // The remapper renamed the nested class entry but kept its old outer class; it now names the box.
        for (InnerClassNode inner : mixin.innerClasses) {
            if (inner.name.equals(NEW_RESULT)) inner.outerName = BOX;
        }
        return true;
    }

    private static boolean redirectsOldCheck(AnnotationNode redirect) {
        AnnotationNode point = point(redirect);
        return point != null && OLD_POINT.equals(value(point, "target")) && "INVOKE".equals(value(point, "value"));
    }

    // A mixin jar may store a redirect's single point as one annotation or as a list of one, as ViaFabricPlus 5.1.4 does.
    private static AnnotationNode point(AnnotationNode redirect) {
        Object at = value(redirect, "at");
        if (at instanceof List<?> points) at = points.size() == 1 ? points.get(0) : null;
        return at instanceof AnnotationNode point ? point : null;
    }

    /** An instance handler that takes the receiver and the command only, and never reads the receiver. */
    private static boolean movableHandler(MethodNode handler) {
        if ((handler.access & Opcodes.ACC_STATIC) != 0 || !handler.desc.equals("(L" + LISTENER + ";Ljava/lang/String;)L" + NEW_RESULT + ";")) {
            return false;
        }
        for (AbstractInsnNode insn : handler.instructions) {
            if (insn instanceof VarInsnNode var && var.var == 1) return false;
            if (insn instanceof IincInsnNode iinc && iinc.var == 1) return false;
        }
        return true;
    }

    /** Makes the handler redirect the box's check instead of the listener's. */
    private static void moveHandler(MethodNode handler) {
        // The box takes the receiver's slot, the command keeps its own, the two contexts come after it, and the
        // handler's other locals move up by two.
        for (AbstractInsnNode insn : handler.instructions) {
            if (insn instanceof VarInsnNode var && var.var > 2) var.var += 2;
            else if (insn instanceof IincInsnNode iinc && iinc.var > 2) iinc.var += 2;
        }
        if (handler.localVariables != null) {
            for (LocalVariableNode local : handler.localVariables) {
                if (local.index > 2) local.index += 2;
                else if (local.index == 1) {
                    local.desc = "L" + BOX + ";";
                    local.signature = null;
                }
            }
        }
        handler.desc = "(L" + BOX + ";Ljava/lang/String;L" + CONTEXT + ";L" + CONTEXT + ";)L" + NEW_RESULT + ";";
        handler.signature = null;
        // The optional parameter list still names the old two parameters.
        handler.parameters = null;
        handler.maxLocals += 2;
        put(point(MixinMaterialRuleRepair.annotation(handler, REDIRECT)), "target", NEW_POINT);
    }

    /** {@code verifyCommand(command)} as a mixin-owned method: the box's check with the listener's two contexts, as 26.4 makes it. */
    private static void rebuildCheck(ClassNode mixin, MethodNode shadow) {
        for (String provider : PROVIDERS) addProviderShadow(mixin, provider);
        removeAnnotation(shadow, SHADOW);
        if (shadow.visibleAnnotations == null) shadow.visibleAnnotations = new ArrayList<>();
        shadow.visibleAnnotations.add(new AnnotationNode(UNIQUE));
        shadow.access = (shadow.access & ~(Opcodes.ACC_PUBLIC | Opcodes.ACC_PROTECTED | Opcodes.ACC_ABSTRACT)) | Opcodes.ACC_PRIVATE;
        InsnList body = new InsnList();
        body.add(new VarInsnNode(Opcodes.ALOAD, 0));
        body.add(new TypeInsnNode(Opcodes.CHECKCAST, LISTENER));
        body.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, LISTENER, "commandSuggestions", GET_BOX, false));
        body.add(new VarInsnNode(Opcodes.ALOAD, 1));
        for (String provider : PROVIDERS) {
            body.add(new VarInsnNode(Opcodes.ALOAD, 0));
            body.add(new FieldInsnNode(Opcodes.GETFIELD, mixin.name, provider, "L" + CLIENT_CONTEXT + ";"));
        }
        body.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, BOX, "verifyCommand", BOX_CHECK, false));
        body.add(new InsnNode(Opcodes.ARETURN));
        shadow.instructions = body;
        shadow.tryCatchBlocks = new ArrayList<>();
        shadow.localVariables = null;
        shadow.maxStack = 4;
        shadow.maxLocals = 2;
    }

    // Mixin reads a final field of the target only through a shadow marked final.
    private static void addProviderShadow(ClassNode mixin, String name) {
        String desc = "L" + CLIENT_CONTEXT + ";";
        for (FieldNode field : mixin.fields) {
            if (field.name.equals(name) && field.desc.equals(desc)) return;
        }
        FieldNode field = new FieldNode(Opcodes.ACC_PRIVATE, name, desc, null, null);
        field.visibleAnnotations = new ArrayList<>(List.of(new AnnotationNode(SHADOW), new AnnotationNode(FINAL)));
        mixin.fields.add(field);
    }

    private static Object value(AnnotationNode annotation, String key) {
        if (annotation == null || annotation.values == null) return null;
        for (int i = 0; i + 1 < annotation.values.size(); i += 2) {
            if (key.equals(annotation.values.get(i))) return annotation.values.get(i + 1);
        }
        return null;
    }

    private static void put(AnnotationNode annotation, String key, Object value) {
        for (int i = 0; i + 1 < annotation.values.size(); i += 2) {
            if (key.equals(annotation.values.get(i))) {
                annotation.values.set(i + 1, value);
                return;
            }
        }
        annotation.values.add(key);
        annotation.values.add(value);
    }

    private static void removeAnnotation(MethodNode method, String desc) {
        if (method.visibleAnnotations != null) method.visibleAnnotations.removeIf(annotation -> desc.equals(annotation.desc));
        if (method.invisibleAnnotations != null) method.invisibleAnnotations.removeIf(annotation -> desc.equals(annotation.desc));
    }
}
