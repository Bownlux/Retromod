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
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.FrameNode;
import org.objectweb.asm.tree.IincInsnNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.IntInsnNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.LabelNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.LineNumberNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.MultiANewArrayInsnNode;
import org.objectweb.asm.tree.TypeInsnNode;
import org.objectweb.asm.tree.VarInsnNode;
import org.objectweb.asm.tree.analysis.Analyzer;
import org.objectweb.asm.tree.analysis.AnalyzerException;
import org.objectweb.asm.tree.analysis.Frame;
import org.objectweb.asm.tree.analysis.SourceInterpreter;
import org.objectweb.asm.tree.analysis.SourceValue;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Builds the new mixin that carries an old mixin's hooks to the class that now holds their method. */
final class MixinRelocatedHandlers {

    private static final Logger LOGGER = LoggerFactory.getLogger("retromod-mixin");

    static final String INJECT = "Lorg/spongepowered/asm/mixin/injection/Inject;";
    static final String MODIFY_RETURN = "Lcom/llamalad7/mixinextras/injector/ModifyReturnValue;";
    static final String WRAP_METHOD = "Lcom/llamalad7/mixinextras/injector/wrapmethod/WrapMethod;";
    static final String REDIRECT = "Lorg/spongepowered/asm/mixin/injection/Redirect;";
    private static final String AT = "Lorg/spongepowered/asm/mixin/injection/At;";
    private static final String MIXIN = "Lorg/spongepowered/asm/mixin/Mixin;";
    private static final String SHADOW = "Lorg/spongepowered/asm/mixin/Shadow;";
    private static final String UNIQUE = "Lorg/spongepowered/asm/mixin/Unique;";
    private static final String MIXIN_ANNOTATIONS = "Lorg/spongepowered/asm/mixin/";
    private static final String MIXINEXTRAS_ANNOTATIONS = "Lcom/llamalad7/mixinextras/";
    private static final String OPERATION = "com/llamalad7/mixinextras/injector/wrapoperation/Operation";
    private static final String CALLBACKS = "org/spongepowered/asm/mixin/injection/callback/";
    private static final String CALLBACK_INFO = CALLBACKS + "CallbackInfo";
    private static final String CALLBACK_RETURNABLE = CALLBACKS + "CallbackInfoReturnable";
    private static final String OBJECT = "java/lang/Object";

    /** The old mixin without its moved hooks, and the new mixin that carries them. */
    record Relocated(byte[] oldClass, String newName, byte[] newClass, List<String> moved) {}

    /** One hook to move: the handler, its injector annotation, and the move its selector names. */
    private record Hook(MethodNode handler, AnnotationNode injector, MixinRelocations.Move move) {}

    private MixinRelocatedHandlers() {}

    /** Splits the moved hooks of one mixin into a new mixin named {@code newName}, or answers null when none can move. */
    static Relocated relocate(byte[] bytes, MixinRelocations.Lookup lookup, FuzzyMethodResolver host, MixinLinkCheck links,
            String newName) {
        return relocate(bytes, lookup, host, links, newName, selector -> selector);
    }

    /** As above, reading each selector through the mod's refmap, as Mixin would, with {@code mapped}. */
    static Relocated relocate(byte[] bytes, MixinRelocations.Lookup lookup, FuzzyMethodResolver host, MixinLinkCheck links,
            String newName, java.util.function.UnaryOperator<String> mapped) {
        return relocate(bytes, lookup, host, links, newName, mapped, null);
    }

    /** As above; a handler that is not private moves only from a mixin outside {@code extended}, or none when it is null. */
    static Relocated relocate(byte[] bytes, MixinRelocations.Lookup lookup, FuzzyMethodResolver host, MixinLinkCheck links,
            String newName, java.util.function.UnaryOperator<String> mapped, Set<String> extended) {
        ClassNode mixin = new ClassNode();
        try {
            new ClassReader(bytes).accept(mixin, 0);
        } catch (RuntimeException unreadable) {
            return null;
        }
        String target = soleTarget(mixin);
        if ((mixin.access & Opcodes.ACC_INTERFACE) != 0 || target == null) return null;
        // Every hook is planned before anything changes; one that cannot move stays in the old mixin as it was.
        Usage usage = new Usage();
        List<Hook> movable = new ArrayList<>();
        String newOwner = null;
        for (MethodNode method : mixin.methods) {
            Hook hook = hookOf(method, target, lookup, host, mapped);
            if (hook == null) continue;
            String owner = hook.move().newOwner();
            Usage trial = usage.copy();
            // extended names every class of the jar that a listed mixin extends, directly or not; null when they are unknown.
            boolean overridable = extended == null || extended.contains(mixin.name) || addsInterface(mixin, target, host);
            String reason = newOwner != null && !newOwner.equals(owner) ? "another hook of this mixin already moves to " + newOwner
                    : check(hook, mixin, target, host, trial, overridable);
            if (reason != null) {
                LOGGER.debug(RetromodLog.DETAIL, "Left the Mixin hook {}.{} as it was: its method moved to {}, but {}",
                        mixin.name, method.name, owner, reason);
                continue;
            }
            usage = trial;
            movable.add(hook);
            newOwner = owner;
        }
        if (movable.isEmpty()) return null;
        // Every reference to the old mixin's name becomes the new mixin's, which Mixin points at the new owner.
        byte[] newClass = write(build(mixin, target, newOwner, newName, movable, usage), mixin.name);
        if (newClass == null) return null;
        // The moved hooks run where Mixin skipped them before, so everything they load must link on the host. Their code
        // ran on the old host, so a class from a library mod they call loaded there too and counts as present.
        ClassNode written = new ClassNode();
        new ClassReader(newClass).accept(written, 0);
        String missing = links == null ? null : links.firstMissingOnHost(written);
        if (missing != null) {
            LOGGER.debug(RetromodLog.DETAIL, "Left the Mixin {} as it was: its moved hooks need {}, which this host lacks",
                    mixin.name, missing);
            return null;
        }
        List<String> names = new ArrayList<>();
        for (Hook hook : movable) {
            mixin.methods.remove(hook.handler());
            names.add(hook.handler().name);
        }
        byte[] oldClass = write(mixin, null);
        return oldClass == null ? null : new Relocated(oldClass, newName, newClass, names);
    }

    /** Whether the mixin lists an interface its target does not already implement on the host, which Mixin then adds. */
    private static boolean addsInterface(ClassNode mixin, String target, FuzzyMethodResolver host) {
        for (String itf : mixin.interfaces) if (!host.isSubtypeOf(target, itf)) return true;
        return false;
    }

    /** What the moved code needs besides itself: shadows to copy, helpers to carry, and references that change owner. */
    private static final class Usage {
        final Set<FieldNode> shadowFields = new LinkedHashSet<>();
        final Set<MethodNode> shadowMethods = new LinkedHashSet<>();
        final Set<MethodNode> helpers = new LinkedHashSet<>();
        // A method the moved code calls on the old target's public API, by name and descriptor.
        final Set<String> onOldTarget = new LinkedHashSet<>();
        // A field of the mixin that only ever holds the instance itself, by name and descriptor, and the type it holds it as.
        final Map<String, String> aliases = new LinkedHashMap<>();

        Usage copy() {
            Usage copy = new Usage();
            copy.shadowFields.addAll(shadowFields);
            copy.shadowMethods.addAll(shadowMethods);
            copy.helpers.addAll(helpers);
            copy.onOldTarget.addAll(onOldTarget);
            copy.aliases.putAll(aliases);
            return copy;
        }
    }

    /** The hook a method declares on a registered moved method of the target, when the host has the move's shape. */
    private static Hook hookOf(MethodNode method, String target, MixinRelocations.Lookup lookup, FuzzyMethodResolver host,
            java.util.function.UnaryOperator<String> mapped) {
        AnnotationNode injector = injectorOf(method);
        if (injector == null) return null;
        List<String> selectors = selectors(method);
        if (selectors.size() != 1) return null;
        // An older mod's selector is its development name, which its refmap maps to the host's.
        String member = member(mapped.apply(selectors.get(0)), target);
        String otherOwner = otherOwner(member);
        if (otherOwner != null) member = member.substring(otherOwner.length() + 2);
        int paren = member.indexOf('(');
        String name = paren < 0 ? member : member.substring(0, paren);
        String desc = paren < 0 ? null : member.substring(paren);
        List<MixinRelocations.Move> moves = new ArrayList<>();
        for (MixinRelocations.Move move : lookup.movesOf(target, name)) {
            if (desc != null && !desc.equals(move.desc())) continue;
            // Retromod's redirect of a moved static method also points a refmap value at its new class, so only that move fits.
            if (otherOwner != null && !(move.kind() == MixinRelocations.Kind.STATIC && otherOwner.equals(move.newOwner()))) continue;
            moves.add(move);
        }
        // A bare name must name one moved method, and the target must keep no method of that name it could still mean,
        // apart from the callee that replaced it, which the old handler does not fit.
        if (moves.size() != 1) return null;
        MixinRelocations.Move move = moves.get(0);
        if (desc == null && declaresOther(host, target, name, move.calleeDesc())) return null;
        return liveOnHost(move, target, host) ? new Hook(method, injector, move) : null;
    }

    /** Whether the host shows the move: the old owner lost the method and the new owner holds it. */
    private static boolean liveOnHost(MixinRelocations.Move move, String target, FuzzyMethodResolver host) {
        if (declared(host, target, move.name(), move.desc()) != null) return false;
        return switch (move.kind()) {
            case SUPERCLASS -> isInstance(declared(host, move.newOwner(), move.name(), move.desc()))
                    && host.isSubtypeOf(target, move.newOwner()) && !isInterface(host, move.newOwner());
            case STATIC -> isStatic(declared(host, move.newOwner(), move.name(), move.desc()));
            case CALLER -> isStatic(declared(host, target, move.name(), move.calleeDesc()))
                    && isStatic(declared(host, move.newOwner(), move.newName(), move.newDesc()));
        };
    }

    /** Why the hook cannot move, or null; a hook that can move records what it needs in {@code usage}. */
    private static String check(Hook hook, ClassNode mixin, String target, FuzzyMethodResolver host, Usage usage,
            boolean overridable) {
        MethodNode handler = hook.handler();
        AnnotationNode injector = hook.injector();
        MixinRelocations.Kind kind = hook.move().kind();
        boolean isStatic = (handler.access & Opcodes.ACC_STATIC) != 0;
        if (isStatic != (kind != MixinRelocations.Kind.SUPERCLASS)) return "its handler is not the kind its method needs";
        // A handler another mixin can override does its job there; the override stays on the old class's mixin. One that
        // adds an interface may implement it with the handler, which must then stay too.
        if ((handler.access & Opcodes.ACC_PRIVATE) == 0 && overridable) {
            return "its handler is not private, and a mixin may extend this one or reach it through an interface it adds";
        }
        // A slice, captured locals and MixinExtras sugar name places in the old body, which the new owner's body does not share.
        if (value(injector, "slice") != null || value(injector, "locals") != null) return "it slices or captures locals";
        if (hasSugar(handler)) return "a parameter carries MixinExtras' sugar, which names the old body's locals";
        String reason = checkInjector(handler, injector, hook.move());
        if (reason == null && REDIRECT.equals(injector.desc)) reason = checkRedirectedCall(handler, injector, host);
        if (reason != null) return reason;
        return checkCode(mixin, handler, target, hook.move().newOwner(), host, usage, new LinkedHashSet<>());
    }

    /** Why the injector or its points cannot move, or null: a head or end hook, or a redirect in a body that moved up whole. */
    private static String checkInjector(MethodNode handler, AnnotationNode injector, MixinRelocations.Move move) {
        List<String> points = points(injector);
        if (points == null) return "an injection point is not a plain one";
        if (move.kind() == MixinRelocations.Kind.CALLER) {
            if (!INJECT.equals(injector.desc) || !points.equals(List.of("HEAD"))) return "only a hook at the head moves to the caller";
            Type[] old = Type.getArgumentTypes(move.desc());
            String wanted = "(" + String.join("", Arrays.stream(old).map(Type::getDescriptor).toList()) + "L" + CALLBACK_INFO + ";)V";
            if (!handler.desc.equals(wanted) || Type.getReturnType(move.calleeDesc()) != Type.VOID_TYPE) {
                return "its handler does not take exactly the old arguments and a callback";
            }
            return null;
        }
        switch (injector.desc) {
            case INJECT -> {
                for (String point : points) {
                    if (!point.equals("HEAD") && !point.equals("RETURN") && !point.equals("TAIL")) return "its point " + point + " is inside the old body";
                }
                Type[] args = Type.getArgumentTypes(handler.desc);
                boolean returnsVoid = Type.getReturnType(move.desc()) == Type.VOID_TYPE;
                String callback = returnsVoid ? CALLBACK_INFO : CALLBACK_RETURNABLE;
                if (handler.desc.endsWith(")V") && args.length > 0 && args[args.length - 1].getSort() == Type.OBJECT
                        && args[args.length - 1].getInternalName().equals(callback)) {
                    return null;
                }
                return "its handler does not end with the callback its method needs";
            }
            case MODIFY_RETURN -> {
                for (String point : points) {
                    if (!point.equals("RETURN") && !point.equals("TAIL")) return "its point " + point + " is inside the old body";
                }
                Type[] args = Type.getArgumentTypes(handler.desc);
                return args.length >= 1 && args[0].equals(Type.getReturnType(handler.desc)) ? null : "its handler does not modify a value";
            }
            // Only a row marked whole proves the superclass makes the redirected call; another instance's call is made as written.
            case REDIRECT -> {
                if (move.kind() != MixinRelocations.Kind.SUPERCLASS || !move.wholeBody() || !points.equals(List.of("INVOKE"))) {
                    return "only a redirect of a call in a body that moved up whole moves";
                }
                return null;
            }
            case WRAP_METHOD -> {
                Type[] args = Type.getArgumentTypes(handler.desc);
                Type[] wrapped = Type.getArgumentTypes(move.desc());
                boolean shape = args.length == wrapped.length + 1 && args[wrapped.length].getSort() == Type.OBJECT
                        && args[wrapped.length].getInternalName().equals(OPERATION)
                        && Type.getReturnType(handler.desc).equals(Type.getReturnType(move.desc()));
                return shape ? null : "its handler does not wrap the method as WrapMethod does";
            }
            default -> {
                return "its injector is not one that moves";
            }
        }
    }

    /** Why a redirect's handler cannot make its call itself for another instance, or null. */
    private static String checkRedirectedCall(MethodNode handler, AnnotationNode injector, FuzzyMethodResolver host) {
        String call = redirectedCall(injector);
        if (call == null) return "its point does not name a call";
        // The guard calls the method with the handler's own parameters, so they must be exactly the receiver and arguments.
        String owner = call.substring(1, call.indexOf(';'));
        String member = call.substring(call.indexOf(';') + 1);
        String name = member.substring(0, member.indexOf('('));
        String desc = member.substring(member.indexOf('('));
        Type[] args = Type.getArgumentTypes(handler.desc);
        Type[] callArgs = Type.getArgumentTypes(desc);
        if (args.length != callArgs.length + 1 || !args[0].equals(Type.getObjectType(owner))
                || !Arrays.equals(Arrays.copyOfRange(args, 1, args.length), callArgs)
                || !Type.getReturnType(handler.desc).equals(Type.getReturnType(desc))) {
            return "its handler does not take exactly the call's receiver and arguments";
        }
        // The guard makes the call with invokevirtual, so it must be an instance method of a class on the host.
        if (host.classAccess(owner) < 0 || (host.classAccess(owner) & Opcodes.ACC_INTERFACE) != 0) {
            return "the call's owner is not a class the host has";
        }
        for (FuzzyMethodResolver.MethodInfo method : host.getMethodsInHierarchy(owner)) {
            if (method.name().equals(name) && method.descriptor().equals(desc) && method.access() >= 0
                    && (method.access() & Opcodes.ACC_STATIC) == 0) {
                return null;
            }
        }
        return "the call is not an instance method the host has";
    }

    /** The {@code Lowner;name(desc)} call a redirect's single point names, or null. */
    private static String redirectedCall(AnnotationNode injector) {
        Object at = value(injector, "at");
        if (at instanceof List<?> list) at = list.size() == 1 ? list.get(0) : null;
        if (!(at instanceof AnnotationNode point) || !(value(point, "target") instanceof String target)) return null;
        int semicolon = target.indexOf(';');
        int paren = target.indexOf('(');
        boolean call = target.startsWith("L") && semicolon > 1 && paren > semicolon + 1;
        return call ? target : null;
    }

    /** Why the code cannot run on the new owner, or null; the shadows and helpers it needs go into {@code usage}. */
    private static String checkCode(ClassNode mixin, MethodNode code, String target, String newOwner, FuzzyMethodResolver host,
            Usage usage, Set<MethodNode> visiting) {
        if (!visiting.add(code)) return null;
        String nested = mixin.name + "$";
        for (AbstractInsnNode insn : code.instructions) {
            boolean writesSlotZero = insn instanceof VarInsnNode var && var.var == 0 && var.getOpcode() == Opcodes.ASTORE
                    || insn instanceof IincInsnNode inc && inc.var == 0;
            if (writesSlotZero && (code.access & Opcodes.ACC_STATIC) == 0) return "it writes its instance slot";
            if (insn instanceof FieldInsnNode field) {
                if (field.owner.startsWith(nested)) return "it uses the mixin's nested class " + field.owner;
                if (!field.owner.equals(mixin.name)) continue;
                String reason = checkField(mixin, field, target, newOwner, host, usage);
                if (reason != null) return reason;
            } else if (insn instanceof MethodInsnNode call) {
                if (call.owner.startsWith(nested)) return "it uses the mixin's nested class " + call.owner;
                if (!call.owner.equals(mixin.name)) {
                    // A call to a superclass's version of a method would mean the old target's superclass.
                    if (call.getOpcode() == Opcodes.INVOKESPECIAL && !call.name.equals("<init>")) return "it calls a super method";
                    continue;
                }
                String reason = checkCall(mixin, call, target, newOwner, host, usage, visiting);
                if (reason != null) return reason;
            } else if (insn instanceof InvokeDynamicInsnNode indy) {
                for (Object argument : indy.bsmArgs) {
                    if (!(argument instanceof Handle handle) || !handle.getOwner().equals(mixin.name)) continue;
                    MethodNode helper = method(mixin, handle.getName(), handle.getDesc());
                    if (helper == null || !isHelper(helper)) return "a lambda names " + handle.getName() + ", which it cannot carry";
                    usage.helpers.add(helper);
                    String reason = checkCode(mixin, helper, target, newOwner, host, usage, visiting);
                    if (reason != null) return reason;
                }
            } else if (namesMixin(insn, mixin.name)) {
                return "it names its own mixin class as a type";
            }
        }
        return null;
    }

    /** A read of the mixin's own field: a shadow the new owner declares, or a field that only ever holds the instance. */
    private static String checkField(ClassNode mixin, FieldInsnNode access, String target, String newOwner, FuzzyMethodResolver host,
            Usage usage) {
        FieldNode field = field(mixin, access.name, access.desc);
        if (field != null && has(field.visibleAnnotations, field.invisibleAnnotations, SHADOW)) {
            // Mixin finds a shadowed field only in the target class itself.
            if (!host.getDeclaredFields(newOwner).stream().anyMatch(f -> f.name().equals(access.name) && f.descriptor().equals(access.desc))) {
                return "its shadow " + access.name + " is not on " + newOwner;
            }
            usage.shadowFields.add(field);
            return null;
        }
        String alias = field == null ? null : aliasType(mixin, field);
        if (alias != null && access.getOpcode() == Opcodes.GETFIELD && previousIsThis(access)
                && (alias.equals(target) || host.isSubtypeOf(target, alias))) {
            usage.aliases.put(access.name + access.desc, alias);
            return null;
        }
        return "it uses the mixin's own field " + access.name + ", which stays with the old class";
    }

    /** A call on the mixin's own name: a helper it carries, a shadow the new owner declares, or a method the instance inherits. */
    private static String checkCall(ClassNode mixin, MethodInsnNode call, String target, String newOwner, FuzzyMethodResolver host,
            Usage usage, Set<MethodNode> visiting) {
        MethodNode declared = method(mixin, call.name, call.desc);
        if (declared != null && isHelper(declared)) {
            usage.helpers.add(declared);
            return checkCode(mixin, declared, target, newOwner, host, usage, visiting);
        }
        boolean shadow = declared != null && has(declared.visibleAnnotations, declared.invisibleAnnotations, SHADOW);
        if (declared != null && !shadow) return "it calls " + call.name + ", a Mixin member it cannot carry";
        boolean isStatic = call.getOpcode() == Opcodes.INVOKESTATIC;
        FuzzyMethodResolver.MethodInfo onNewOwner = declared(host, newOwner, call.name, call.desc);
        if (onNewOwner != null && ((onNewOwner.access() & Opcodes.ACC_STATIC) != 0) == isStatic) {
            // Mixin finds a shadowed method only in the target class itself, so the shadow is copied only there.
            if (shadow) usage.shadowMethods.add(declared);
            return null;
        }
        if (isStatic) return "it calls the static " + call.name + ", which " + newOwner + " does not declare";
        // A method the new owner inherits is called on it as the old class called it; Mixin points the call at the target.
        if (inherited(host, newOwner, call.name, call.desc, Opcodes.ACC_PUBLIC | Opcodes.ACC_PROTECTED)) return null;
        // A public method only the old class has is called on the instance cast to the old class.
        if (inherited(host, target, call.name, call.desc, Opcodes.ACC_PUBLIC)) {
            usage.onOldTarget.add(call.name + call.desc);
            return null;
        }
        return "it calls " + call.name + ", which neither " + newOwner + " nor the old class offers it";
    }

    /** A plain method of the mixin that the moved code may carry: no Mixin role besides being unique. */
    private static boolean isHelper(MethodNode method) {
        if ((method.access & (Opcodes.ACC_ABSTRACT | Opcodes.ACC_NATIVE)) != 0 || method.name.startsWith("<")) return false;
        for (List<AnnotationNode> list : Arrays.asList(method.visibleAnnotations, method.invisibleAnnotations)) {
            if (list == null) continue;
            for (AnnotationNode annotation : list) {
                boolean mixinRole = annotation.desc.startsWith(MIXIN_ANNOTATIONS) || annotation.desc.startsWith(MIXINEXTRAS_ANNOTATIONS);
                if (mixinRole && !UNIQUE.equals(annotation.desc)) return false;
            }
        }
        return true;
    }

    /** The type a field holds the instance as, when its only writes store {@code this} cast to it in a constructor. */
    private static String aliasType(ClassNode mixin, FieldNode field) {
        if ((field.access & Opcodes.ACC_STATIC) != 0) return null;
        String type = null;
        for (MethodNode method : mixin.methods) {
            for (AbstractInsnNode insn : method.instructions) {
                if (!(insn instanceof FieldInsnNode access) || !access.owner.equals(mixin.name) || !access.name.equals(field.name)
                        || access.getOpcode() != Opcodes.PUTFIELD) {
                    continue;
                }
                AbstractInsnNode cast = previousReal(access);
                AbstractInsnNode self = cast == null ? null : previousReal(cast);
                AbstractInsnNode receiver = self == null ? null : previousReal(self);
                boolean storesThis = method.name.equals("<init>") && cast instanceof TypeInsnNode
                        && cast.getOpcode() == Opcodes.CHECKCAST && isLoadThis(self) && isLoadThis(receiver);
                if (!storesThis) return null;
                String stored = ((TypeInsnNode) cast).desc;
                if (type != null && !type.equals(stored)) return null;
                type = stored;
            }
        }
        return type;
    }

    /** Builds the new mixin: the copied shadows, the carried helpers and the moved hooks, all on the new owner. */
    private static ClassNode build(ClassNode mixin, String target, String newOwner, String newName, List<Hook> hooks, Usage usage) {
        ClassNode moved = new ClassNode();
        moved.version = mixin.version;
        moved.access = Opcodes.ACC_PUBLIC | Opcodes.ACC_SUPER | Opcodes.ACC_ABSTRACT;
        moved.name = newName;
        moved.superName = OBJECT;
        moved.sourceFile = mixin.sourceFile;
        // The class's own annotations go along, so a config plugin that reads them judges the new mixin as it judged the old.
        moved.visibleAnnotations = classAnnotations(mixin.visibleAnnotations, newOwner);
        moved.invisibleAnnotations = classAnnotations(mixin.invisibleAnnotations, newOwner);
        MethodNode constructor = new MethodNode(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        constructor.instructions.add(new VarInsnNode(Opcodes.ALOAD, 0));
        constructor.instructions.add(new MethodInsnNode(Opcodes.INVOKESPECIAL, OBJECT, "<init>", "()V", false));
        constructor.instructions.add(new InsnNode(Opcodes.RETURN));
        constructor.maxStack = 1;
        constructor.maxLocals = 1;
        moved.methods.add(constructor);
        for (FieldNode field : usage.shadowFields) {
            FieldNode copy = new FieldNode(field.access, field.name, field.desc, field.signature, field.value);
            copy.visibleAnnotations = field.visibleAnnotations;
            copy.invisibleAnnotations = field.invisibleAnnotations;
            moved.fields.add(copy);
        }
        for (MethodNode shadow : usage.shadowMethods) moved.methods.add(copyOf(shadow));
        boolean superclass = hooks.get(0).move().kind() == MixinRelocations.Kind.SUPERCLASS;
        for (MethodNode helper : usage.helpers) {
            MethodNode copy = copyOf(helper);
            // Mixin renames a unique method that meets one of the target's, and refuses a static mixin method that is not private.
            if (!has(copy.visibleAnnotations, copy.invisibleAnnotations, UNIQUE)) {
                if (copy.visibleAnnotations == null) copy.visibleAnnotations = new ArrayList<>();
                copy.visibleAnnotations.add(new AnnotationNode(UNIQUE));
            }
            if ((copy.access & Opcodes.ACC_STATIC) != 0) {
                copy.access = (copy.access & ~(Opcodes.ACC_PUBLIC | Opcodes.ACC_PROTECTED)) | Opcodes.ACC_PRIVATE;
            }
            rewriteMembers(copy, mixin.name, target, usage, superclass);
            moved.methods.add(copy);
        }
        for (Hook hook : hooks) {
            MethodNode handler = copyOf(hook.handler());
            AnnotationNode injector = annotation(handler, hook.injector().desc);
            if (hook.move().kind() == MixinRelocations.Kind.CALLER) {
                addCallerRedirect(moved, handler, injector, hook.move());
                continue;
            }
            setValue(injector, "method", new ArrayList<>(List.of(hook.move().name() + hook.move().desc())));
            rewriteMembers(handler, mixin.name, target, usage, superclass);
            // Only calls on the old class's instances reach the hook, as only they reached the old class's method.
            if (superclass) guard(handler, injector.desc, target);
            moved.methods.add(handler);
        }
        return moved;
    }

    /** The class annotations with {@code @Mixin} pointed at the new owner, keeping its priority and remap settings. */
    private static List<AnnotationNode> classAnnotations(List<AnnotationNode> annotations, String newOwner) {
        if (annotations == null) return null;
        List<AnnotationNode> copied = new ArrayList<>();
        for (AnnotationNode annotation : annotations) {
            if (!MIXIN.equals(annotation.desc)) {
                copied.add(annotation);
                continue;
            }
            AnnotationNode mixin = new AnnotationNode(MIXIN);
            mixin.values = new ArrayList<>(List.of("value", new ArrayList<>(List.of(Type.getObjectType(newOwner)))));
            for (String kept : List.of("priority", "remap")) {
                if (value(annotation, kept) != null) setValue(mixin, kept, value(annotation, kept));
            }
            copied.add(mixin);
        }
        return copied;
    }

    /** Points the code's uses of the instance and the mixin's members at what they are on the new owner. */
    private static void rewriteMembers(MethodNode code, String mixinName, String target, Usage usage, boolean castThis) {
        for (AbstractInsnNode insn : code.instructions.toArray()) {
            if (insn instanceof FieldInsnNode field && field.owner.equals(mixinName) && field.getOpcode() == Opcodes.GETFIELD) {
                String alias = usage.aliases.get(field.name + field.desc);
                // The field held the instance itself, so the instance, cast as the field held it, takes its place.
                if (alias != null) code.instructions.set(field, new TypeInsnNode(Opcodes.CHECKCAST, alias));
            } else if (insn instanceof MethodInsnNode call && call.owner.equals(mixinName)
                    && usage.onOldTarget.contains(call.name + call.desc)) {
                call.owner = target;
            }
        }
        if (!castThis || (code.access & Opcodes.ACC_STATIC) != 0) return;
        // The new owner is shared, so the instance is the old class only after the guard; each use sees it as that class,
        // except as the receiver of the mixin's own members, which Mixin points at the new owner.
        Set<AbstractInsnNode> ownReceivers = ownReceivers(code, mixinName);
        for (AbstractInsnNode insn : code.instructions.toArray()) {
            if (insn instanceof VarInsnNode var && var.var == 0 && var.getOpcode() == Opcodes.ALOAD && !ownReceivers.contains(insn)) {
                code.instructions.insert(insn, new TypeInsnNode(Opcodes.CHECKCAST, target));
            }
        }
    }

    /** The loads of {@code this} that only ever serve as the receiver of a member named on the mixin itself. */
    private static Set<AbstractInsnNode> ownReceivers(MethodNode code, String mixinName) {
        Set<AbstractInsnNode> receivers = new HashSet<>();
        Set<AbstractInsnNode> elsewhere = new HashSet<>();
        Frame<SourceValue>[] frames;
        try {
            frames = new Analyzer<>(new SourceInterpreter()).analyze(mixinName, code);
        } catch (AnalyzerException | RuntimeException e) {
            return receivers;
        }
        AbstractInsnNode[] insns = code.instructions.toArray();
        for (int i = 0; i < insns.length; i++) {
            Frame<SourceValue> frame = frames[i];
            if (frame == null) continue;
            int receiver = receiverDepth(insns[i], mixinName);
            // Every value the instruction takes from the stack: the receiver of an own member is fine as it is, any other use is not.
            int taken = consumed(insns[i]);
            for (int depth = 0; depth < taken && depth < frame.getStackSize(); depth++) {
                SourceValue value = frame.getStack(frame.getStackSize() - 1 - depth);
                (depth == receiver ? receivers : elsewhere).addAll(value.insns);
            }
        }
        receivers.removeAll(elsewhere);
        return receivers;
    }

    /** How far down the stack an access to the mixin's own instance member finds its receiver, or -1. */
    private static int receiverDepth(AbstractInsnNode insn, String mixinName) {
        if (insn instanceof MethodInsnNode call && call.owner.equals(mixinName) && call.getOpcode() != Opcodes.INVOKESTATIC) {
            return Type.getArgumentTypes(call.desc).length;
        }
        if (insn instanceof FieldInsnNode field && field.owner.equals(mixinName)) {
            return field.getOpcode() == Opcodes.GETFIELD ? 0 : field.getOpcode() == Opcodes.PUTFIELD ? 1 : -1;
        }
        return -1;
    }

    /** How many stack values an instruction takes; enough for the uses of a reference that matter here. */
    private static int consumed(AbstractInsnNode insn) {
        if (insn instanceof MethodInsnNode call) {
            return Type.getArgumentTypes(call.desc).length + (call.getOpcode() == Opcodes.INVOKESTATIC ? 0 : 1);
        }
        if (insn instanceof InvokeDynamicInsnNode indy) return Type.getArgumentTypes(indy.desc).length;
        if (insn instanceof FieldInsnNode field) {
            return switch (field.getOpcode()) {
                case Opcodes.GETFIELD, Opcodes.PUTSTATIC -> 1;
                case Opcodes.PUTFIELD -> 2;
                default -> 0;
            };
        }
        // The other instructions that can take a reference; one that takes none counts as zero.
        return switch (insn.getOpcode()) {
            case Opcodes.ASTORE, Opcodes.ARETURN, Opcodes.CHECKCAST, Opcodes.INSTANCEOF, Opcodes.IFNULL, Opcodes.IFNONNULL,
                    Opcodes.ATHROW, Opcodes.MONITORENTER, Opcodes.MONITOREXIT, Opcodes.ARRAYLENGTH, Opcodes.POP, Opcodes.DUP -> 1;
            case Opcodes.IF_ACMPEQ, Opcodes.IF_ACMPNE, Opcodes.POP2, Opcodes.SWAP, Opcodes.DUP_X1, Opcodes.DUP2,
                    Opcodes.IALOAD, Opcodes.LALOAD, Opcodes.FALOAD, Opcodes.DALOAD, Opcodes.AALOAD, Opcodes.BALOAD,
                    Opcodes.CALOAD, Opcodes.SALOAD -> 2;
            case Opcodes.AASTORE, Opcodes.IASTORE, Opcodes.LASTORE, Opcodes.FASTORE, Opcodes.DASTORE, Opcodes.BASTORE,
                    Opcodes.CASTORE, Opcodes.SASTORE, Opcodes.DUP_X2, Opcodes.DUP2_X1 -> 3;
            case Opcodes.DUP2_X2 -> 4;
            default -> 0;
        };
    }

    /** Opens the handler with a check that hands any other instance back untouched, inside its first label. */
    private static void guard(MethodNode handler, String injector, String target) {
        InsnList guard = new InsnList();
        LabelNode own = new LabelNode();
        guard.add(new VarInsnNode(Opcodes.ALOAD, 0));
        guard.add(new TypeInsnNode(Opcodes.INSTANCEOF, target));
        guard.add(new JumpInsnNode(Opcodes.IFNE, own));
        Type[] args = Type.getArgumentTypes(handler.desc);
        Type returns = Type.getReturnType(handler.desc);
        switch (injector) {
            // An injected callback does nothing for another instance.
            case INJECT -> guard.add(new InsnNode(Opcodes.RETURN));
            // A modified return value goes back as it came.
            case MODIFY_RETURN -> {
                guard.add(new VarInsnNode(args[0].getOpcode(Opcodes.ILOAD), 1));
                guard.add(new InsnNode(returns.getOpcode(Opcodes.IRETURN)));
            }
            // A redirected call is made as the old body wrote it: on the receiver, with the same arguments.
            case REDIRECT -> {
                String call = redirectedCall(annotation(handler, REDIRECT));
                int slot = 1;
                for (Type arg : args) {
                    guard.add(new VarInsnNode(arg.getOpcode(Opcodes.ILOAD), slot));
                    slot += arg.getSize();
                }
                String member = call.substring(call.indexOf(';') + 1);
                guard.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, call.substring(1, call.indexOf(';')),
                        member.substring(0, member.indexOf('(')), member.substring(member.indexOf('(')), false));
                guard.add(new InsnNode(returns.getOpcode(Opcodes.IRETURN)));
            }
            // A wrapped method runs as it would have without the wrapper.
            default -> callOriginal(guard, args, returns);
        }
        guard.add(own);
        AbstractInsnNode first = handler.instructions.getFirst();
        AbstractInsnNode after = first instanceof LabelNode ? first : null;
        // The jump needs a frame where it lands; the handler's own opening frame serves when it has one there.
        if (!startsWithFrame(handler, after)) guard.add(new FrameNode(Opcodes.F_SAME, 0, null, 0, null));
        if (after != null) handler.instructions.insert(after, guard);
        else handler.instructions.insert(guard);
        handler.maxStack = Math.max(handler.maxStack, 6);
    }

    /** {@code return original.call(new Object[] {args...})}, unboxed to the handler's own return. */
    private static void callOriginal(InsnList code, Type[] args, Type returns) {
        int operation = 1;
        for (int i = 0; i < args.length - 1; i++) operation += args[i].getSize();
        code.add(new VarInsnNode(Opcodes.ALOAD, operation));
        code.add(intConstant(args.length - 1));
        code.add(new TypeInsnNode(Opcodes.ANEWARRAY, OBJECT));
        int slot = 1;
        for (int i = 0; i < args.length - 1; i++) {
            code.add(new InsnNode(Opcodes.DUP));
            code.add(intConstant(i));
            code.add(new VarInsnNode(args[i].getOpcode(Opcodes.ILOAD), slot));
            box(code, args[i]);
            code.add(new InsnNode(Opcodes.AASTORE));
            slot += args[i].getSize();
        }
        code.add(new MethodInsnNode(Opcodes.INVOKEINTERFACE, OPERATION, "call", "([Ljava/lang/Object;)Ljava/lang/Object;", true));
        if (returns.getSort() == Type.VOID) {
            code.add(new InsnNode(Opcodes.POP));
        } else {
            unbox(code, returns);
        }
        code.add(new InsnNode(returns.getOpcode(Opcodes.IRETURN)));
    }

    /** A caller move: the old body becomes a helper, and a redirect of the call runs it, then the call unless it cancelled. */
    private static void addCallerRedirect(ClassNode moved, MethodNode handler, AnnotationNode injector, MixinRelocations.Move move) {
        String helperName = handler.name;
        handler.visibleAnnotations = new ArrayList<>(List.of(new AnnotationNode(UNIQUE)));
        handler.invisibleAnnotations = null;
        handler.access = (handler.access & ~(Opcodes.ACC_PUBLIC | Opcodes.ACC_PROTECTED)) | Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC;
        moved.methods.add(handler);
        Type[] callee = Type.getArgumentTypes(move.calleeDesc());
        Type[] caller = Type.getArgumentTypes(move.newDesc());
        // The redirect takes the call's arguments, then the caller's arguments up to the last one an old argument needs.
        int captured = 0;
        for (int source : move.oldArguments()) {
            if (source >= MixinRelocations.CALLER_ARGUMENT) captured = Math.max(captured, source - MixinRelocations.CALLER_ARGUMENT + 1);
        }
        List<Type> parameters = new ArrayList<>(Arrays.asList(callee));
        parameters.addAll(Arrays.asList(caller).subList(0, captured));
        String desc = Type.getMethodDescriptor(Type.VOID_TYPE, parameters.toArray(Type[]::new));
        MethodNode redirect = new MethodNode(Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC, "retromod$" + handler.name, desc, null, null);
        int[] slots = new int[parameters.size()];
        int next = 0;
        for (int i = 0; i < parameters.size(); i++) {
            slots[i] = next;
            next += parameters.get(i).getSize();
        }
        int callback = next;
        InsnList code = redirect.instructions;
        code.add(new TypeInsnNode(Opcodes.NEW, CALLBACK_INFO));
        code.add(new InsnNode(Opcodes.DUP));
        code.add(new LdcInsnNode(move.name()));
        code.add(new InsnNode(Boolean.TRUE.equals(value(injector, "cancellable")) ? Opcodes.ICONST_1 : Opcodes.ICONST_0));
        code.add(new MethodInsnNode(Opcodes.INVOKESPECIAL, CALLBACK_INFO, "<init>", "(Ljava/lang/String;Z)V", false));
        code.add(new VarInsnNode(Opcodes.ASTORE, callback));
        // The old hook gets each old argument from where 26.4 holds it, then its callback.
        for (int source : move.oldArguments()) {
            int index = source >= MixinRelocations.CALLER_ARGUMENT ? callee.length + source - MixinRelocations.CALLER_ARGUMENT : source;
            code.add(new VarInsnNode(parameters.get(index).getOpcode(Opcodes.ILOAD), slots[index]));
        }
        code.add(new VarInsnNode(Opcodes.ALOAD, callback));
        code.add(new MethodInsnNode(Opcodes.INVOKESTATIC, moved.name, helperName, handler.desc, false));
        LabelNode skip = new LabelNode();
        code.add(new VarInsnNode(Opcodes.ALOAD, callback));
        code.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, CALLBACK_INFO, "isCancelled", "()Z", false));
        code.add(new JumpInsnNode(Opcodes.IFNE, skip));
        // A hook that did not cancel lets the call run as the host wrote it.
        for (int i = 0; i < callee.length; i++) code.add(new VarInsnNode(callee[i].getOpcode(Opcodes.ILOAD), slots[i]));
        code.add(new MethodInsnNode(Opcodes.INVOKESTATIC, move.oldOwner(), move.name(), move.calleeDesc(), false));
        code.add(skip);
        code.add(new FrameNode(Opcodes.F_APPEND, 1, new Object[] {CALLBACK_INFO}, 0, null));
        code.add(new InsnNode(Opcodes.RETURN));
        redirect.maxLocals = callback + 1;
        redirect.maxStack = Math.max(4, next + 1);
        AnnotationNode at = new AnnotationNode(AT);
        at.values = new ArrayList<>(List.of("value", "INVOKE", "target", "L" + move.oldOwner() + ";" + move.name() + move.calleeDesc()));
        AnnotationNode annotation = new AnnotationNode(REDIRECT);
        annotation.values = new ArrayList<>(List.of("method", new ArrayList<>(List.of(move.newName() + move.newDesc())),
                "at", new ArrayList<>(List.of(at))));
        if (value(injector, "require") != null) setValue(annotation, "require", value(injector, "require"));
        redirect.visibleAnnotations = new ArrayList<>(List.of(annotation));
        moved.methods.add(redirect);
    }

    /** Writes a class without computing frames, renaming {@code from} to the class's own name; null when that fails. */
    private static byte[] write(ClassNode node, String from) {
        try {
            ClassWriter writer = new ClassWriter(0);
            node.accept(from == null ? writer : new ClassRemapper(writer, new SimpleRemapper(from, node.name)));
            return writer.toByteArray();
        } catch (RuntimeException | LinkageError e) {
            return null;
        }
    }

    // The single class the mixin targets, or null.
    static String soleTarget(ClassNode mixin) {
        for (List<AnnotationNode> list : Arrays.asList(mixin.visibleAnnotations, mixin.invisibleAnnotations)) {
            if (list == null) continue;
            for (AnnotationNode annotation : list) {
                if (MixinRelocations.isMixin(annotation)) return MixinRelocations.targetOf(annotation);
            }
        }
        return null;
    }

    /** The selectors of a method's injector annotation, or none. */
    static List<String> selectors(MethodNode method) {
        AnnotationNode injector = injectorOf(method);
        List<String> selectors = new ArrayList<>();
        if (injector != null && value(injector, "method") instanceof List<?> list) {
            for (Object selector : list) if (selector instanceof String text) selectors.add(text);
        }
        return selectors;
    }

    /** A selector without its owner, when that owner is the target. */
    static String member(String selector, String target) {
        String qualifier = "L" + target + ";";
        return selector.startsWith(qualifier) ? selector.substring(qualifier.length()) : selector;
    }

    /** The class a member's {@code Lowner;} qualifier names, or null when it has none. */
    static String otherOwner(String member) {
        int semicolon = member.indexOf(';');
        int paren = member.indexOf('(');
        if (!member.startsWith("L") || semicolon < 2 || (paren >= 0 && paren < semicolon)) return null;
        return member.substring(1, semicolon);
    }

    private static AnnotationNode injectorOf(MethodNode method) {
        for (String desc : List.of(INJECT, MODIFY_RETURN, WRAP_METHOD, REDIRECT,
                "Lorg/spongepowered/asm/mixin/injection/ModifyArg;", "Lorg/spongepowered/asm/mixin/injection/ModifyArgs;",
                "Lorg/spongepowered/asm/mixin/injection/ModifyVariable;", "Lorg/spongepowered/asm/mixin/injection/ModifyConstant;",
                "Lcom/llamalad7/mixinextras/injector/ModifyExpressionValue;", "Lcom/llamalad7/mixinextras/injector/ModifyReceiver;",
                "Lcom/llamalad7/mixinextras/injector/WrapWithCondition;", "Lcom/llamalad7/mixinextras/injector/v2/WrapWithCondition;",
                "Lcom/llamalad7/mixinextras/injector/wrapoperation/WrapOperation;")) {
            AnnotationNode annotation = annotation(method, desc);
            if (annotation != null) return annotation;
        }
        return null;
    }

    /** The kinds of the injector's points, or null when one is not a plain annotation with a kind. */
    private static List<String> points(AnnotationNode injector) {
        Object at = value(injector, "at");
        List<?> list = at instanceof List<?> many ? many : at == null ? List.of() : List.of(at);
        List<String> points = new ArrayList<>();
        for (Object point : list) {
            if (!(point instanceof AnnotationNode node) || !(value(node, "value") instanceof String kind)) return null;
            // A shifted, sliced or ordinal point picks a place in the old body.
            for (String key : List.of("shift", "by", "ordinal", "slice", "opcode", "args")) {
                if (value(node, key) != null) return null;
            }
            points.add(kind);
        }
        return points;
    }

    private static FuzzyMethodResolver.MethodInfo declared(FuzzyMethodResolver host, String owner, String name, String desc) {
        for (FuzzyMethodResolver.MethodInfo method : host.getDeclaredMethods(owner)) {
            if (method.name().equals(name) && method.descriptor().equals(desc)) return method;
        }
        return null;
    }

    private static boolean declaresOther(FuzzyMethodResolver host, String owner, String name, String except) {
        return host.getDeclaredMethods(owner).stream()
                .anyMatch(method -> method.name().equals(name) && !method.descriptor().equals(except));
    }

    /** Whether the owner or an ancestor declares the instance method with one of the {@code access} flags. */
    private static boolean inherited(FuzzyMethodResolver host, String owner, String name, String desc, int access) {
        for (FuzzyMethodResolver.MethodInfo method : host.getMethodsInHierarchy(owner)) {
            if (method.name().equals(name) && method.descriptor().equals(desc) && (method.access() & Opcodes.ACC_STATIC) == 0
                    && (method.access() & access) != 0) {
                return true;
            }
        }
        return false;
    }

    private static boolean isStatic(FuzzyMethodResolver.MethodInfo method) {
        return method != null && (method.access() & Opcodes.ACC_STATIC) != 0;
    }

    private static boolean isInstance(FuzzyMethodResolver.MethodInfo method) {
        return method != null && (method.access() & Opcodes.ACC_STATIC) == 0;
    }

    private static boolean isInterface(FuzzyMethodResolver host, String owner) {
        int access = host.classAccess(owner);
        return access == -1 || (access & Opcodes.ACC_INTERFACE) != 0;
    }

    private static boolean namesMixin(AbstractInsnNode insn, String mixin) {
        String named = insn instanceof TypeInsnNode type ? type.desc
                : insn instanceof LdcInsnNode ldc && ldc.cst instanceof Type type ? type.getDescriptor()
                : insn instanceof MultiANewArrayInsnNode array ? array.desc : null;
        return named != null && (named.equals(mixin) || named.contains("L" + mixin + ";") || named.contains(mixin + "$"));
    }

    private static boolean previousIsThis(AbstractInsnNode insn) {
        return isLoadThis(previousReal(insn));
    }

    private static boolean isLoadThis(AbstractInsnNode insn) {
        return insn instanceof VarInsnNode var && var.var == 0 && var.getOpcode() == Opcodes.ALOAD;
    }

    private static AbstractInsnNode previousReal(AbstractInsnNode insn) {
        AbstractInsnNode previous = insn.getPrevious();
        while (previous != null && previous.getOpcode() < 0) previous = previous.getPrevious();
        return previous;
    }

    /** Whether the handler's code after {@code start} opens with a frame, before any instruction. */
    private static boolean startsWithFrame(MethodNode handler, AbstractInsnNode start) {
        AbstractInsnNode next = start == null ? handler.instructions.getFirst() : start.getNext();
        while (next instanceof LabelNode || next instanceof LineNumberNode) next = next.getNext();
        return next instanceof FrameNode;
    }

    private static MethodNode copyOf(MethodNode method) {
        MethodNode copy = new MethodNode(method.access, method.name, method.desc, method.signature,
                method.exceptions == null ? null : method.exceptions.toArray(String[]::new));
        method.accept(copy);
        return copy;
    }

    private static MethodNode method(ClassNode owner, String name, String desc) {
        for (MethodNode method : owner.methods) {
            if (method.name.equals(name) && method.desc.equals(desc)) return method;
        }
        return null;
    }

    private static FieldNode field(ClassNode owner, String name, String desc) {
        for (FieldNode field : owner.fields) {
            if (field.name.equals(name) && field.desc.equals(desc)) return field;
        }
        return null;
    }

    private static AnnotationNode annotation(MethodNode method, String desc) {
        for (List<AnnotationNode> list : Arrays.asList(method.visibleAnnotations, method.invisibleAnnotations)) {
            if (list == null) continue;
            for (AnnotationNode annotation : list) if (annotation.desc.equals(desc)) return annotation;
        }
        return null;
    }

    private static boolean has(List<AnnotationNode> visible, List<AnnotationNode> invisible, String desc) {
        for (List<AnnotationNode> list : Arrays.asList(visible, invisible)) {
            if (list == null) continue;
            for (AnnotationNode annotation : list) if (annotation.desc.equals(desc)) return true;
        }
        return false;
    }

    // A nullness annotation changes nothing Mixin does; sugar such as @Local or @Share reads the old body or other hooks.
    private static boolean hasSugar(MethodNode method) {
        for (List<AnnotationNode>[] parameters : Arrays.asList(method.visibleParameterAnnotations, method.invisibleParameterAnnotations)) {
            if (parameters == null) continue;
            for (List<AnnotationNode> annotations : parameters) {
                if (annotations == null) continue;
                for (AnnotationNode annotation : annotations) {
                    if (annotation.desc.startsWith(MIXINEXTRAS_ANNOTATIONS) || annotation.desc.startsWith(MIXIN_ANNOTATIONS)) return true;
                }
            }
        }
        return false;
    }

    private static Object value(AnnotationNode annotation, String key) {
        if (annotation.values == null) return null;
        for (int i = 0; i + 1 < annotation.values.size(); i += 2) {
            if (key.equals(annotation.values.get(i))) return annotation.values.get(i + 1);
        }
        return null;
    }

    private static void setValue(AnnotationNode annotation, String key, Object value) {
        if (annotation.values == null) annotation.values = new ArrayList<>();
        for (int i = 0; i + 1 < annotation.values.size(); i += 2) {
            if (key.equals(annotation.values.get(i))) {
                annotation.values.set(i + 1, value);
                return;
            }
        }
        annotation.values.add(key);
        annotation.values.add(value);
    }

    private static AbstractInsnNode intConstant(int value) {
        if (value >= -1 && value <= 5) return new InsnNode(Opcodes.ICONST_0 + value);
        return new IntInsnNode(Opcodes.BIPUSH, value);
    }

    private static final Map<Integer, String[]> BOXES = new HashMap<>(Map.of(
            Type.BOOLEAN, new String[] {"java/lang/Boolean", "booleanValue"}, Type.CHAR, new String[] {"java/lang/Character", "charValue"},
            Type.BYTE, new String[] {"java/lang/Byte", "byteValue"}, Type.SHORT, new String[] {"java/lang/Short", "shortValue"},
            Type.INT, new String[] {"java/lang/Integer", "intValue"}, Type.FLOAT, new String[] {"java/lang/Float", "floatValue"},
            Type.LONG, new String[] {"java/lang/Long", "longValue"}, Type.DOUBLE, new String[] {"java/lang/Double", "doubleValue"}));

    private static void box(InsnList code, Type type) {
        String[] box = BOXES.get(type.getSort());
        if (box == null) return;
        code.add(new MethodInsnNode(Opcodes.INVOKESTATIC, box[0], "valueOf", "(" + type.getDescriptor() + ")L" + box[0] + ";", false));
    }

    private static void unbox(InsnList code, Type type) {
        String[] box = BOXES.get(type.getSort());
        if (box == null) {
            code.add(new TypeInsnNode(Opcodes.CHECKCAST, type.getInternalName()));
            return;
        }
        code.add(new TypeInsnNode(Opcodes.CHECKCAST, box[0]));
        code.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, box[0], box[1], "()" + type.getDescriptor(), false));
    }
}
