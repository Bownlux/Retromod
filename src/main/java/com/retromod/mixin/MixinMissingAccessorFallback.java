/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.mixin;

import com.retromod.core.FuzzyMethodResolver;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.IntInsnNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;
import org.objectweb.asm.tree.VarInsnNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

/** Gives each accessor or invoker of an interface mixin whose game member is gone a body of its own, so the rest of the mixin still applies. */
public final class MixinMissingAccessorFallback {

    private static final Logger LOGGER = LoggerFactory.getLogger("Retromod");
    private static final String MIXIN_DESC = "Lorg/spongepowered/asm/mixin/Mixin;";
    private static final String ACCESSOR_DESC = "Lorg/spongepowered/asm/mixin/gen/Accessor;";
    private static final String INVOKER_DESC = "Lorg/spongepowered/asm/mixin/gen/Invoker;";
    private static final String MUTABLE_DESC = "Lorg/spongepowered/asm/mixin/Mutable;";
    private static final String RUNTIME = "com/retromod/mixin/runtime/";
    static final String REPORT_BRIDGE = RUNTIME + "MissingAccessorBridge";
    private static final String FRUSTUM_BRIDGE = RUNTIME + "CameraFrustumBridge";
    private static final String CHUNKS_BRIDGE = RUNTIME + "ChunkMapChunksBridge";
    private static final String FRUSTUM = "Lnet/minecraft/client/renderer/culling/Frustum;";

    /** A game member that moved where an accessor cannot follow, and the bridge method {@code (Object) -> Object} that reads it there. */
    record Replacement(String target, boolean invoker, String member, String desc, String bridge, String method, String reads) {}

    static final List<Replacement> REPLACEMENTS = List.of(
            // 26.1 moved both frustums from the level renderer to the camera.
            new Replacement("net/minecraft/client/renderer/LevelRenderer", false, "capturedFrustum", FRUSTUM,
                    FRUSTUM_BRIDGE, "capturedFrustum", "the camera's captured frustum"),
            new Replacement("net/minecraft/client/renderer/LevelRenderer", false, "cullingFrustum", FRUSTUM,
                    FRUSTUM_BRIDGE, "cullingFrustum", "the camera's culling frustum"),
            // getChunks() is gone, but the map of loaded chunk holders it listed is still there.
            new Replacement("net/minecraft/server/level/ChunkMap", true, "getChunks", "()Ljava/lang/Iterable;",
                    CHUNKS_BRIDGE, "chunks", "the chunk map's loaded chunks"));

    /** Lets a missing name prove a member gone, except a name {@code addedByMixins} says the mod's own mixins add. */
    record ExactNames(Predicate<String> addedByMixins) {}

    private MixinMissingAccessorFallback() {}

    /**
     * Replaces the dead accessors in place and returns the bridge classes the new bodies call, or an empty list when
     * nothing changed. It runs after every other mixin repair, so only what they left unresolved is judged.
     */
    static List<String> apply(ClassNode mixin, FuzzyMethodResolver host) {
        return apply(mixin, host, null, null);
    }

    /** As above, reading a bridged member through its bridge; {@code exactNames} is null where only a missing type is proof. */
    static List<String> apply(ClassNode mixin, FuzzyMethodResolver host, MixinBridgedMembers.Bridges memberBridges,
            ExactNames exactNames) {
        // A default method needs class file version 52, and only an indexed host can prove a member is gone.
        if (host == null || !host.isIndexed() || (mixin.access & Opcodes.ACC_INTERFACE) == 0
                || (mixin.version & 0xFFFF) < Opcodes.V1_8) {
            return List.of();
        }
        List<String> targets = hostTargets(mixin, host);
        if (targets.isEmpty()) return List.of();
        Set<String> bridges = new LinkedHashSet<>();
        List<MethodNode> added = new ArrayList<>();
        for (MethodNode method : mixin.methods) {
            AnnotationNode accessor = annotation(method, ACCESSOR_DESC);
            AnnotationNode invoker = annotation(method, INVOKER_DESC);
            if (accessor == null && invoker == null) continue;
            String member = memberType(method, invoker != null);
            String name = targetName(method, invoker != null ? invoker : accessor, invoker != null);
            // An invoker of a method the host replaced with another shape calls the replacement through a new invoker.
            boolean visible = method.visibleAnnotations != null && method.visibleAnnotations.contains(invoker);
            MethodNode rebound = invoker == null || targets.size() != 1 || name == null ? null
                    : MixinRebuiltInvokers.rebind(mixin.name, method, visible, targets.get(0), name, host, bridges);
            if (rebound != null) {
                makeConcrete(method);
                added.add(rebound);
                LOGGER.info("Mixin invoker {}.{} calls {}.{}, which this Minecraft version replaced; it now calls the replacement.",
                        mixin.name.replace('/', '.'), method.name, targets.get(0).substring(targets.get(0).lastIndexOf('/') + 1), name);
                continue;
            }
            // A bridge registered for exactly this member proves it is gone, so it is used even where another member has its type.
            // Mixin binds only a member the target declares itself, so one a superclass now holds takes the bridge too.
            InsnList bridged = member == null || targets.size() != 1 || name == null
                    || declaresOwn(host, targets.get(0), name, member, invoker != null)
                    ? null : MixinBridgedMembers.accessorBody(method, targets.get(0), name, invoker != null, host, memberBridges);
            if (bridged != null) {
                bridges.add(useBridge(mixin, method, targets.get(0), name, bridged));
                continue;
            }
            // A mod built for an unobfuscated host has no refmap to rename the member, so a missing name is proof there.
            boolean byName = exactNames != null && name != null;
            if (member == null || targets.stream().anyMatch(target -> byName
                    ? declaresNamed(host, target, name, member, invoker != null) || isFactory(method, target)
                    : declares(host, target, method, member, invoker != null))) {
                continue;
            }
            // Mixin binds an accessor after every other mixin applied, so a member the mod's own mixin adds is there.
            if (byName && exactNames.addedByMixins().test(name)) continue;
            Replacement replacement = replacement(targets, invoker != null, name, member);
            bridges.add(replaceBody(mixin, method, targets.get(0), name, replacement));
        }
        mixin.methods.addAll(added);
        return List.copyOf(bridges);
    }

    /**
     * The descriptor Mixin matches the member by: an invoker's own descriptor, or the field type of a getter or setter.
     * Null for a shape Mixin itself would reject, and for a type an earlier pass rewrote to a Retromod stand-in.
     */
    private static String memberType(MethodNode method, boolean invoker) {
        if (method.desc.contains("Lcom/retromod/")) return null;
        if (invoker) return method.desc;
        Type[] args = Type.getArgumentTypes(method.desc);
        Type returns = Type.getReturnType(method.desc);
        if (args.length == 0 && returns.getSort() != Type.VOID) return returns.getDescriptor();
        if (args.length == 1 && returns.getSort() == Type.VOID) return args[0].getDescriptor();
        return null;
    }

    /**
     * Whether the target still declares a member Mixin could bind. Any name counts, because a refmap can point the
     * accessor at a name the class file does not show, so only a member type the target lacks entirely is proof.
     */
    private static boolean declares(FuzzyMethodResolver host, String target, MethodNode method, String member, boolean invoker) {
        if (!invoker) return host.declaresFieldOfType(target, member);
        // A static invoker returning the target type is a constructor factory.
        boolean factory = (method.access & Opcodes.ACC_STATIC) != 0
                && Type.getReturnType(method.desc).getDescriptor().equals("L" + target + ";");
        if (factory && host.hasMethod(target, "<init>", member.substring(0, member.indexOf(')') + 1) + "V")) return true;
        return host.declaresMethodOfType(target, member);
    }

    private static Replacement replacement(List<String> targets, boolean invoker, String name, String member) {
        for (Replacement replacement : REPLACEMENTS) {
            if (replacement.invoker() == invoker && replacement.member().equals(name)
                    && replacement.desc().equals(member) && targets.contains(replacement.target())) {
                return replacement;
            }
        }
        return null;
    }

    /** A static invoker returning its target is a constructor factory, which the name check does not cover. */
    private static boolean isFactory(MethodNode method, String target) {
        return (method.access & Opcodes.ACC_STATIC) != 0 && Type.getReturnType(method.desc).getDescriptor().equals("L" + target + ";");
    }

    /** Whether the target or an ancestor declares a member of the accessor's type whose name matches, ignoring case as Mixin does. */
    private static boolean declaresNamed(FuzzyMethodResolver host, String target, String name, String member, boolean invoker) {
        ArrayDeque<String> pending = new ArrayDeque<>(List.of(target));
        Set<String> seen = new HashSet<>();
        while (!pending.isEmpty()) {
            String type = pending.poll();
            if (!seen.add(type) || seen.size() > 64) continue;
            boolean found = invoker
                    ? host.getDeclaredMethods(type).stream().anyMatch(m -> m.descriptor().equals(member) && m.name().equalsIgnoreCase(name))
                    : host.getDeclaredFields(type).stream().anyMatch(f -> f.descriptor().equals(member) && f.name().equalsIgnoreCase(name));
            if (found) return true;
            pending.addAll(host.directSupertypes(type));
        }
        return false;
    }

    /** Whether the target itself declares a member of the accessor's type whose name matches, ignoring case as Mixin does. */
    private static boolean declaresOwn(FuzzyMethodResolver host, String target, String name, String member, boolean invoker) {
        return invoker
                ? host.getDeclaredMethods(target).stream().anyMatch(m -> m.descriptor().equals(member) && m.name().equalsIgnoreCase(name))
                : host.getDeclaredFields(target).stream().anyMatch(f -> f.descriptor().equals(member) && f.name().equalsIgnoreCase(name));
    }

    /** Gives the accessor the bridged body, as {@link #replaceBody} does, and returns the class that body calls. */
    private static String useBridge(ClassNode mixin, MethodNode method, String target, String name, InsnList body) {
        String bridge = null;
        for (AbstractInsnNode insn : body) {
            if (insn instanceof MethodInsnNode call) bridge = call.owner;
        }
        makeConcrete(method);
        method.instructions = body;
        // The sizes count an implicit this; the body loads the receiver and the arguments and pushes one result.
        int slots = Type.getArgumentsAndReturnSizes(method.desc) >> 2;
        method.maxLocals = slots - ((method.access & Opcodes.ACC_STATIC) != 0 ? 1 : 0);
        method.maxStack = slots + 2;
        LOGGER.info("Mixin accessor {}.{} reads {}.{}, which this Minecraft version no longer has; it now goes through {}.",
                mixin.name.replace('/', '.'), method.name, target.substring(target.lastIndexOf('/') + 1), name,
                bridge == null ? "a bridge" : bridge.substring(bridge.lastIndexOf('/') + 1));
        return bridge;
    }

    /** Turns the accessor into a public synthetic method with a body, and returns the bridge that body calls. */
    private static String replaceBody(ClassNode mixin, MethodNode method, String target, String name, Replacement replacement) {
        makeConcrete(method);
        String owner = target.substring(target.lastIndexOf('/') + 1);
        String accessor = "Mixin accessor " + mixin.name.replace('/', '.') + "." + method.name + " reads "
                + (name == null ? "a member of " + owner : owner + "." + name);
        InsnList body = new InsnList();
        String bridge;
        if (replacement != null && (method.access & Opcodes.ACC_STATIC) == 0) {
            body.add(new VarInsnNode(Opcodes.ALOAD, 0));
            body.add(new MethodInsnNode(Opcodes.INVOKESTATIC, replacement.bridge(), replacement.method(),
                    "(Ljava/lang/Object;)Ljava/lang/Object;", false));
            body.add(new TypeInsnNode(Opcodes.CHECKCAST, Type.getReturnType(method.desc).getInternalName()));
            body.add(new InsnNode(Opcodes.ARETURN));
            bridge = replacement.bridge();
            LOGGER.info("{}, which this Minecraft version no longer has; it now reads {}.", accessor, replacement.reads());
        } else {
            body.add(new LdcInsnNode(accessor));
            body.add(new MethodInsnNode(Opcodes.INVOKESTATIC, REPORT_BRIDGE, "report", "(Ljava/lang/String;)V", false));
            emptyValue(body, Type.getReturnType(method.desc));
            bridge = REPORT_BRIDGE;
            LOGGER.info("{}, which this Minecraft version no longer has; it now returns an empty value, so the part of"
                    + " the mod that uses it does nothing.", accessor);
        }
        method.instructions = body;
        method.maxStack = 4;
        method.maxLocals = Type.getArgumentsAndReturnSizes(method.desc) >> 2;
        if ((method.access & Opcodes.ACC_STATIC) != 0) method.maxLocals--;
        return bridge;
    }

    private static void makeConcrete(MethodNode method) {
        // Mixin leaves synthetic methods out when it decides whether an interface is an accessor mixin, so the
        // interface stays loadable and its other accessors still apply; the target inherits or receives this body.
        method.access = (method.access & ~Opcodes.ACC_ABSTRACT) | Opcodes.ACC_SYNTHETIC;
        stripAnnotations(method.visibleAnnotations);
        stripAnnotations(method.invisibleAnnotations);
        method.tryCatchBlocks.clear();
        if (method.localVariables != null) method.localVariables.clear();
    }

    /** Pushes the empty value of a type and returns it: zero, an empty array or collection, Optional.empty(), or null. */
    private static void emptyValue(InsnList body, Type type) {
        switch (type.getSort()) {
            case Type.VOID -> body.add(new InsnNode(Opcodes.RETURN));
            case Type.LONG -> {
                body.add(new InsnNode(Opcodes.LCONST_0));
                body.add(new InsnNode(Opcodes.LRETURN));
            }
            case Type.FLOAT -> {
                body.add(new InsnNode(Opcodes.FCONST_0));
                body.add(new InsnNode(Opcodes.FRETURN));
            }
            case Type.DOUBLE -> {
                body.add(new InsnNode(Opcodes.DCONST_0));
                body.add(new InsnNode(Opcodes.DRETURN));
            }
            case Type.ARRAY -> {
                body.add(new InsnNode(Opcodes.ICONST_0));
                Type element = Type.getType(type.getDescriptor().substring(1));
                body.add(element.getSort() >= Type.ARRAY
                        ? new TypeInsnNode(Opcodes.ANEWARRAY, element.getInternalName())
                        : new IntInsnNode(Opcodes.NEWARRAY, primitiveArrayType(element)));
                body.add(new InsnNode(Opcodes.ARETURN));
            }
            case Type.OBJECT -> {
                emptyObject(body, type.getInternalName());
                body.add(new InsnNode(Opcodes.ARETURN));
            }
            default -> {
                body.add(new InsnNode(Opcodes.ICONST_0));
                body.add(new InsnNode(Opcodes.IRETURN));
            }
        }
    }

    /** A new mutable empty collection for the JDK collection types, so a caller that adds to it does not throw. */
    private static void emptyObject(InsnList body, String type) {
        String created = switch (type) {
            case "java/lang/Iterable", "java/util/Collection", "java/util/List", "java/util/ArrayList" -> "java/util/ArrayList";
            case "java/util/Set", "java/util/HashSet" -> "java/util/HashSet";
            case "java/util/Map", "java/util/HashMap" -> "java/util/HashMap";
            default -> null;
        };
        if (created != null) {
            body.add(new TypeInsnNode(Opcodes.NEW, created));
            body.add(new InsnNode(Opcodes.DUP));
            body.add(new MethodInsnNode(Opcodes.INVOKESPECIAL, created, "<init>", "()V", false));
        } else if (type.equals("java/util/Optional")) {
            body.add(new MethodInsnNode(Opcodes.INVOKESTATIC, type, "empty", "()Ljava/util/Optional;", false));
        } else if (type.equals("java/util/stream/Stream")) {
            body.add(new MethodInsnNode(Opcodes.INVOKESTATIC, type, "empty", "()Ljava/util/stream/Stream;", true));
        } else {
            body.add(new InsnNode(Opcodes.ACONST_NULL));
        }
    }

    private static int primitiveArrayType(Type element) {
        return switch (element.getSort()) {
            case Type.BOOLEAN -> Opcodes.T_BOOLEAN;
            case Type.CHAR -> Opcodes.T_CHAR;
            case Type.BYTE -> Opcodes.T_BYTE;
            case Type.SHORT -> Opcodes.T_SHORT;
            case Type.LONG -> Opcodes.T_LONG;
            case Type.FLOAT -> Opcodes.T_FLOAT;
            case Type.DOUBLE -> Opcodes.T_DOUBLE;
            default -> Opcodes.T_INT;
        };
    }

    private static void stripAnnotations(List<AnnotationNode> annotations) {
        if (annotations == null) return;
        annotations.removeIf(a -> a.desc.equals(ACCESSOR_DESC) || a.desc.equals(INVOKER_DESC) || a.desc.equals(MUTABLE_DESC));
    }

    /**
     * The mixin's targets, when every one is a game class in the indexed host. A mod's own class, a loader class, or a
     * class another mixin may give the member is never judged, so one such target leaves the whole mixin alone.
     */
    private static List<String> hostTargets(ClassNode mixin, FuzzyMethodResolver host) {
        List<String> targets = new ArrayList<>();
        for (AnnotationNode annotation : annotations(mixin.visibleAnnotations, mixin.invisibleAnnotations)) {
            if (!MIXIN_DESC.equals(annotation.desc) || annotation.values == null) continue;
            for (int i = 0; i + 1 < annotation.values.size(); i += 2) {
                Object key = annotation.values.get(i);
                if (!("value".equals(key) || "targets".equals(key)) || !(annotation.values.get(i + 1) instanceof List<?> list)) {
                    continue;
                }
                for (Object value : list) {
                    String name = value instanceof Type type ? type.getInternalName()
                            : value instanceof String text ? text.replace('.', '/') : null;
                    if (name == null || !(name.startsWith("net/minecraft/") || name.startsWith("com/mojang/"))
                            || !host.hasClass(name)) {
                        return List.of();
                    }
                    targets.add(name);
                }
            }
        }
        return targets;
    }

    private static AnnotationNode annotation(MethodNode method, String desc) {
        // Mixin reads accessor and invoker annotations only from the visible set.
        if (method.visibleAnnotations == null) return null;
        for (AnnotationNode annotation : method.visibleAnnotations) {
            if (desc.equals(annotation.desc)) return annotation;
        }
        return null;
    }

    private static List<AnnotationNode> annotations(List<AnnotationNode> visible, List<AnnotationNode> invisible) {
        List<AnnotationNode> all = new ArrayList<>();
        if (visible != null) all.addAll(visible);
        if (invisible != null) all.addAll(invisible);
        return all;
    }

    /** The member an accessor names: its {@code value}, else the name Mixin reads from a get, set, is, call or invoke method name. */
    private static String targetName(MethodNode method, AnnotationNode annotation, boolean invoker) {
        Object value = null;
        for (int i = 0; annotation.values != null && i + 1 < annotation.values.size(); i += 2) {
            if ("value".equals(annotation.values.get(i))) value = annotation.values.get(i + 1);
        }
        if (value instanceof String text && !text.isEmpty()) {
            // A selector may carry a descriptor after the name.
            return text.split("[:(]", 2)[0];
        }
        String name = method.name.substring(method.name.lastIndexOf('$') + 1);
        for (String prefix : invoker ? new String[] {"call", "invoke"} : new String[] {"get", "set", "is"}) {
            if (name.length() > prefix.length() && name.startsWith(prefix) && Character.isUpperCase(name.charAt(prefix.length()))) {
                String rest = name.substring(prefix.length());
                // Mixin keeps a name that is all upper case, a constant such as getFOOD_EMPTY_SPRITE, as written.
                if (rest.toUpperCase(java.util.Locale.ROOT).equals(rest)) return rest;
                return Character.toLowerCase(rest.charAt(0)) + rest.substring(1);
            }
        }
        return null;
    }
}
