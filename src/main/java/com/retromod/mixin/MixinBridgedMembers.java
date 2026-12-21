/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.mixin;

import com.retromod.core.FuzzyMethodResolver;
import com.retromod.core.RetromodTransformer;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.InnerClassNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;
import org.objectweb.asm.tree.VarInsnNode;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Sends a mixin's shadow, accessor or invoker of a removed game member through the bridge the mod's own calls already use. */
public final class MixinBridgedMembers {

    private static final String MIXIN_DESC = "Lorg/spongepowered/asm/mixin/Mixin;";
    private static final String SHADOW_DESC = "Lorg/spongepowered/asm/mixin/Shadow;";
    private static final String OBJECT = "java/lang/Object";

    private MixinBridgedMembers() {}

    /** The bridges Retromod registered for removed members, as the transformer applies them to the current mod. */
    public interface Bridges {
        RetromodTransformer.FieldStaticBridge instanceField(String owner, String name, String desc);

        RetromodTransformer.FieldStaticBridge staticField(String owner, String name);

        RetromodTransformer.MethodTarget method(String owner, String name, String desc);
    }

    /** The transformer's bridges that a step registered for mixins too, which only the 26.3 to 26.4 step does. */
    public static Bridges of(RetromodTransformer transformer) {
        return new Bridges() {
            @Override
            public RetromodTransformer.FieldStaticBridge instanceField(String owner, String name, String desc) {
                return forMixins(transformer, transformer.instanceFieldBridgeFor(owner, name, desc));
            }

            @Override
            public RetromodTransformer.FieldStaticBridge staticField(String owner, String name) {
                return forMixins(transformer, transformer.staticFieldBridgeFor(owner, name));
            }

            @Override
            public RetromodTransformer.MethodTarget method(String owner, String name, String desc) {
                return forMixins(transformer, transformer.getMethodRedirects().get(new RetromodTransformer.MethodKey(owner, name, desc)));
            }
        };
    }

    // An older step's bridge was written for mod code only; a woken mixin can run it too early, as in a constructor hook.
    private static <T> T forMixins(RetromodTransformer transformer, T bridge) {
        return transformer.bridgesMixins(bridge) ? bridge : null;
    }

    /** Sends each {@code @Shadow} field its one game target lacks through the bridge Retromod registered for it; true when the mixin changed. */
    public static boolean bridgeShadowFields(ClassNode mixin, FuzzyMethodResolver host, Bridges bridges) {
        return bridgeShadowFields(mixin, host, bridges, null);
    }

    /** As above; when {@code links} finds something the mixin's code would fail to load, nothing changes. */
    static boolean bridgeShadowFields(ClassNode mixin, FuzzyMethodResolver host, Bridges bridges, MixinLinkCheck links) {
        if (host == null || !host.isIndexed() || bridges == null || (mixin.access & Opcodes.ACC_INTERFACE) != 0) return false;
        String target = soleGameTarget(mixin, host);
        // Mixin copies nested classes into the target with their own field accesses, which this pass does not see.
        if (target == null || hasNestedClasses(mixin)) return false;
        // The bridged shadow lets the whole mixin apply, so its code must link on the host or it stays as Mixin would leave it.
        if (links != null && links.firstMissing(mixin, null) != null) return false;
        boolean changed = false;
        for (FieldNode field : new ArrayList<>(mixin.fields)) {
            AnnotationNode shadow = shadow(field);
            if (shadow == null || Boolean.FALSE.equals(value(shadow, "remap"))) continue;
            String name = stripPrefix(field.name, shadow);
            if (host.hasField(target, name, field.desc)) continue;
            boolean isStatic = (field.access & Opcodes.ACC_STATIC) != 0;
            RetromodTransformer.FieldStaticBridge bridge = isStatic
                    ? bridges.staticField(target, name) : bridges.instanceField(target, name, field.desc);
            if (bridge == null || !fits(bridge, target, field.desc, isStatic, host) || (writes(mixin, field) && bridge.setterName() == null)) {
                continue;
            }
            rewriteAccesses(mixin, field, bridge, isStatic);
            mixin.fields.remove(field);
            changed = true;
        }
        return changed;
    }

    /** A body for an accessor or invoker of {@code target.name}, which the host lacks, that calls its bridge; null when none fits. */
    static InsnList accessorBody(MethodNode method, String target, String name, boolean invoker, FuzzyMethodResolver host,
            Bridges bridges) {
        if (bridges == null || name == null) return null;
        boolean isStatic = (method.access & Opcodes.ACC_STATIC) != 0;
        Type[] args = Type.getArgumentTypes(method.desc);
        Type returns = Type.getReturnType(method.desc);
        return invoker ? invokerBody(method, target, name, isStatic, args, returns, host, bridges)
                : fieldBody(target, name, isStatic, args, returns, host, bridges);
    }

    private static InsnList fieldBody(String target, String name, boolean isStatic, Type[] args, Type returns,
            FuzzyMethodResolver host, Bridges bridges) {
        boolean getter = args.length == 0 && returns.getSort() != Type.VOID;
        String fieldDesc = getter ? returns.getDescriptor() : args.length == 1 ? args[0].getDescriptor() : null;
        if (fieldDesc == null) return null;
        RetromodTransformer.FieldStaticBridge bridge = isStatic
                ? bridges.staticField(target, name) : bridges.instanceField(target, name, fieldDesc);
        if (bridge == null || !fits(bridge, target, fieldDesc, isStatic, host) || (!getter && bridge.setterName() == null)) {
            return null;
        }
        InsnList body = new InsnList();
        String desc = getter ? bridge.getterDesc() : bridge.setterDesc();
        int slot = 0;
        // A default method's this is the interface, so it is cast to the type the bridge takes; the target implements both.
        if (!isStatic) {
            body.add(new VarInsnNode(Opcodes.ALOAD, slot++));
            body.add(new TypeInsnNode(Opcodes.CHECKCAST, Type.getArgumentTypes(desc)[0].getInternalName()));
        }
        if (!getter) body.add(new VarInsnNode(args[0].getOpcode(Opcodes.ILOAD), slot));
        body.add(new MethodInsnNode(Opcodes.INVOKESTATIC, bridge.owner(), getter ? bridge.getterName() : bridge.setterName(),
                desc, false));
        if (getter) castResult(body, Type.getReturnType(desc), returns);
        body.add(new InsnNode(returns.getOpcode(Opcodes.IRETURN)));
        return body;
    }

    private static InsnList invokerBody(MethodNode method, String target, String name, boolean isStatic, Type[] args,
            Type returns, FuzzyMethodResolver host, Bridges bridges) {
        RetromodTransformer.MethodTarget adapter = bridges.method(target, name, method.desc);
        if (adapter == null || !adapter.owner().startsWith("com/retromod/")) return null;
        Type[] adapterArgs = Type.getArgumentTypes(adapter.desc());
        int offset = isStatic ? 0 : 1;
        // The adapter takes the receiver first for an instance member, then the same arguments, and gives the same result.
        if (adapterArgs.length != args.length + offset || !Type.getReturnType(adapter.desc()).equals(returns)) return null;
        if (!isStatic && (adapterArgs[0].getSort() != Type.OBJECT || !isSubtype(target, adapterArgs[0].getInternalName(), host))) {
            return null;
        }
        for (int i = 0; i < args.length; i++) {
            if (!adapterArgs[i + offset].equals(args[i]) && !(adapterArgs[i + offset].getInternalName().equals(OBJECT)
                    && args[i].getSort() >= Type.ARRAY)) {
                return null;
            }
        }
        InsnList body = new InsnList();
        int slot = 0;
        if (!isStatic) {
            body.add(new VarInsnNode(Opcodes.ALOAD, slot++));
            body.add(new TypeInsnNode(Opcodes.CHECKCAST, adapterArgs[0].getInternalName()));
        }
        for (Type argument : args) {
            body.add(new VarInsnNode(argument.getOpcode(Opcodes.ILOAD), slot));
            slot += argument.getSize();
        }
        body.add(new MethodInsnNode(Opcodes.INVOKESTATIC, adapter.owner(), adapter.name(), adapter.desc(), false));
        body.add(new InsnNode(returns.getOpcode(Opcodes.IRETURN)));
        return body;
    }

    /** Whether the bridge takes the target (or a supertype) and the field's own type, so no value needs converting. */
    private static boolean fits(RetromodTransformer.FieldStaticBridge bridge, String target, String fieldDesc, boolean isStatic,
            FuzzyMethodResolver host) {
        Type field = Type.getType(fieldDesc);
        Type[] getterArgs = Type.getArgumentTypes(bridge.getterDesc());
        if (getterArgs.length != (isStatic ? 0 : 1)) return false;
        if (!isStatic && !takesTarget(getterArgs[0], target, host)) return false;
        Type got = Type.getReturnType(bridge.getterDesc());
        // A wider object result is cast back, as the transformer does for mod code; a primitive must match.
        if (!got.equals(field) && (field.getSort() < Type.ARRAY || got.getSort() < Type.ARRAY)) return false;
        if (bridge.setterName() == null) return true;
        Type[] setterArgs = Type.getArgumentTypes(bridge.setterDesc());
        if (setterArgs.length != (isStatic ? 1 : 2) || (!isStatic && !takesTarget(setterArgs[0], target, host))) return false;
        Type value = setterArgs[setterArgs.length - 1];
        return value.equals(field) || (field.getSort() >= Type.ARRAY && value.getInternalName().equals(OBJECT));
    }

    private static boolean takesTarget(Type parameter, String target, FuzzyMethodResolver host) {
        return parameter.getSort() == Type.OBJECT && isSubtype(target, parameter.getInternalName(), host);
    }

    /** Rewrites the mixin's own reads and writes of the shadow into bridge calls; the stack keeps its shape. */
    private static void rewriteAccesses(ClassNode mixin, FieldNode field, RetromodTransformer.FieldStaticBridge bridge,
            boolean isStatic) {
        Type fieldType = Type.getType(field.desc);
        for (MethodNode method : mixin.methods) {
            for (AbstractInsnNode insn : method.instructions.toArray()) {
                if (!(insn instanceof FieldInsnNode access) || !access.owner.equals(mixin.name)
                        || !access.name.equals(field.name) || !access.desc.equals(field.desc)) {
                    continue;
                }
                boolean read = access.getOpcode() == Opcodes.GETFIELD || access.getOpcode() == Opcodes.GETSTATIC;
                InsnList call = new InsnList();
                if (read) {
                    call.add(new MethodInsnNode(Opcodes.INVOKESTATIC, bridge.owner(), bridge.getterName(), bridge.getterDesc(), false));
                    castResult(call, Type.getReturnType(bridge.getterDesc()), fieldType);
                } else {
                    call.add(new MethodInsnNode(Opcodes.INVOKESTATIC, bridge.owner(), bridge.setterName(), bridge.setterDesc(), false));
                }
                method.instructions.insert(access, call);
                method.instructions.remove(access);
            }
        }
    }

    private static void castResult(InsnList body, Type got, Type wanted) {
        if (!got.equals(wanted) && wanted.getSort() >= Type.ARRAY) body.add(new TypeInsnNode(Opcodes.CHECKCAST, wanted.getInternalName()));
    }

    private static boolean writes(ClassNode mixin, FieldNode field) {
        for (MethodNode method : mixin.methods) {
            for (AbstractInsnNode insn : method.instructions) {
                if (insn instanceof FieldInsnNode access && access.owner.equals(mixin.name) && access.name.equals(field.name)
                        && (access.getOpcode() == Opcodes.PUTFIELD || access.getOpcode() == Opcodes.PUTSTATIC)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Whether {@code type} is {@code ancestor} or extends or implements it, as far as the host index shows. */
    static boolean isSubtype(String type, String ancestor, FuzzyMethodResolver host) {
        if (ancestor.equals(OBJECT)) return true;
        ArrayDeque<String> pending = new ArrayDeque<>(List.of(type));
        Set<String> seen = new HashSet<>();
        while (!pending.isEmpty()) {
            String current = pending.poll();
            if (current.equals(ancestor)) return true;
            if (!seen.add(current) || seen.size() > 64) continue;
            pending.addAll(host.directSupertypes(current));
        }
        return false;
    }

    /** The mixin's one target, when it is a game class the host index has. */
    private static String soleGameTarget(ClassNode mixin, FuzzyMethodResolver host) {
        List<String> targets = new ArrayList<>();
        for (List<AnnotationNode> list : List.of(nonNull(mixin.visibleAnnotations), nonNull(mixin.invisibleAnnotations))) {
            for (AnnotationNode annotation : list) {
                if (!MIXIN_DESC.equals(annotation.desc)) continue;
                if (value(annotation, "value") instanceof List<?> types) {
                    for (Object type : types) if (type instanceof Type t) targets.add(t.getInternalName());
                }
                if (value(annotation, "targets") instanceof List<?> names) {
                    for (Object text : names) targets.add(String.valueOf(text).replace('.', '/'));
                }
            }
        }
        if (targets.size() != 1) return null;
        String target = targets.get(0);
        boolean game = target.startsWith("net/minecraft/") || target.startsWith("com/mojang/");
        return game && host.hasClass(target) ? target : null;
    }

    private static boolean hasNestedClasses(ClassNode mixin) {
        if (mixin.nestMembers != null && !mixin.nestMembers.isEmpty()) return true;
        for (InnerClassNode inner : mixin.innerClasses) {
            if (mixin.name.equals(inner.outerName) || inner.name.startsWith(mixin.name + "$")) return true;
        }
        return false;
    }

    private static AnnotationNode shadow(FieldNode field) {
        for (List<AnnotationNode> list : List.of(nonNull(field.visibleAnnotations), nonNull(field.invisibleAnnotations))) {
            for (AnnotationNode annotation : list) if (SHADOW_DESC.equals(annotation.desc)) return annotation;
        }
        return null;
    }

    private static String stripPrefix(String name, AnnotationNode shadow) {
        Object prefix = value(shadow, "prefix");
        String text = prefix instanceof String s ? s : "shadow$";
        return name.startsWith(text) ? name.substring(text.length()) : name;
    }

    private static Object value(AnnotationNode annotation, String key) {
        if (annotation.values == null) return null;
        for (int i = 0; i + 1 < annotation.values.size(); i += 2) {
            if (key.equals(annotation.values.get(i))) return annotation.values.get(i + 1);
        }
        return null;
    }

    private static <T> List<T> nonNull(List<T> list) {
        return list == null ? List.of() : list;
    }
}
