/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.mixin;

import com.retromod.core.ClassResourceInspector;
import com.retromod.core.FuzzyMethodResolver;
import com.retromod.util.RetromodLog;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.FrameNode;
import org.objectweb.asm.tree.IincInsnNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.LocalVariableNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.ParameterNode;
import org.objectweb.asm.tree.VarInsnNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Function;

/** Fits a locals capture to a host that reordered those locals, moved the point into a helper, or changed the return type. */
public final class MixinCapturedLocalOrder {

    private static final Logger LOGGER = LoggerFactory.getLogger("retromod-mixin");

    private static final String INJECT_DESC = "Lorg/spongepowered/asm/mixin/injection/Inject;";
    private static final String LOCAL_CAPTURE = "Lorg/spongepowered/asm/mixin/injection/callback/LocalCapture;";
    private static final String CALLBACK_INFO = "org/spongepowered/asm/mixin/injection/callback/CallbackInfo";
    private static final String CALLBACK_INFO_RETURNABLE = "org/spongepowered/asm/mixin/injection/callback/CallbackInfoReturnable";
    // At keys this repair does not model; any of them leaves the handler alone.
    private static final List<String> UNMODELED_AT_KEYS = List.of("shift", "by", "slice", "args", "id", "desc");

    private MixinCapturedLocalOrder() {}

    /** One injection point: the host method that holds it, and the instructions it matches there. */
    private record Point(MethodNode method, List<AbstractInsnNode> sites, boolean followed) {}

    /** Returns the class with every proven capture fitted to the host, or the same bytes when none applies. */
    public static byte[] apply(byte[] classBytes, FuzzyMethodResolver host) {
        return apply(classBytes, host, ClassResourceInspector::readWithLocals);
    }

    /** As above, reading host classes with their code and local variable tables from {@code hostCode}. */
    static byte[] apply(byte[] classBytes, FuzzyMethodResolver host, Function<String, ClassNode> hostCode) {
        if (classBytes == null || host == null || !host.isIndexed()) return classBytes;
        // Only a mixin that names LocalCapture can capture locals.
        if (!new String(classBytes, StandardCharsets.ISO_8859_1).contains(LOCAL_CAPTURE)) return classBytes;
        ClassNode mixin = new ClassNode();
        try {
            new ClassReader(classBytes).accept(mixin, 0);
        } catch (RuntimeException unreadable) {
            return classBytes;
        }
        String target = MixinHostDriftRepair.soleRemappedTarget(mixin);
        if (target == null || (mixin.access & Opcodes.ACC_INTERFACE) != 0 || !host.hasClass(target)) return classBytes;
        ClassNode hostClass = hostCode.apply(target);
        if (hostClass == null) return classBytes;

        int fitted = 0;
        for (MethodNode handler : new ArrayList<>(mixin.methods)) {
            if (fit(mixin, handler, hostClass, hostCode)) fitted++;
        }
        if (fitted == 0) return classBytes;
        try {
            // Only slots and frame entries moved inside the handlers, so the old maxima and frames still hold.
            ClassWriter writer = new ClassWriter(0);
            mixin.accept(writer);
            LOGGER.debug(RetromodLog.DETAIL, "Fitted {} captured-locals handler(s) in {} to {}", fitted, mixin.name, target);
            return writer.toByteArray();
        } catch (RuntimeException unwritable) {
            return classBytes;
        }
    }

    /** Fits one handler, returning whether it changed. */
    private static boolean fit(ClassNode mixin, MethodNode handler, ClassNode hostClass, Function<String, ClassNode> hostCode) {
        AnnotationNode inject = annotation(handler, INJECT_DESC);
        if (inject == null || !capturesLocals(inject) || value(inject, "slice") != null || value(inject, "target") != null) {
            return false;
        }
        MethodNode selected = selectedMethod(inject, hostClass);
        AnnotationNode at = soleAt(inject);
        if (selected == null || at == null) return false;
        Point point = point(hostClass, selected, at, hostCode);
        if (point == null) return false;

        // The handler takes the target's arguments, its callback, then the captured locals.
        Type[] args = Type.getArgumentTypes(handler.desc);
        Type[] targetArgs = Type.getArgumentTypes(point.method().desc);
        boolean targetStatic = (point.method().access & Opcodes.ACC_STATIC) != 0;
        if (((handler.access & Opcodes.ACC_STATIC) != 0) != targetStatic || args.length <= targetArgs.length + 1) return false;
        for (int i = 0; i < targetArgs.length; i++) if (!args[i].equals(targetArgs[i])) return false;
        if (!isCallback(args[targetArgs.length]) || hasParameterAnnotations(handler)) return false;
        int capturedFrom = targetArgs.length + 1;
        List<Type> captured = Arrays.asList(args).subList(capturedFrom, args.length);

        // Every site must offer the same locals, or one order cannot fit them all.
        List<Type> available = null;
        List<Type> live = null;
        for (AbstractInsnNode site : point.sites()) {
            List<Type> here = availableLocals(point.method(), site, targetStatic, targetArgs, false);
            List<Type> everyLive = availableLocals(point.method(), site, targetStatic, targetArgs, true);
            if (here == null || everyLive == null || (available != null && !available.equals(here))) return false;
            available = here;
            live = everyLive;
        }
        int[] order = newOrder(captured, available, live);
        if (order == null) return false;
        boolean reordered = !isIdentity(order);
        // Mixin wants CallbackInfo for a void target and CallbackInfoReturnable for one that returns a value.
        Type callback = MixinHostDriftRepair.callbackFor(Type.getReturnType(point.method().desc));
        boolean retyped = !callback.equals(args[targetArgs.length]);
        if (!reordered && !point.followed() && !retyped) return false;
        // Only a callback the handler never reads changes type here; a read one is left alone, stricter than MixinHostDriftRepair.
        int callbackSlot = slots(args, targetStatic ? 0 : 1)[targetArgs.length];
        if (retyped && (MixinHostDriftRepair.readsSlot(handler, callbackSlot)
                || !framesHold(handler, targetArgs.length, args[targetArgs.length]))) {
            return false;
        }
        // A call to the handler, or another method already holding its new shape, would break.
        String newDesc = newDescriptor(handler, capturedFrom, order, targetArgs.length, callback);
        if (!newDesc.equals(handler.desc) && !descriptorFree(mixin, handler, newDesc)) return false;
        if (reordered && !reorder(handler, capturedFrom, order)) return false;
        if (retyped) retypeCallback(handler, targetArgs.length, callbackSlot, callback);
        if (point.followed()) put(inject, "method", List.of(point.method().name + point.method().desc));
        List<String> reasons = new ArrayList<>();
        if (point.followed()) reasons.add("the host moved its point there");
        if (reordered) reasons.add("the host keeps the captured locals in another order");
        if (retyped && callback.getInternalName().equals(CALLBACK_INFO)) reasons.add("the method returns nothing now");
        if (retyped && !callback.getInternalName().equals(CALLBACK_INFO)) reasons.add("the method returns a value now");
        LOGGER.info("Fitted the Mixin handler {}.{} to {}.{}, because {}.", mixin.name.replace('/', '.'), handler.name,
                hostClass.name.replace('/', '.'), point.method().name, String.join(", ", reasons));
        return true;
    }

    // ---- what the annotation selects ---------------------------------------------------------

    /** Whether {@code locals} asks Mixin to capture the target's locals. */
    private static boolean capturesLocals(AnnotationNode inject) {
        return value(inject, "locals") instanceof String[] mode && mode.length == 2 && LOCAL_CAPTURE.equals(mode[0])
                && mode[1].startsWith("CAPTURE_");
    }

    /** The one host method a plain selector names, or null for a pattern, several selectors, or no single match. */
    private static MethodNode selectedMethod(AnnotationNode inject, ClassNode hostClass) {
        if (!(value(inject, "method") instanceof List<?> selectors) || selectors.size() != 1
                || !(selectors.get(0) instanceof String selector)) {
            return null;
        }
        if (selector.contains("*") || selector.startsWith("/") || selector.contains(" ")) return null;
        // An owner prefix must name the target itself.
        int semicolon = selector.indexOf(';');
        int paren = selector.indexOf('(');
        if (selector.startsWith("L") && semicolon > 0 && (paren < 0 || semicolon < paren)) {
            if (!selector.substring(1, semicolon).equals(hostClass.name)) return null;
            selector = selector.substring(semicolon + 1);
            paren = selector.indexOf('(');
        }
        String name = paren < 0 ? selector : selector.substring(0, paren);
        String desc = paren < 0 ? null : selector.substring(paren);
        MethodNode found = null;
        for (MethodNode method : hostClass.methods) {
            if (!method.name.equals(name) || (desc != null && !method.desc.equals(desc))) continue;
            if (found != null) return null;
            found = method;
        }
        return found;
    }

    /** The injection's one {@code FIELD} or {@code INVOKE} point with an owner-qualified target, or null. */
    private static AnnotationNode soleAt(AnnotationNode inject) {
        Object at = value(inject, "at");
        AnnotationNode only = at instanceof AnnotationNode single ? single
                : at instanceof List<?> list && list.size() == 1 && list.get(0) instanceof AnnotationNode first ? first : null;
        if (only == null || !(value(only, "value") instanceof String kind) || !(kind.equals("FIELD") || kind.equals("INVOKE"))) {
            return null;
        }
        for (String key : UNMODELED_AT_KEYS) if (value(only, key) != null) return null;
        return value(only, "target") instanceof String target && target.startsWith("L") && target.indexOf(';') > 1 ? only : null;
    }

    /** Where the point sits: in the selected method, or in the private helper the host moved its body into. */
    private static Point point(ClassNode hostClass, MethodNode selected, AnnotationNode at, Function<String, ClassNode> hostCode) {
        List<AbstractInsnNode> matches = matches(selected, at);
        if (matches == null) return null;
        boolean followed = matches.isEmpty();
        MethodNode holder = selected;
        if (followed) {
            // NeoForge 26.4.1 kept SoundEngine.play for its sound event and moved the vanilla body into playWithoutEvent.
            holder = soleDelegate(hostClass, selected, hostCode);
            matches = holder == null ? null : matches(holder, at);
            if (matches == null) return null;
        }
        // The ordinal counts the matches in the method that holds them.
        if (value(at, "ordinal") instanceof Integer ordinal && ordinal >= 0) {
            matches = ordinal < matches.size() ? List.of(matches.get(ordinal)) : List.of();
        }
        return matches.isEmpty() ? null : new Point(holder, matches, followed);
    }

    /** Every instruction in {@code method} the point's target names, or null when the target cannot be read. */
    private static List<AbstractInsnNode> matches(MethodNode method, AnnotationNode at) {
        String target = (String) value(at, "target");
        String owner = target.substring(1, target.indexOf(';'));
        String member = target.substring(target.indexOf(';') + 1);
        boolean field = "FIELD".equals(value(at, "value"));
        int split = field ? member.indexOf(':') : member.indexOf('(');
        if (split <= 0 || method.instructions == null) return null;
        String name = member.substring(0, split);
        String desc = member.substring(field ? split + 1 : split);
        Object opcode = value(at, "opcode");
        List<AbstractInsnNode> found = new ArrayList<>();
        for (AbstractInsnNode insn : method.instructions) {
            boolean matches = field
                    ? insn instanceof FieldInsnNode f && f.owner.equals(owner) && f.name.equals(name) && f.desc.equals(desc)
                            && (!(opcode instanceof Integer op) || f.getOpcode() == op)
                    : insn instanceof MethodInsnNode m && m.owner.equals(owner) && m.name.equals(name) && m.desc.equals(desc);
            if (matches) found.add(insn);
        }
        return found;
    }

    /** The private helper {@code method} hands its whole body to, or null. */
    private static MethodNode soleDelegate(ClassNode hostClass, MethodNode method, Function<String, ClassNode> hostCode) {
        // A constructor's or initializer's point never moves into a helper this way.
        if (method.name.startsWith("<")) return null;
        // The method makes one call of its own shape, passing its own arguments and returning the result.
        MethodInsnNode call = null;
        for (AbstractInsnNode insn : method.instructions) {
            if (insn instanceof MethodInsnNode m && m.owner.equals(hostClass.name) && m.desc.equals(method.desc)
                    && !m.name.equals(method.name)) {
                if (call != null) return null;
                call = m;
            }
        }
        if (call == null || !passesOwnArguments(method, call) || !returnsResult(method, call)) return null;
        // The helper is private, and static exactly when the method is.
        MethodNode helper = null;
        for (MethodNode candidate : hostClass.methods) {
            if (candidate.name.equals(call.name) && candidate.desc.equals(call.desc)) helper = candidate;
        }
        if (helper == null || (helper.access & Opcodes.ACC_PRIVATE) == 0
                || (helper.access & Opcodes.ACC_STATIC) != (method.access & Opcodes.ACC_STATIC)) {
            return null;
        }
        // Another caller would run the handler where the old point never was.
        int calls = callSites(hostClass, hostClass, helper);
        for (String member : hostClass.nestMembers == null ? List.<String>of() : hostClass.nestMembers) {
            ClassNode nested = hostCode.apply(member);
            if (nested == null) return null;
            calls += callSites(nested, hostClass, helper);
        }
        return calls == 1 ? helper : null;
    }

    /** Whether the call's receiver and arguments are loaded straight from the method's own argument slots, in order. */
    private static boolean passesOwnArguments(MethodNode method, MethodInsnNode call) {
        List<Type> loaded = new ArrayList<>();
        // The receiver is slot 0 of an instance method.
        if ((method.access & Opcodes.ACC_STATIC) == 0) loaded.add(Type.getObjectType("java/lang/Object"));
        loaded.addAll(Arrays.asList(Type.getArgumentTypes(method.desc)));
        int[] slots = slots(loaded.toArray(Type[]::new), 0);
        // Walk back from the last argument to the first; each must be a plain load of its own slot.
        AbstractInsnNode previous = previousReal(call);
        for (int i = loaded.size() - 1; i >= 0; i--) {
            if (!(previous instanceof VarInsnNode load) || load.var != slots[i]
                    || load.getOpcode() != loaded.get(i).getOpcode(Opcodes.ILOAD)) {
                return false;
            }
            previous = previousReal(previous);
        }
        return true;
    }

    /** Whether the instruction right after the call returns its result from the method. */
    private static boolean returnsResult(MethodNode method, MethodInsnNode call) {
        AbstractInsnNode next = call.getNext();
        while (next != null && next.getOpcode() < 0) next = next.getNext();
        return next != null && next.getOpcode() == Type.getReturnType(method.desc).getOpcode(Opcodes.IRETURN);
    }

    private static AbstractInsnNode previousReal(AbstractInsnNode insn) {
        AbstractInsnNode previous = insn.getPrevious();
        while (previous != null && previous.getOpcode() < 0) previous = previous.getPrevious();
        return previous;
    }

    /** How many calls and method handles in {@code caller}'s methods name {@code owner}'s {@code method}. */
    private static int callSites(ClassNode caller, ClassNode owner, MethodNode method) {
        int count = 0;
        for (MethodNode code : caller.methods) {
            if (code.instructions == null) continue;
            for (AbstractInsnNode insn : code.instructions) {
                if (insn instanceof MethodInsnNode m && m.owner.equals(owner.name) && m.name.equals(method.name)
                        && m.desc.equals(method.desc)) {
                    count++;
                } else if (insn instanceof InvokeDynamicInsnNode indy) {
                    for (Object arg : indy.bsmArgs) {
                        if (arg instanceof Handle h && h.getOwner().equals(owner.name) && h.getName().equals(method.name)
                                && h.getDesc().equals(method.desc)) {
                            count++;
                        }
                    }
                }
            }
        }
        return count;
    }

    // ---- the locals the host offers ------------------------------------------------------------

    /** The types of the table's locals live at {@code site} after the arguments, in slot order, or null. */
    private static List<Type> availableLocals(MethodNode method, AbstractInsnNode site, boolean isStatic, Type[] args,
            boolean everyLive) {
        // Without a local variable table nothing proves what a slot holds.
        if (method.localVariables == null || method.localVariables.isEmpty()) return null;
        int first = isStatic ? 0 : 1;
        for (Type arg : args) first += arg.getSize();
        int at = method.instructions.indexOf(site);
        // Two entries live in one slot at the site would make its type a guess.
        LocalVariableNode[] bySlot = new LocalVariableNode[Math.max(method.maxLocals, first) + 2];
        for (LocalVariableNode local : method.localVariables) {
            if (local.index < first || local.index >= bySlot.length) continue;
            int start = method.instructions.indexOf(local.start);
            int end = method.instructions.indexOf(local.end);
            if (start > at || end <= at) continue;
            if (bySlot[local.index] != null) return null;
            bySlot[local.index] = local;
        }
        List<Type> types = new ArrayList<>();
        for (int slot = first; slot < bySlot.length; ) {
            LocalVariableNode local = bySlot[slot];
            if (local == null) {
                // Mixin also captures locals the table does not name, such as a for-each loop's iterator, from the
                // frames. The list stops at the first such slot, so a capture that starts at or crosses one is left alone.
                if (!everyLive) break;
                slot++;
                continue;
            }
            Type type = Type.getType(local.desc);
            types.add(type);
            slot += type.getSize();
        }
        return types;
    }

    /** The new position of each captured local, or null unless exactly one order is proven. */
    private static int[] newOrder(List<Type> captured, List<Type> available, List<Type> live) {
        // The host's first locals hold the same types as the capture, in some order.
        int n = captured.size();
        if (available.size() < n) return null;
        List<Type> prefix = available.subList(0, n);
        List<Type> sortedCaptured = sortedDescriptors(captured);
        if (!sortedCaptured.equals(sortedDescriptors(prefix))) return null;
        // A local that stays put keeps its type, and no two captures take one position.
        int[] order = new int[n];
        boolean[] taken = new boolean[n];
        for (int k = 0; k < n; k++) {
            if (captured.get(k).equals(prefix.get(k))) {
                order[k] = k;
            } else {
                // Only a type that cannot be confused with another local may move.
                if (count(captured, captured.get(k)) != 1 || count(live, captured.get(k)) != 1) return null;
                order[k] = prefix.indexOf(captured.get(k));
            }
            if (taken[order[k]]) return null;
            taken[order[k]] = true;
        }
        return order;
    }

    private static List<Type> sortedDescriptors(List<Type> types) {
        List<Type> sorted = new ArrayList<>(types);
        sorted.sort((a, b) -> a.getDescriptor().compareTo(b.getDescriptor()));
        return sorted;
    }

    private static int count(List<Type> types, Type type) {
        int count = 0;
        for (Type t : types) if (t.equals(type)) count++;
        return count;
    }

    private static boolean isIdentity(int[] order) {
        for (int i = 0; i < order.length; i++) if (order[i] != i) return false;
        return true;
    }

    // ---- rewriting the handler -----------------------------------------------------------------

    /** The handler's descriptor once its captures take {@code order} and its callback becomes {@code callback}. */
    private static String newDescriptor(MethodNode handler, int capturedFrom, int[] order, int callbackIndex, Type callback) {
        Type[] args = Type.getArgumentTypes(handler.desc);
        Type[] changed = args.clone();
        for (int k = 0; k < order.length; k++) changed[capturedFrom + order[k]] = args[capturedFrom + k];
        changed[callbackIndex] = callback;
        return Type.getMethodDescriptor(Type.getReturnType(handler.desc), changed);
    }

    /** Whether no method of the mixin calls the handler or already has its name and {@code newDesc}. */
    private static boolean descriptorFree(ClassNode mixin, MethodNode handler, String newDesc) {
        for (MethodNode method : mixin.methods) {
            if (method != handler && method.name.equals(handler.name) && method.desc.equals(newDesc)) return false;
            for (AbstractInsnNode insn : method.instructions) {
                if (insn instanceof MethodInsnNode m && m.owner.equals(mixin.name) && m.name.equals(handler.name)
                        && m.desc.equals(handler.desc)) {
                    return false;
                }
            }
        }
        return true;
    }

    /** Moves each captured parameter to its new position and every use of its slot with it, or returns false. */
    private static boolean reorder(MethodNode handler, int capturedFrom, int[] order) {
        Type[] args = Type.getArgumentTypes(handler.desc);
        Type[] reordered = args.clone();
        for (int k = 0; k < order.length; k++) reordered[capturedFrom + order[k]] = args[capturedFrom + k];
        String newDesc = Type.getMethodDescriptor(Type.getReturnType(handler.desc), reordered);
        int[] slotMap = slotMap(handler, args, reordered, capturedFrom, order);
        if (!reorderFrames(handler, args, capturedFrom, order)) return false;
        for (AbstractInsnNode insn : handler.instructions) {
            if (insn instanceof VarInsnNode var) var.var = slotMap[var.var];
            else if (insn instanceof IincInsnNode iinc) iinc.var = slotMap[iinc.var];
        }
        if (handler.localVariables != null) {
            for (LocalVariableNode local : handler.localVariables) local.index = slotMap[local.index];
        }
        if (handler.parameters != null && handler.parameters.size() == args.length) {
            List<ParameterNode> names = new ArrayList<>(handler.parameters);
            for (int k = 0; k < order.length; k++) names.set(capturedFrom + order[k], handler.parameters.get(capturedFrom + k));
            handler.parameters = names;
        }
        handler.desc = newDesc;
        // The generic signature lists the old order; Mixin reads only the descriptor.
        handler.signature = null;
        return true;
    }

    /** Each old local slot's new slot: a captured parameter's slots follow it to its new position, every other slot stays. */
    private static int[] slotMap(MethodNode handler, Type[] oldArgs, Type[] newArgs, int capturedFrom, int[] order) {
        int base = (handler.access & Opcodes.ACC_STATIC) != 0 ? 0 : 1;
        int[] map = new int[Math.max(handler.maxLocals, Type.getArgumentsAndReturnSizes(handler.desc) >> 2) + 1];
        for (int i = 0; i < map.length; i++) map[i] = i;
        int[] oldSlots = slots(oldArgs, base);
        int[] newSlots = slots(newArgs, base);
        for (int k = 0; k < order.length; k++) {
            int from = capturedFrom + k;
            int to = capturedFrom + order[k];
            for (int w = 0; w < oldArgs[from].getSize(); w++) map[oldSlots[from] + w] = newSlots[to] + w;
        }
        return map;
    }

    private static int[] slots(Type[] args, int base) {
        int[] slots = new int[args.length];
        int slot = base;
        for (int i = 0; i < args.length; i++) {
            slots[i] = slot;
            slot += args[i].getSize();
        }
        return slots;
    }

    /** Moves the captured entries of each full frame, which lists one entry per parameter; false, changing nothing, for a frame it cannot read. */
    private static boolean reorderFrames(MethodNode handler, Type[] args, int capturedFrom, int[] order) {
        int base = (handler.access & Opcodes.ACC_STATIC) != 0 ? 0 : 1;
        List<FrameNode> full = new ArrayList<>();
        for (AbstractInsnNode insn : handler.instructions) {
            if (!(insn instanceof FrameNode frame) || (frame.type != Opcodes.F_FULL && frame.type != Opcodes.F_NEW)) continue;
            if (frame.local == null || frame.local.size() < base + args.length) return false;
            for (int k = 0; k < order.length; k++) {
                if (!frameType(args[capturedFrom + k]).equals(frame.local.get(base + capturedFrom + k))) return false;
            }
            full.add(frame);
        }
        // Every frame reads as expected, so each can now move its entries.
        for (FrameNode frame : full) {
            List<Object> locals = new ArrayList<>(frame.local);
            for (int k = 0; k < order.length; k++) {
                locals.set(base + capturedFrom + order[k], frame.local.get(base + capturedFrom + k));
            }
            frame.local = locals;
        }
        return true;
    }

    /** Whether every full frame lists the parameter at {@code index} as {@code type}. */
    private static boolean framesHold(MethodNode handler, int index, Type type) {
        int entry = ((handler.access & Opcodes.ACC_STATIC) != 0 ? 0 : 1) + index;
        for (AbstractInsnNode insn : handler.instructions) {
            if (!(insn instanceof FrameNode frame) || (frame.type != Opcodes.F_FULL && frame.type != Opcodes.F_NEW)) continue;
            boolean listed = frame.local != null && frame.local.size() > entry;
            if (!listed || !frameType(type).equals(frame.local.get(entry))) return false;
        }
        return true;
    }

    /** Gives the unread callback parameter at {@code index} the type {@code callback}. */
    private static void retypeCallback(MethodNode handler, int index, int slot, Type callback) {
        Type[] args = Type.getArgumentTypes(handler.desc);
        args[index] = callback;
        handler.desc = Type.getMethodDescriptor(Type.getReturnType(handler.desc), args);
        handler.signature = null;
        // Full frames list each parameter, so they name the new type as the descriptor does.
        int entry = ((handler.access & Opcodes.ACC_STATIC) != 0 ? 0 : 1) + index;
        for (AbstractInsnNode insn : handler.instructions) {
            if (insn instanceof FrameNode frame && (frame.type == Opcodes.F_FULL || frame.type == Opcodes.F_NEW)) {
                List<Object> locals = new ArrayList<>(frame.local);
                locals.set(entry, callback.getInternalName());
                frame.local = locals;
            }
        }
        if (handler.localVariables != null) {
            for (LocalVariableNode local : handler.localVariables) {
                if (local.index != slot) continue;
                local.desc = callback.getDescriptor();
                local.signature = null;
            }
        }
    }

    private static Object frameType(Type type) {
        return switch (type.getSort()) {
            case Type.BOOLEAN, Type.BYTE, Type.CHAR, Type.SHORT, Type.INT -> Opcodes.INTEGER;
            case Type.FLOAT -> Opcodes.FLOAT;
            case Type.LONG -> Opcodes.LONG;
            case Type.DOUBLE -> Opcodes.DOUBLE;
            default -> type.getInternalName();
        };
    }

    // ---- annotation helpers --------------------------------------------------------------------

    private static boolean isCallback(Type type) {
        return type.getSort() == Type.OBJECT
                && (CALLBACK_INFO.equals(type.getInternalName()) || CALLBACK_INFO_RETURNABLE.equals(type.getInternalName()));
    }

    private static boolean hasParameterAnnotations(MethodNode handler) {
        for (List<AnnotationNode>[] table : Arrays.asList(handler.visibleParameterAnnotations, handler.invisibleParameterAnnotations)) {
            if (table == null) continue;
            for (List<AnnotationNode> annotations : table) if (annotations != null && !annotations.isEmpty()) return true;
        }
        return false;
    }

    private static AnnotationNode annotation(MethodNode method, String desc) {
        for (List<AnnotationNode> list : Arrays.asList(method.visibleAnnotations, method.invisibleAnnotations)) {
            if (list == null) continue;
            for (AnnotationNode annotation : list) if (desc.equals(annotation.desc)) return annotation;
        }
        return null;
    }

    private static Object value(AnnotationNode annotation, String key) {
        if (annotation.values == null) return null;
        for (int i = 0; i + 1 < annotation.values.size(); i += 2) {
            if (key.equals(annotation.values.get(i))) return annotation.values.get(i + 1);
        }
        return null;
    }

    private static void put(AnnotationNode annotation, String key, Object newValue) {
        for (int i = 0; i + 1 < annotation.values.size(); i += 2) {
            if (key.equals(annotation.values.get(i))) {
                annotation.values.set(i + 1, newValue);
                return;
            }
        }
        annotation.values.add(key);
        annotation.values.add(newValue);
    }
}
