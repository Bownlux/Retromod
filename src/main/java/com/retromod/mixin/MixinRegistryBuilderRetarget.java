/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.mixin;

import com.retromod.core.FuzzyMethodResolver;
import com.retromod.util.RetromodLog;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.commons.ClassRemapper;
import org.objectweb.asm.commons.SimpleRemapper;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.IincInsnNode;
import org.objectweb.asm.tree.InnerClassNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.LocalVariableAnnotationNode;
import org.objectweb.asm.tree.LocalVariableNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;
import org.objectweb.asm.tree.VarInsnNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/** Moves an old mixin on the built-in registry helpers onto 26.4's registry builder, which owns them as instance methods. */
public final class MixinRegistryBuilderRetarget {

    private static final Logger LOGGER = LoggerFactory.getLogger("retromod-mixin");

    static final String REGISTRIES = "net/minecraft/core/registries/BuiltInRegistries";
    static final String BUILDER = "net/minecraft/core/registries/BuiltinRegistryBuilder";
    static final String OLD_BOOTSTRAP = REGISTRIES + "$RegistryBootstrap";
    static final String NEW_BOOTSTRAP = BUILDER + "$RegistryBootstrap";
    private static final String REGISTRY = "net/minecraft/core/Registry";
    private static final String WRITABLE = "net/minecraft/core/WritableRegistry";
    private static final String MAPPED = "net/minecraft/core/MappedRegistry";
    private static final String KEY = "Lnet/minecraft/resources/ResourceKey;";
    private static final String LIFECYCLE = "Lcom/mojang/serialization/Lifecycle;";
    static final String OLD_RUN = "(L" + REGISTRY + ";)Ljava/lang/Object;";
    static final String NEW_RUN = "(L" + WRITABLE + ";)V";
    static final String REGISTER_SIMPLE = "(" + KEY + "L" + NEW_BOOTSTRAP + ";)L" + REGISTRY + ";";
    static final String INTERNAL_REGISTER = "(" + KEY + "L" + WRITABLE + ";L" + NEW_BOOTSTRAP + ";)L" + WRITABLE + ";";
    // TerraBlender 1.20.1 shadows the overload with a lifecycle, which 1.21 removed; it is rebuilt on the builder.
    static final String LIFECYCLE_REGISTER_SIMPLE = "(" + KEY + LIFECYCLE + "L" + NEW_BOOTSTRAP + ";)L" + REGISTRY + ";";

    private static final String MIXIN = "Lorg/spongepowered/asm/mixin/Mixin;";
    private static final String INJECT = "Lorg/spongepowered/asm/mixin/injection/Inject;";
    private static final String SHADOW = "Lorg/spongepowered/asm/mixin/Shadow;";
    private static final String UNIQUE = "Lorg/spongepowered/asm/mixin/Unique;";
    private static final String CALLBACK = "org/spongepowered/asm/mixin/injection/callback/CallbackInfo";
    private static final String RETURNABLE = CALLBACK + "Returnable";
    private static final Set<String> HANDLED = Set.of(MIXIN, INJECT, SHADOW, UNIQUE,
            "Lorg/spongepowered/asm/mixin/injection/At;");
    private static final String METAFACTORY_OWNER = "java/lang/invoke/LambdaMetafactory";

    private MixinRegistryBuilderRetarget() {}

    /** The mixin moved onto the registry builder, or the input unchanged when the host still has the old helpers. */
    public static byte[] apply(byte[] classBytes, FuzzyMethodResolver host, Map<String, String> classRedirects,
            Function<String, byte[]> jarClasses) {
        return apply(classBytes, host, classRedirects, jarClasses, com.retromod.core.RequiredLibraries.NONE);
    }

    /** As above, where the link check may also read the classes of the library mods the jar declares as required. */
    public static byte[] apply(byte[] classBytes, FuzzyMethodResolver host, Map<String, String> classRedirects,
            Function<String, byte[]> jarClasses, com.retromod.core.RequiredLibraries libraries) {
        if (classBytes == null || host == null || !host.isIndexed() || !hostMovedRegistration(host)) return classBytes;
        ClassNode outline = new ClassNode();
        try {
            new ClassReader(classBytes).accept(outline, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        } catch (RuntimeException unreadable) {
            return classBytes;
        }
        if ((outline.access & Opcodes.ACC_INTERFACE) != 0 || !List.of(REGISTRIES).equals(MixinMaterialRuleRepair.targets(outline))) {
            return classBytes;
        }
        // The old bootstrap type becomes the builder's everywhere in the mixin; its single method changes shape below.
        ClassNode mixin = new ClassNode();
        new ClassReader(classBytes).accept(new ClassRemapper(mixin, new SimpleRemapper(OLD_BOOTSTRAP, NEW_BOOTSTRAP)),
                ClassReader.SKIP_FRAMES);
        if (!retarget(mixin, host)) return classBytes;
        // The moved mixin runs in Bootstrap, before any mod loads, so a call or class that cannot link ends the game there.
        // Mixin rejected the unmoved one and the game ran without it, as it still does when the moved code, or a mod class
        // it loads, uses something this host lacks, such as an inner class that still implements the old bootstrap.
        String missing = new MixinLinkCheck(host, classRedirects, jarClasses, libraries).firstMissing(mixin, null);
        if (missing != null) {
            LOGGER.debug(RetromodLog.DETAIL, "Left {} on BuiltInRegistries: its moved code needs {}, which this host lacks",
                    mixin.name, missing);
            return classBytes;
        }
        // Frames are rebuilt, since handlers gained a this slot. Mixin never loads the mixin class itself.
        ClassWriter writer = new com.retromod.util.SafeClassWriter(ClassWriter.COMPUTE_FRAMES);
        mixin.accept(writer);
        LOGGER.debug(RetromodLog.DETAIL, "Moved {} from BuiltInRegistries onto 26.4's BuiltinRegistryBuilder", mixin.name);
        return writer.toByteArray();
    }

    /** Whether the host builds its registries through the builder and no longer has the static helpers. */
    static boolean hostMovedRegistration(FuzzyMethodResolver host) {
        String oldDesc = REGISTER_SIMPLE.replace(NEW_BOOTSTRAP, OLD_BOOTSTRAP);
        return host.hasClass(BUILDER) && !host.hasMethod(REGISTRIES, "registerSimple", oldDesc)
                && instanceMethod(host, "registerSimple", REGISTER_SIMPLE) != null
                && instanceMethod(host, "internalRegister", INTERNAL_REGISTER) != null;
    }

    /** Moves every handler and shadow, or nothing when one member is of a kind this repair does not read. */
    static boolean retarget(ClassNode mixin, FuzzyMethodResolver host) {
        for (FieldNode field : mixin.fields) {
            // The registries' static fields went to the builder's instance, which a field shadow cannot follow.
            if (hasMixinAnnotation(field.visibleAnnotations) || hasMixinAnnotation(field.invisibleAnnotations)) return false;
        }
        Map<MethodNode, String> handlers = new HashMap<>();
        List<MethodNode> shadows = new ArrayList<>();
        MethodNode lifecycleShadow = null;
        for (MethodNode method : mixin.methods) {
            if (!onlyHandledAnnotations(method)) return false;
            AnnotationNode inject = MixinMaterialRuleRepair.annotation(method, INJECT);
            if (inject != null) {
                String member = movedHandlerTarget(method, inject, host);
                if (member == null) return false;
                handlers.put(method, member);
            } else if (MixinMaterialRuleRepair.annotation(method, SHADOW) != null) {
                if ((method.access & Opcodes.ACC_STATIC) == 0) return false;
                if (method.name.equals("registerSimple") && method.desc.equals(LIFECYCLE_REGISTER_SIMPLE)) {
                    lifecycleShadow = method;
                } else if (instanceMethod(host, method.name, method.desc) != null) {
                    shadows.add(method);
                } else {
                    return false;
                }
            }
        }
        if (handlers.isEmpty()) return false;
        // Only the moved handlers gain a this, so only they may call a moved shadow.
        List<MethodNode> moved = new ArrayList<>(shadows);
        if (lifecycleShadow != null) moved.add(lifecycleShadow);
        for (MethodNode method : mixin.methods) {
            if (handlers.containsKey(method)) continue;
            if (callsAny(mixin, method, moved) || callsAny(mixin, method, handlers.keySet())) return false;
        }
        for (MethodNode handler : handlers.keySet()) {
            if (callsAny(mixin, handler, handlers.keySet())) return false;
        }

        retargetMixin(mixin);
        retargetInnerClass(mixin);
        if (lifecycleShadow != null) {
            MethodNode internal = findMethod(mixin, "internalRegister", INTERNAL_REGISTER);
            if (internal == null) {
                internal = internalRegisterShadow();
                mixin.methods.add(internal);
            } else if (!shadows.contains(internal)) {
                return false;
            }
            if (!shadows.contains(internal)) shadows.add(internal);
            rebuildLifecycleOverload(mixin, lifecycleShadow);
        }
        for (MethodNode shadow : shadows) becomeInstance(shadow);
        for (Map.Entry<MethodNode, String> entry : handlers.entrySet()) {
            MethodNode handler = entry.getKey();
            becomeInstance(handler);
            putSelector(MixinMaterialRuleRepair.annotation(handler, INJECT), entry.getValue());
            callMovedMembersOnThis(mixin, handler, moved);
        }
        for (MethodNode method : mixin.methods) reshapeBootstrapCalls(method);
        return true;
    }

    /** The selector the handler gets on the builder, or null when the handler is not one this repair can move. */
    private static String movedHandlerTarget(MethodNode handler, AnnotationNode inject, FuzzyMethodResolver host) {
        if ((handler.access & Opcodes.ACC_STATIC) == 0 || value(inject, "locals") != null || value(inject, "slice") != null) {
            return null;
        }
        List<String> selectors = MixinMaterialRuleRepair.selectors(inject);
        if (selectors == null || selectors.size() != 1 || !pointsStayInHandler(inject)) return null;
        String selector = selectors.get(0).replace(OLD_BOOTSTRAP, NEW_BOOTSTRAP);
        if (selector.startsWith("L" + REGISTRIES + ";")) selector = selector.substring(REGISTRIES.length() + 2);
        int paren = selector.indexOf('(');
        String name = paren < 0 ? selector : selector.substring(0, paren);
        if (name.isEmpty() || name.contains("*") || name.contains("/") || name.startsWith("<")) return null;
        FuzzyMethodResolver.MethodInfo target = paren < 0 ? soleInstanceMethod(host, name)
                : instanceMethod(host, name, selector.substring(paren));
        if (target == null || host.hasMethodName(REGISTRIES, name)) return null;
        return handlerFits(handler, target.descriptor()) ? name + target.descriptor() : null;
    }

    /** A handler that takes the target's arguments and its callback, or the callback alone, as Mixin requires. */
    private static boolean handlerFits(MethodNode handler, String targetDesc) {
        Type[] args = Type.getArgumentTypes(handler.desc);
        Type[] targetArgs = Type.getArgumentTypes(targetDesc);
        String callback = Type.getReturnType(targetDesc).getSort() == Type.VOID ? CALLBACK : RETURNABLE;
        if (Type.getReturnType(handler.desc).getSort() != Type.VOID || args.length == 0
                || !args[args.length - 1].getInternalName().equals(callback)) {
            return false;
        }
        if (args.length == 1) return true;
        if (args.length != targetArgs.length + 1) return false;
        for (int i = 0; i < targetArgs.length; i++) {
            if (!args[i].equals(targetArgs[i])) return false;
        }
        return true;
    }

    /** Injection points that name no member of the old class, such as HEAD and RETURN, read the same on the builder. */
    private static boolean pointsStayInHandler(AnnotationNode inject) {
        Object at = value(inject, "at");
        List<?> points = at instanceof List<?> list ? list : at == null ? List.of() : List.of(at);
        if (points.isEmpty()) return false;
        for (Object point : points) {
            if (!(point instanceof AnnotationNode node)) return false;
            Object target = value(node, "target");
            if (target instanceof String reference && (reference.contains(REGISTRIES + ";") || reference.contains("$RegistryBootstrap"))) {
                return false;
            }
        }
        return true;
    }

    private static boolean onlyHandledAnnotations(MethodNode method) {
        for (List<AnnotationNode> annotations : java.util.Arrays.asList(method.visibleAnnotations, method.invisibleAnnotations)) {
            if (annotations == null) continue;
            for (AnnotationNode annotation : annotations) {
                boolean mixinAnnotation = annotation.desc.startsWith("Lorg/spongepowered/asm/mixin/")
                        || annotation.desc.startsWith("Lcom/llamalad7/mixinextras/");
                if (mixinAnnotation && !HANDLED.contains(annotation.desc)) return false;
            }
        }
        return true;
    }

    private static boolean hasMixinAnnotation(List<AnnotationNode> annotations) {
        if (annotations == null) return false;
        for (AnnotationNode annotation : annotations) {
            if (annotation.desc.startsWith("Lorg/spongepowered/asm/mixin/")) return true;
        }
        return false;
    }

    private static void retargetMixin(ClassNode mixin) {
        for (List<AnnotationNode> annotations : java.util.Arrays.asList(mixin.visibleAnnotations, mixin.invisibleAnnotations)) {
            if (annotations == null) continue;
            for (AnnotationNode annotation : annotations) {
                if (!MIXIN.equals(annotation.desc) || annotation.values == null) continue;
                for (int i = 0; i + 1 < annotation.values.size(); i += 2) {
                    if (!(annotation.values.get(i + 1) instanceof List<?> targets)) continue;
                    List<Object> moved = new ArrayList<>();
                    for (Object target : targets) {
                        if (target instanceof Type type) moved.add(Type.getObjectType(BUILDER));
                        else if (target instanceof String) moved.add(BUILDER.replace('/', '.'));
                        else moved.add(target);
                    }
                    annotation.values.set(i + 1, moved);
                }
            }
        }
    }

    // The remapper renamed the nested class entry but kept its old outer class; it now names the builder.
    private static void retargetInnerClass(ClassNode mixin) {
        for (InnerClassNode inner : mixin.innerClasses) {
            if (inner.name.equals(NEW_BOOTSTRAP)) inner.outerName = BUILDER;
        }
    }

    /** Drops static and gives the method a this slot at 0, moving every other slot up by one. */
    private static void becomeInstance(MethodNode method) {
        if ((method.access & Opcodes.ACC_STATIC) == 0) return;
        method.access &= ~Opcodes.ACC_STATIC;
        for (AbstractInsnNode insn : method.instructions) {
            if (insn instanceof VarInsnNode var) var.var++;
            else if (insn instanceof IincInsnNode iinc) iinc.var++;
        }
        if (method.localVariables != null) {
            for (LocalVariableNode local : method.localVariables) local.index++;
        }
        for (List<LocalVariableAnnotationNode> annotations : java.util.Arrays.asList(
                method.visibleLocalVariableAnnotations, method.invisibleLocalVariableAnnotations)) {
            if (annotations == null) continue;
            for (LocalVariableAnnotationNode annotation : annotations) annotation.index.replaceAll(index -> index + 1);
        }
        method.maxLocals++;
    }

    /** Turns each static call to a moved member into a call on this. */
    private static void callMovedMembersOnThis(ClassNode mixin, MethodNode handler, List<MethodNode> moved) {
        for (AbstractInsnNode insn : handler.instructions.toArray()) {
            if (!(insn instanceof MethodInsnNode call) || call.getOpcode() != Opcodes.INVOKESTATIC
                    || !call.owner.equals(mixin.name)) {
                continue;
            }
            MethodNode member = findIn(moved, call.name, call.desc);
            if (member == null) continue;
            // The arguments are already on the stack: they are stored above the handler's locals, this goes under
            // them, and they are loaded back.
            Type[] args = Type.getArgumentTypes(call.desc);
            int[] slots = new int[args.length];
            int next = handler.maxLocals;
            for (int i = 0; i < args.length; i++) {
                slots[i] = next;
                next += args[i].getSize();
            }
            InsnList spill = new InsnList();
            for (int i = args.length - 1; i >= 0; i--) spill.add(new VarInsnNode(args[i].getOpcode(Opcodes.ISTORE), slots[i]));
            spill.add(new VarInsnNode(Opcodes.ALOAD, 0));
            for (int i = 0; i < args.length; i++) spill.add(new VarInsnNode(args[i].getOpcode(Opcodes.ILOAD), slots[i]));
            handler.instructions.insertBefore(call, spill);
            call.setOpcode((member.access & Opcodes.ACC_PRIVATE) != 0 ? Opcodes.INVOKESPECIAL : Opcodes.INVOKEVIRTUAL);
            handler.maxLocals = next;
        }
    }

    /** Gives the builder's bootstrap shape to the old one's uses. */
    private static void reshapeBootstrapCalls(MethodNode method) {
        for (AbstractInsnNode insn : method.instructions.toArray()) {
            if (insn instanceof MethodInsnNode call && call.owner.equals(NEW_BOOTSTRAP) && call.name.equals("run")
                    && call.desc.equals(OLD_RUN)) {
                // The old run(Registry) returned a value 26.4's run(WritableRegistry) does not, so null takes its place.
                method.instructions.insertBefore(call, new TypeInsnNode(Opcodes.CHECKCAST, WRITABLE));
                call.desc = NEW_RUN;
                method.instructions.insert(call, new InsnNode(Opcodes.ACONST_NULL));
            } else if (insn instanceof InvokeDynamicInsnNode indy && makesBootstrap(indy)) {
                // A lambda keeps its body; the factory drops the value it returns.
                indy.bsmArgs = new Object[] {Type.getMethodType(NEW_RUN), indy.bsmArgs[1], Type.getMethodType(NEW_RUN)};
            }
        }
    }

    private static boolean makesBootstrap(InvokeDynamicInsnNode indy) {
        return indy.name.equals("run") && Type.getReturnType(indy.desc).getInternalName().equals(NEW_BOOTSTRAP)
                && indy.bsm.getOwner().equals(METAFACTORY_OWNER) && indy.bsm.getName().equals("metafactory")
                && indy.bsmArgs.length == 3 && indy.bsmArgs[1] instanceof Handle;
    }

    /** {@code return this.internalRegister(key, new MappedRegistry<>(key, lifecycle, false), bootstrap);} as a mixin-owned method. */
    private static void rebuildLifecycleOverload(ClassNode mixin, MethodNode shadow) {
        removeAnnotation(shadow, SHADOW);
        if (shadow.visibleAnnotations == null) shadow.visibleAnnotations = new ArrayList<>();
        shadow.visibleAnnotations.add(new AnnotationNode(UNIQUE));
        shadow.access = (shadow.access & ~(Opcodes.ACC_PUBLIC | Opcodes.ACC_PROTECTED | Opcodes.ACC_STATIC | Opcodes.ACC_ABSTRACT))
                | Opcodes.ACC_PRIVATE;
        InsnList body = new InsnList();
        body.add(new VarInsnNode(Opcodes.ALOAD, 0));
        body.add(new VarInsnNode(Opcodes.ALOAD, 1));
        body.add(new TypeInsnNode(Opcodes.NEW, MAPPED));
        body.add(new InsnNode(Opcodes.DUP));
        body.add(new VarInsnNode(Opcodes.ALOAD, 1));
        body.add(new VarInsnNode(Opcodes.ALOAD, 2));
        body.add(new InsnNode(Opcodes.ICONST_0));
        body.add(new MethodInsnNode(Opcodes.INVOKESPECIAL, MAPPED, "<init>", "(" + KEY + LIFECYCLE + "Z)V", false));
        body.add(new VarInsnNode(Opcodes.ALOAD, 3));
        body.add(new MethodInsnNode(Opcodes.INVOKESPECIAL, mixin.name, "internalRegister", INTERNAL_REGISTER, false));
        body.add(new InsnNode(Opcodes.ARETURN));
        shadow.instructions = body;
        shadow.tryCatchBlocks = new ArrayList<>();
        shadow.localVariables = null;
        shadow.maxStack = 7;
        shadow.maxLocals = 4;
    }

    // A static shadow cannot be abstract, so it gets a body Mixin discards; it becomes an instance shadow with the rest.
    private static MethodNode internalRegisterShadow() {
        MethodNode internal = new MethodNode(Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC, "internalRegister", INTERNAL_REGISTER, null, null);
        internal.visibleAnnotations = new ArrayList<>(List.of(new AnnotationNode(SHADOW)));
        internal.instructions.add(new InsnNode(Opcodes.ACONST_NULL));
        internal.instructions.add(new InsnNode(Opcodes.ARETURN));
        internal.maxStack = 1;
        internal.maxLocals = 3;
        return internal;
    }

    private static FuzzyMethodResolver.MethodInfo instanceMethod(FuzzyMethodResolver host, String name, String desc) {
        for (FuzzyMethodResolver.MethodInfo method : host.getDeclaredMethods(BUILDER)) {
            if (method.name().equals(name) && method.descriptor().equals(desc) && (method.access() & Opcodes.ACC_STATIC) == 0) {
                return method;
            }
        }
        return null;
    }

    private static FuzzyMethodResolver.MethodInfo soleInstanceMethod(FuzzyMethodResolver host, String name) {
        FuzzyMethodResolver.MethodInfo found = null;
        for (FuzzyMethodResolver.MethodInfo method : host.getDeclaredMethods(BUILDER)) {
            if (!method.name().equals(name)) continue;
            if (found != null || (method.access() & Opcodes.ACC_STATIC) != 0) return null;
            found = method;
        }
        return found;
    }

    private static boolean callsAny(ClassNode mixin, MethodNode caller, Iterable<MethodNode> members) {
        for (AbstractInsnNode insn : caller.instructions) {
            if (insn instanceof MethodInsnNode call && call.owner.equals(mixin.name)) {
                for (MethodNode member : members) {
                    if (member.name.equals(call.name) && member.desc.equals(call.desc)) return true;
                }
            }
            if (insn instanceof InvokeDynamicInsnNode indy) {
                for (Object argument : indy.bsmArgs) {
                    if (!(argument instanceof Handle handle) || !handle.getOwner().equals(mixin.name)) continue;
                    for (MethodNode member : members) {
                        if (member.name.equals(handle.getName()) && member.desc.equals(handle.getDesc())) return true;
                    }
                }
            }
        }
        return false;
    }

    private static MethodNode findIn(List<MethodNode> methods, String name, String desc) {
        for (MethodNode method : methods) {
            if (method.name.equals(name) && method.desc.equals(desc)) return method;
        }
        return null;
    }

    private static MethodNode findMethod(ClassNode mixin, String name, String desc) {
        return findIn(mixin.methods, name, desc);
    }

    private static Object value(AnnotationNode annotation, String key) {
        if (annotation.values == null) return null;
        for (int i = 0; i + 1 < annotation.values.size(); i += 2) {
            if (key.equals(annotation.values.get(i))) return annotation.values.get(i + 1);
        }
        return null;
    }

    private static void putSelector(AnnotationNode inject, String selector) {
        for (int i = 0; i + 1 < inject.values.size(); i += 2) {
            if ("method".equals(inject.values.get(i))) inject.values.set(i + 1, new ArrayList<>(List.of(selector)));
        }
    }

    private static void removeAnnotation(MethodNode method, String desc) {
        if (method.visibleAnnotations != null) method.visibleAnnotations.removeIf(annotation -> desc.equals(annotation.desc));
        if (method.invisibleAnnotations != null) method.invisibleAnnotations.removeIf(annotation -> desc.equals(annotation.desc));
    }
}
