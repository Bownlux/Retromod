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
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.IincInsnNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.IntInsnNode;
import org.objectweb.asm.tree.LocalVariableNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;
import org.objectweb.asm.tree.VarInsnNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.IntPredicate;

/** Retypes a mixin handler whose target or call lost a parameter the game still holds elsewhere, and fills that copy itself. */
public final class MixinSuppliedArguments {

    private static final Logger LOGGER = LoggerFactory.getLogger("retromod-mixin");
    private static final String INJECT = "Lorg/spongepowered/asm/mixin/injection/Inject;";
    private static final String MODIFY_VARIABLE = "Lorg/spongepowered/asm/mixin/injection/ModifyVariable;";
    private static final String WRAP_WITH_CONDITION = "Lcom/llamalad7/mixinextras/injector/WrapWithCondition;";
    private static final String WRAP_WITH_CONDITION_V2 = "Lcom/llamalad7/mixinextras/injector/v2/WrapWithCondition;";
    private static final String WRAP_METHOD = "Lcom/llamalad7/mixinextras/injector/wrapmethod/WrapMethod;";
    private static final String OPERATION = "com/llamalad7/mixinextras/injector/wrapoperation/Operation";
    private static final String OPERATION_CALL = "([Ljava/lang/Object;)Ljava/lang/Object;";
    private static final String CALLBACK = "org/spongepowered/asm/mixin/injection/callback/CallbackInfo";
    private static final String CALLBACK_RETURNABLE = "org/spongepowered/asm/mixin/injection/callback/CallbackInfoReturnable";
    private static final String LOCAL = "Lcom/llamalad7/mixinextras/sugar/Local;";
    private static final String GENERIC_REF = "Lcom/llamalad7/mixinextras/sugar/ref/LocalRef;";
    private static final String MINECRAFT = "net/minecraft/client/Minecraft";

    /**
     * A parameter type the host dropped from methods of these owners, and the host call that gives the same value. 26.4's
     * HUD and contextual bars stopped taking the frame's {@code DeltaTracker}; 26.3 passed them Minecraft's own timer,
     * which {@code Minecraft.getInstance().getDeltaTracker()} still returns. The level renderer's {@code render} lost it
     * too; 26.1's {@code renderLevel} took the timer that Minecraft passed to {@code GameRenderer.render}.
     */
    record Supply(String type, List<String> owners, String[][] calls) {}

    static final List<Supply> SUPPLIES = List.of(new Supply("Lnet/minecraft/client/DeltaTracker;",
            List.of("net/minecraft/client/gui/Hud", "net/minecraft/client/gui/contextualbar/",
                    "net/minecraft/client/renderer/LevelRenderer"),
            new String[][] {{MINECRAFT, "getInstance", "()L" + MINECRAFT + ";", "static"},
                    {MINECRAFT, "getDeltaTracker", "()Lnet/minecraft/client/DeltaTracker;", "virtual"}}));

    /**
     * 26.4's GUI methods ({@code extractRenderState}, {@code extractBackground}, {@code extractWidgetRenderState},
     * {@code extractContents} and the rest) dropped the mouse position and partial tick that followed the extractor, which
     * now carries them: {@code mouseX()}, {@code mouseY()} and {@code partialTicks()} give what 26.3 passed.
     */
    static final String EXTRACTOR = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;";
    private static final String[][] EXTRACTOR_GETTERS = {{"mouseX", "()I"}, {"mouseY", "()I"}, {"partialTicks", "()F"}};
    private static final Type[] MOUSE_AND_TICK = {Type.INT_TYPE, Type.INT_TYPE, Type.FLOAT_TYPE};
    // Methods that took the partial tick alone after the extractor: 26.3's extractBackground passed its own to the panorama.
    private static final List<String> LONE_TICK_METHODS = List.of("extractPanorama");

    /**
     * A parameter the host retyped, and the call that turns the new argument back into what 26.3 passed. 26.4's biome
     * sources report debug lines to a {@code BiConsumer} of name and value where 26.3 handed them a list to append to;
     * {@code LegacyBiomeDebugLines} is that list, forwarding each line to the callback. With {@code receiver}, the call
     * takes the target instance before the new argument, so only an instance method's entry sets it.
     */
    record Adapt(String ownerPrefix, String method, String oldType, String newType, String[] call, boolean receiver) {
        Adapt(String ownerPrefix, String method, String oldType, String newType, String[] call) {
            this(ownerPrefix, method, oldType, newType, call, false);
        }
    }

    private static final String LEGACY_FUEL_VALUES = "com/retromod/loaderapi/fabric/v26/content/shared/LegacyFuelValues";

    static final List<Adapt> ADAPTS = List.of(new Adapt("net/minecraft/world/level/biome/", "addDebugInfo",
            "Ljava/util/List;", "Ljava/util/function/BiConsumer;",
            new String[] {"com/retromod/legacyapi/minecraft/world/level/biome/LegacyBiomeDebugLines", "of",
                    "(Ljava/util/function/BiConsumer;)Ljava/util/List;", "static"}),
            // 26.3's tooltip flag put a gap after the first line; 26.4 takes how many lines come before the gap, 0 for none,
            // and draws 26.3's gap for 1. The sign of the count is the old flag.
            new Adapt("net/minecraft/client/gui/GuiGraphicsExtractor", "tooltip", "Z", "I",
                    new String[] {"java/lang/Integer", "signum", "(I)I", "static"}),
            // 26.4's pipeline cache files each compiled pipeline under a key of the pipeline and its render pass subpass.
            new Adapt("com/mojang/blaze3d/pipeline/PipelineCache", "insert", "Lcom/mojang/blaze3d/pipeline/RenderPipeline;",
                    "Lcom/mojang/blaze3d/pipeline/PipelineCache$Key;",
                    new String[] {"com/mojang/blaze3d/pipeline/PipelineCache$Key", "pipeline",
                            "()Lcom/mojang/blaze3d/pipeline/RenderPipeline;", "virtual"}),
            // A furnace asks its server level for a burn time now, which 26.4 works out with the furnace's own block, so a
            // blast furnace or smoker gets its faster time. A Fabric mod's fuel table is the loader API stand-in, bound
            // here to the furnace (the handler's receiver) and its level, so its reads match the host's own.
            new Adapt("net/minecraft/world/level/block/entity/AbstractFurnaceBlockEntity", "getBurnDuration",
                    "L" + LEGACY_FUEL_VALUES + ";", "Lnet/minecraft/server/level/ServerLevel;",
                    new String[] {"com/retromod/loaderapi/fabric/v26/content/LegacyFuelTables", "furnaceFuelValues",
                            "(Ljava/lang/Object;Ljava/lang/Object;)L" + LEGACY_FUEL_VALUES + ";", "static"}, true));

    /**
     * How one dropped parameter is filled: host calls, after loading the kept parameter {@code from} when it is not -1. A
     * parameter with {@code keptAs} stays in the handler with that new type, and the calls convert it back; with
     * {@code receiver}, they take the handler's receiver first.
     */
    record Drop(Type type, int from, String[][] calls, Type keptAs, boolean receiver) {
        Drop(Type type, int from, String[][] calls) {
            this(type, from, calls, null, false);
        }
    }

    private MixinSuppliedArguments() {}

    /** Returns the class with every handler it could retype, or the same bytes when none applies. */
    public static byte[] apply(byte[] classBytes, FuzzyMethodResolver host) {
        return apply(classBytes, host, null);
    }

    /** As above; when {@code links} finds something the mixin's code would fail to load, the mixin stays as it was. */
    static byte[] apply(byte[] classBytes, FuzzyMethodResolver host, MixinLinkCheck links) {
        if (classBytes == null || host == null || !host.isIndexed()) return classBytes;
        ClassNode outline = new ClassNode();
        new ClassReader(classBytes).accept(outline, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        String target = (outline.access & Opcodes.ACC_INTERFACE) != 0 ? null : MixinHostDriftRepair.soleRemappedTarget(outline);
        if (target == null || !host.hasClass(target)) return classBytes;
        // Only a host whose extractor carries the frame's values (26.4 and newer) dropped these parameters.
        if (!extractorCarriesMouse(host)) return classBytes;
        ClassNode classNode = new ClassNode();
        new ClassReader(classBytes).accept(classNode, 0);
        int retyped = 0;
        for (MethodNode handler : classNode.methods) {
            boolean method = retype(handler, target, host);
            if (followCall(handler, host) || method) retyped++;
        }
        if (retyped == 0) return classBytes;
        // The retyped handler lets the whole mixin apply, so its code must link on the host or it stays inert as before.
        String missing = links == null ? null : links.firstMissing(classNode, null);
        if (missing != null) {
            LOGGER.debug(RetromodLog.DETAIL, "Left the handlers of the Mixin {} as they were, so Mixin still skips it: "
                    + "its code needs {}", classNode.name, missing);
            return classBytes;
        }
        // The prologue stores a new local, so the frames are computed again.
        ClassWriter writer = new com.retromod.util.SafeClassWriter(ClassWriter.COMPUTE_FRAMES);
        classNode.accept(writer);
        return writer.toByteArray();
    }

    private static boolean extractorCarriesMouse(FuzzyMethodResolver host) {
        String owner = EXTRACTOR.substring(1, EXTRACTOR.length() - 1);
        return Arrays.stream(EXTRACTOR_GETTERS).allMatch(getter -> host.hasMethod(owner, getter[0], getter[1]));
    }

    private static List<Supply> suppliesFor(String target, FuzzyMethodResolver host) {
        List<Supply> found = new ArrayList<>();
        for (Supply supply : SUPPLIES) {
            boolean owned = supply.owners().stream().anyMatch(owner -> owner.endsWith("/") ? target.startsWith(owner) : target.equals(owner));
            boolean callable = Arrays.stream(supply.calls()).allMatch(call -> host.hasMethod(call[0], call[1], call[2]));
            if (owned && callable) found.add(supply);
        }
        return found;
    }

    /** Retypes one handler when its target dropped only suppliable parameters and nothing else about the layout changed. */
    static boolean retype(MethodNode handler, String target, FuzzyMethodResolver host) {
        AnnotationNode modify = annotation(handler, MODIFY_VARIABLE);
        if (modify != null) return retypeModifyVariable(handler, modify, target, host);
        AnnotationNode wrap = annotation(handler, WRAP_METHOD);
        if (wrap != null) return retypeWrapMethod(handler, wrap, target, host);
        AnnotationNode inject = annotation(handler, INJECT);
        if (inject == null || value(inject, "locals") != null) return false;
        FuzzyMethodResolver.MethodInfo live = soleLive(inject, target, host);
        if (live == null || (live.access() & Opcodes.ACC_STATIC) != (handler.access & Opcodes.ACC_STATIC)) return false;
        Type[] args = Type.getArgumentTypes(handler.desc);
        int callback = callbackIndex(args);
        if (callback < 0 || !fitsCallback(args[callback], Type.getReturnType(live.descriptor()))) return false;
        int[] argSlots = slots(args, (handler.access & Opcodes.ACC_STATIC) != 0 ? 0 : 1);
        Map<Integer, Drop> dropped = drops(args, 0, callback, Type.getArgumentTypes(live.descriptor()), target, live.name(), host,
                i -> readsSlot(handler, argSlots[i]));
        if (dropped == null || !sugarStaysValid(handler, args, callback + 1, dropped)) return false;
        applyDrops(handler, dropped);
        // The selector names the live method exactly, so Mixin picks it and nothing else.
        put(inject, "method", new ArrayList<>(List.of(live.name() + live.descriptor())));
        return true;
    }

    /** Retypes a {@code @ModifyVariable} handler the same way, as hooks on NeoForge's tooltip overload need. */
    private static boolean retypeModifyVariable(MethodNode handler, AnnotationNode modify, String target, FuzzyMethodResolver host) {
        FuzzyMethodResolver.MethodInfo live = soleLive(modify, target, host);
        if (live == null || live.name().equals("<init>") || (live.access() & Opcodes.ACC_STATIC) != (handler.access & Opcodes.ACC_STATIC)
                || MixinHandlerResignature.hasUnsafeParamAnnotations(handler)) {
            return false;
        }
        // The handler takes the variable, then optionally every target argument, converted or filled as an @Inject's are.
        Type[] args = Type.getArgumentTypes(handler.desc);
        if (args.length == 0 || !Type.getReturnType(handler.desc).equals(args[0])) return false;
        String selector = (String) ((List<?>) value(modify, "method")).get(0);
        int paren = selector.indexOf('(');
        if (paren < 0) return false;
        String oldDesc = selector.substring(paren);
        // Only a retype an ADAPTS entry lists keeps the target's meaning, even when the handler captures no argument.
        if (!onlyAdapted(target, live.name(), oldDesc, live.descriptor())) return false;
        // Mixin picks the variable by its type among the target's, so a retype that touches that type could pick another one.
        if (retypes(Type.getArgumentTypes(oldDesc), Type.getArgumentTypes(live.descriptor()), args[0])) return false;
        if (args.length > 1) {
            int[] argSlots = slots(args, (handler.access & Opcodes.ACC_STATIC) != 0 ? 0 : 1);
            Map<Integer, Drop> dropped = drops(args, 1, args.length, Type.getArgumentTypes(live.descriptor()), target, live.name(),
                    host, i -> readsSlot(handler, argSlots[i]));
            if (dropped == null) return false;
            applyDrops(handler, dropped);
        }
        put(modify, "method", new ArrayList<>(List.of(live.name() + live.descriptor())));
        return true;
    }

    /** Retypes a {@code @WrapMethod} handler whose target dropped suppliable parameters. */
    private static boolean retypeWrapMethod(MethodNode handler, AnnotationNode wrap, String target, FuzzyMethodResolver host) {
        FuzzyMethodResolver.MethodInfo live = wrappedMethod(wrap, target, host);
        if (live == null || (live.access() & Opcodes.ACC_STATIC) != (handler.access & Opcodes.ACC_STATIC)
                || MixinHandlerResignature.hasUnsafeParamAnnotations(handler)) {
            return false;
        }
        Type[] args = Type.getArgumentTypes(handler.desc);
        int captures = args.length - 1;
        if (captures < 1 || !args[captures].getInternalName().equals(OPERATION)
                || !Type.getReturnType(handler.desc).equals(Type.getReturnType(live.descriptor()))) {
            return false;
        }
        int[] argSlots = slots(args, (handler.access & Opcodes.ACC_STATIC) != 0 ? 0 : 1);
        Map<Integer, Drop> dropped = drops(args, 0, captures, Type.getArgumentTypes(live.descriptor()), target, live.name(), host,
                i -> readsSlot(handler, argSlots[i]));
        if (dropped == null) return false;
        for (Map.Entry<Integer, Drop> drop : dropped.entrySet()) {
            // A converted argument, or one the handler replaced before passing it on, is not the value the host now uses.
            if (drop.getValue().keptAs() != null || storesSlot(handler, argSlots[drop.getKey()])) return false;
        }
        // The handler passes its arguments on to the original in an array, so each dropped one also leaves that array.
        List<List<List<AbstractInsnNode>>> forwarded = forwardedArrays(handler, argSlots, captures);
        if (forwarded == null) return false;
        for (List<List<AbstractInsnNode>> elements : forwarded) leaveOut(handler, elements, dropped.keySet());
        // A dropped argument the handler still reads elsewhere gets its supplied copy from the prologue.
        applyDrops(handler, dropped);
        put(wrap, "method", new ArrayList<>(List.of(live.name() + live.descriptor())));
        return true;
    }

    /** The one target method a lone selector names, by name and descriptor or by a name only one method has; null otherwise. */
    private static FuzzyMethodResolver.MethodInfo wrappedMethod(AnnotationNode wrap, String target, FuzzyMethodResolver host) {
        if (!(value(wrap, "method") instanceof List<?> selectors) || selectors.size() != 1
                || !(selectors.get(0) instanceof String selector)) {
            return null;
        }
        int paren = selector.indexOf('(');
        String name = paren < 0 ? selector : selector.substring(0, paren);
        String desc = paren < 0 ? null : selector.substring(paren);
        if (name.isEmpty() || name.startsWith("<") || name.contains(";") || name.contains("*")) return null;
        FuzzyMethodResolver.MethodInfo found = null;
        for (FuzzyMethodResolver.MethodInfo method : host.getDeclaredMethods(target)) {
            if (!method.name().equals(name) || (desc != null && !method.descriptor().equals(desc))) continue;
            if (found != null) return null;
            found = method;
        }
        return found;
    }

    /** The size and per-argument store instructions of each array the handler passes to {@code Operation.call}, or null. */
    private static List<List<List<AbstractInsnNode>>> forwardedArrays(MethodNode handler, int[] argSlots, int captures) {
        List<List<List<AbstractInsnNode>>> arrays = new ArrayList<>();
        for (AbstractInsnNode insn : handler.instructions) {
            if (!(insn instanceof MethodInsnNode call) || !call.owner.equals(OPERATION) || !call.name.equals("call")
                    || !call.desc.equals(OPERATION_CALL)) {
                continue;
            }
            // One call whose array is built any other way leaves the whole handler as it was.
            List<List<AbstractInsnNode>> elements = arrayBefore(call, argSlots, captures);
            if (elements == null) return null;
            arrays.add(elements);
        }
        return arrays;
    }

    /** The array built right before {@code call}, as javac writes {@code original.call(a, b)}, or null for any other shape. */
    private static List<List<AbstractInsnNode>> arrayBefore(MethodInsnNode call, int[] argSlots, int captures) {
        // Back from the call to its anewarray: one dup, index, load, optional boxing and aastore per argument.
        AbstractInsnNode insn = previousReal(call);
        List<List<AbstractInsnNode>> elements = new ArrayList<>();
        for (int k = captures - 1; k >= 0; k--) {
            List<AbstractInsnNode> element = new ArrayList<>();
            if (insn == null || insn.getOpcode() != Opcodes.AASTORE) return null;
            element.add(0, insn);
            insn = previousReal(insn);
            if (insn instanceof MethodInsnNode box && box.getOpcode() == Opcodes.INVOKESTATIC && box.name.equals("valueOf")) {
                element.add(0, insn);
                insn = previousReal(insn);
            }
            if (!(insn instanceof VarInsnNode load) || load.var != argSlots[k]) return null;
            element.add(0, insn);
            insn = previousReal(insn);
            if (intConstant(insn) != k) return null;
            element.add(0, insn);
            insn = previousReal(insn);
            if (insn == null || insn.getOpcode() != Opcodes.DUP) return null;
            element.add(0, insn);
            elements.add(0, element);
            insn = previousReal(insn);
        }
        if (!(insn instanceof TypeInsnNode array) || array.getOpcode() != Opcodes.ANEWARRAY || !array.desc.equals("java/lang/Object")) {
            return null;
        }
        AbstractInsnNode size = previousReal(insn);
        if (intConstant(size) != captures) return null;
        elements.add(0, List.of(size));
        return elements;
    }

    /** Removes the dropped arguments' elements from one forwarded array and numbers the rest and the size again. */
    private static void leaveOut(MethodNode handler, List<List<AbstractInsnNode>> elements, java.util.Set<Integer> dropped) {
        int index = 0;
        for (int k = 0; k + 1 < elements.size(); k++) {
            List<AbstractInsnNode> element = elements.get(k + 1);
            if (dropped.contains(k)) {
                for (AbstractInsnNode insn : element) handler.instructions.remove(insn);
            } else {
                handler.instructions.set(element.get(1), pushInt(index++));
            }
        }
        handler.instructions.set(elements.get(0).get(0), pushInt(index));
    }

    private static boolean storesSlot(MethodNode method, int slot) {
        for (AbstractInsnNode insn : method.instructions) {
            if (insn instanceof VarInsnNode var && var.var == slot && var.getOpcode() >= Opcodes.ISTORE
                    && var.getOpcode() <= Opcodes.ASTORE) {
                return true;
            }
            if (insn instanceof IincInsnNode inc && inc.var == slot) return true;
        }
        return false;
    }

    private static AbstractInsnNode previousReal(AbstractInsnNode insn) {
        AbstractInsnNode previous = insn.getPrevious();
        while (previous != null && previous.getOpcode() < 0) previous = previous.getPrevious();
        return previous;
    }

    /** The value an int constant instruction pushes, or -1 for any other instruction. */
    private static int intConstant(AbstractInsnNode insn) {
        if (insn == null) return -1;
        int op = insn.getOpcode();
        if (op >= Opcodes.ICONST_0 && op <= Opcodes.ICONST_5) return op - Opcodes.ICONST_0;
        if ((op == Opcodes.BIPUSH || op == Opcodes.SIPUSH) && insn instanceof IntInsnNode push) return push.operand;
        return -1;
    }

    private static AbstractInsnNode pushInt(int value) {
        return value <= 5 ? new InsnNode(Opcodes.ICONST_0 + value) : new IntInsnNode(Opcodes.BIPUSH, value);
    }

    /** Whether the old and live argument lists differ at a parameter whose old or new type is {@code type}. */
    private static boolean retypes(Type[] oldArgs, Type[] liveArgs, Type type) {
        if (oldArgs.length != liveArgs.length) return true;
        for (int i = 0; i < oldArgs.length; i++) {
            if (!oldArgs[i].equals(liveArgs[i]) && (oldArgs[i].equals(type) || liveArgs[i].equals(type))) return true;
        }
        return false;
    }

    /** Follows an {@code @Inject} or {@code @WrapWithCondition} point on a call whose host method lost suppliable parameters. */
    static boolean followCall(MethodNode handler, FuzzyMethodResolver host) {
        AnnotationNode injector = annotation(handler, INJECT);
        boolean condition = false;
        if (injector == null) {
            injector = annotation(handler, WRAP_WITH_CONDITION);
            if (injector == null) injector = annotation(handler, WRAP_WITH_CONDITION_V2);
            condition = injector != null;
        }
        // Fabric writes the point as a list of one, other compilers as the annotation itself.
        Object point = injector == null ? null : value(injector, "at");
        if (point instanceof List<?> ats) point = ats.size() == 1 ? ats.get(0) : null;
        if (!(point instanceof AnnotationNode at) || !(value(at, "target") instanceof String target)
                || !String.valueOf(value(at, "value")).startsWith("INVOKE") || !target.startsWith("L") || !target.contains(";")) {
            return false;
        }
        String owner = target.substring(1, target.indexOf(';'));
        String rest = target.substring(target.indexOf(';') + 1);
        int paren = rest.indexOf('(');
        if (paren <= 0 || !host.hasClass(owner)) return false;
        String name = rest.substring(0, paren);
        String oldDesc = rest.substring(paren);
        if (host.hasMethod(owner, name, oldDesc)) return false;
        Type[] oldArgs = Type.getArgumentTypes(oldDesc);
        FuzzyMethodResolver.MethodInfo live = null;
        Map<Integer, Drop> callDrops = null;
        for (FuzzyMethodResolver.MethodInfo method : host.getDeclaredMethods(owner)) {
            if (!method.name().equals(name) || !Type.getReturnType(method.descriptor()).equals(Type.getReturnType(oldDesc))) continue;
            // Every argument counts as read, so only a call that lost suppliable ones is taken for the same call.
            Map<Integer, Drop> found = drops(oldArgs, 0, oldArgs.length, Type.getArgumentTypes(method.descriptor()), owner, null, host,
                    i -> true);
            if (found == null) continue;
            if (live != null) return false;
            live = method;
            callDrops = found;
        }
        if (live == null) return false;
        // A condition handler receives the call's arguments, so it loses the same parameters and fills those it reads. It
        // takes the receiver first for an instance call.
        if (condition) {
            int offset = (live.access() & Opcodes.ACC_STATIC) != 0 ? 0 : 1;
            Type[] args = Type.getArgumentTypes(handler.desc);
            if (args.length < offset + oldArgs.length) return false;
            for (int i = 0; i < oldArgs.length; i++) if (!args[offset + i].equals(oldArgs[i])) return false;
            Map<Integer, Drop> dropped = new HashMap<>();
            for (Map.Entry<Integer, Drop> drop : callDrops.entrySet()) {
                Drop d = drop.getValue();
                dropped.put(drop.getKey() + offset, new Drop(d.type(), d.from() < 0 ? -1 : d.from() + offset, d.calls(), d.keptAs(),
                        d.receiver()));
            }
            if (!sugarStaysValid(handler, args, offset + oldArgs.length, dropped)) return false;
            applyDrops(handler, dropped);
        }
        // The point names the new call.
        put(at, "target", "L" + owner + ";" + name + live.descriptor());
        return true;
    }

    /** Which of {@code captures[from, to)} the live parameters lost and how each is filled, or null when they do not fit. */
    private static Map<Integer, Drop> drops(Type[] captures, int from, int to, Type[] liveArgs, String owner, String method,
            FuzzyMethodResolver host, IntPredicate read) {
        List<Supply> supplies = suppliesFor(owner, host);
        boolean mouse = extractorCarriesMouse(host);
        Map<Integer, Drop> dropped = new HashMap<>();
        int next = 0;
        // Each capture is the next live argument, a retyped one ADAPTS converts back, the mouse and tick after a kept
        // extractor, a suppliable type the live list no longer has, or one the handler never reads.
        for (int i = from; i < to; i++) {
            if (next < liveArgs.length && captures[i].equals(liveArgs[next])) {
                next++;
                continue;
            }
            Adapt adapt = next < liveArgs.length ? adaptOf(owner, method, captures[i], liveArgs[next]) : null;
            if (adapt != null) {
                dropped.put(i, new Drop(captures[i], -1, new String[][] {adapt.call()}, liveArgs[next], adapt.receiver()));
                next++;
                continue;
            }
            if (mouse && i > from && captures[i - 1].getDescriptor().equals(EXTRACTOR) && !dropped.containsKey(i - 1)
                    && startsMouseRun(captures, i, to)) {
                for (int k = 0; k < MOUSE_AND_TICK.length; k++) {
                    String[] getter = EXTRACTOR_GETTERS[k];
                    dropped.put(i + k, new Drop(MOUSE_AND_TICK[k], i - 1, new String[][] {
                            {EXTRACTOR.substring(1, EXTRACTOR.length() - 1), getter[0], getter[1], "virtual"}}));
                }
                i += MOUSE_AND_TICK.length - 1;
                continue;
            }
            if (mouse && method != null && LONE_TICK_METHODS.contains(method) && i > from && captures[i].equals(Type.FLOAT_TYPE)
                    && captures[i - 1].getDescriptor().equals(EXTRACTOR) && !dropped.containsKey(i - 1)) {
                dropped.put(i, new Drop(Type.FLOAT_TYPE, i - 1, new String[][] {
                        {EXTRACTOR.substring(1, EXTRACTOR.length() - 1), "partialTicks", "()F", "virtual"}}));
                continue;
            }
            Supply supply = supplyOf(captures[i], supplies);
            if (supply != null && !Arrays.asList(liveArgs).contains(captures[i])) {
                dropped.put(i, new Drop(captures[i], -1, supply.calls()));
            } else if (!read.test(i)) {
                dropped.put(i, new Drop(captures[i], -1, new String[0][]));
            } else {
                return null;
            }
        }
        if (dropped.isEmpty() || next != liveArgs.length) return null;
        // When the live list fits the captures in only one order, the kept ones are certain and no read one can be mistaken.
        if (fitsOneWay(captures, from, to, liveArgs, dropped)) return dropped;
        // Otherwise a read capture may not share its type with a dropped one, since it could then be either argument.
        for (int i = from; i < to; i++) {
            if (dropped.containsKey(i) || !read.test(i)) continue;
            for (Map.Entry<Integer, Drop> drop : dropped.entrySet()) {
                if (drop.getValue().calls().length == 0 && drop.getValue().type().equals(captures[i])) return null;
            }
        }
        return dropped;
    }

    /** Whether the live arguments appear in the captures, in order, in exactly one way; supplied captures are not candidates. */
    private static boolean fitsOneWay(Type[] captures, int from, int to, Type[] liveArgs, Map<Integer, Drop> dropped) {
        // ways[j] counts the ways the first j live arguments fit the captures seen so far, capped at 2.
        long[] ways = new long[liveArgs.length + 1];
        ways[0] = 1;
        for (int i = from; i < to; i++) {
            Drop drop = dropped.get(i);
            if (drop != null && drop.keptAs() == null && drop.calls().length > 0) continue;
            Type type = drop != null && drop.keptAs() != null ? drop.keptAs() : captures[i];
            for (int j = liveArgs.length; j >= 1; j--) {
                if (liveArgs[j - 1].equals(type)) ways[j] = Math.min(2, ways[j] + ways[j - 1]);
            }
        }
        return ways[liveArgs.length] == 1;
    }

    /** Removes the dropped parameters from the handler; one it reads gets a new local the prologue fills. */
    private static void applyDrops(MethodNode handler, Map<Integer, Drop> dropped) {
        Type[] args = Type.getArgumentTypes(handler.desc);
        // Old parameter slots move down past each dropped one; a dropped one that is read gets a new local after them all.
        boolean isStatic = (handler.access & Opcodes.ACC_STATIC) != 0;
        int[] oldSlots = slots(args, isStatic ? 0 : 1);
        int oldEnd = oldSlots[args.length - 1] + args[args.length - 1].getSize();
        List<Type> newArgs = new ArrayList<>();
        Map<Integer, Integer> slotMap = new HashMap<>();
        int slot = isStatic ? 0 : 1;
        Map<Integer, Integer> retypedSlots = new HashMap<>();
        for (int i = 0; i < args.length; i++) {
            Drop drop = dropped.get(i);
            if (drop != null && drop.keptAs() == null) continue;
            Type type = drop != null ? drop.keptAs() : args[i];
            newArgs.add(type);
            slotMap.put(oldSlots[i], slot);
            if (drop != null) retypedSlots.put(i, slot);
            slot += type.getSize();
        }
        int delta = slot - oldEnd;
        int fresh = handler.maxLocals + delta;
        InsnList prologue = new InsnList();
        for (Map.Entry<Integer, Drop> entry : dropped.entrySet()) {
            int old = oldSlots[entry.getKey()];
            if (!readsSlot(handler, old)) continue;
            Drop drop = entry.getValue();
            // The kept parameter has its new slot already, since the prologue runs on the retyped handler.
            if (drop.from() >= 0) prologue.add(new VarInsnNode(Opcodes.ALOAD, slotMap.get(oldSlots[drop.from()])));
            // A call on the target instance takes it first, as the furnace's fuel table does.
            if (drop.receiver()) prologue.add(new VarInsnNode(Opcodes.ALOAD, 0));
            // A retyped parameter is converted from its own new slot.
            if (drop.keptAs() != null) {
                prologue.add(new VarInsnNode(drop.keptAs().getOpcode(Opcodes.ILOAD), retypedSlots.get(entry.getKey())));
            }
            slotMap.put(old, fresh);
            for (String[] call : drop.calls()) {
                boolean viaStatic = call[3].equals("static");
                prologue.add(new MethodInsnNode(viaStatic ? Opcodes.INVOKESTATIC : Opcodes.INVOKEVIRTUAL, call[0], call[1], call[2], false));
            }
            prologue.add(new VarInsnNode(drop.type().getOpcode(Opcodes.ISTORE), fresh));
            fresh += drop.type().getSize();
        }
        List<Integer> droppedSlots = dropped.keySet().stream().map(i -> oldSlots[i]).toList();
        remapSlots(handler, slotMap, oldEnd, delta, droppedSlots);
        handler.instructions.insert(prologue);
        dropParameterAnnotations(handler, dropped, args.length);
        handler.desc = Type.getMethodDescriptor(Type.getReturnType(handler.desc), newArgs.toArray(new Type[0]));
        handler.signature = null;
        handler.parameters = null;
        handler.maxLocals = fresh;
        handler.maxStack = Math.max(handler.maxStack, 1);
    }

    /** The one host method a lone selector names; a selector naming a method the host still has is left to Mixin. */
    private static FuzzyMethodResolver.MethodInfo soleLive(AnnotationNode inject, String target, FuzzyMethodResolver host) {
        if (!(value(inject, "method") instanceof List<?> selectors) || selectors.size() != 1
                || !(selectors.get(0) instanceof String selector)) {
            return null;
        }
        int paren = selector.indexOf('(');
        String name = paren < 0 ? selector : selector.substring(0, paren);
        if (name.equals("<init>") || name.equals("<init>*")) return soleConstructor(inject, target, paren < 0 ? null : selector.substring(paren), host);
        if (name.isEmpty() || name.contains(";") || name.contains("*") || name.startsWith("<")) return null;
        String desc = paren < 0 ? null : selector.substring(paren);
        // NeoForge patches overloads into vanilla classes, which an index of the vanilla jar alone lacks.
        if (desc != null && MixinLoaderPatchedMembers.hasMethod(host, target, name, desc)) return null;
        // A listed patch answers only a selector that names its descriptor.
        List<FuzzyMethodResolver.MethodInfo> declared = desc == null ? host.getDeclaredMethods(target)
                : MixinLoaderPatchedMembers.declaredMethods(host, target);
        List<FuzzyMethodResolver.MethodInfo> named = new ArrayList<>();
        for (FuzzyMethodResolver.MethodInfo method : declared) {
            // The game's index of the patched client shows the listed patches too; a bare name skips them, as offline.
            if (desc == null && MixinLoaderPatchedMembers.isListed(target, method.name(), method.descriptor())) continue;
            if (method.name().equals(name)) named.add(method);
        }
        if (named.size() == 1) return named.get(0);
        if (desc == null) return null;
        // Among overloads, it is the one whose arguments are the selector's with only the listed retypes.
        FuzzyMethodResolver.MethodInfo only = null;
        for (FuzzyMethodResolver.MethodInfo method : named) {
            if (!onlyAdapted(target, name, desc, method.descriptor())) continue;
            if (only != null) return null;
            only = method;
        }
        return only;
    }

    /** Whether {@code liveDesc} is {@code oldDesc} with at least one argument retyped by an {@link #ADAPTS} entry and nothing else. */
    private static boolean onlyAdapted(String owner, String method, String oldDesc, String liveDesc) {
        Type[] oldArgs = Type.getArgumentTypes(oldDesc);
        Type[] liveArgs = Type.getArgumentTypes(liveDesc);
        if (oldArgs.length != liveArgs.length || !Type.getReturnType(oldDesc).equals(Type.getReturnType(liveDesc))) return false;
        boolean adapted = false;
        for (int i = 0; i < oldArgs.length; i++) {
            if (oldArgs[i].equals(liveArgs[i])) continue;
            if (adaptOf(owner, method, oldArgs[i], liveArgs[i]) == null) return false;
            adapted = true;
        }
        return adapted;
    }

    /** The target's one constructor for a hook where it ends, as Alternate Current's world folder hook; null otherwise. */
    private static FuzzyMethodResolver.MethodInfo soleConstructor(AnnotationNode inject, String target, String desc, FuzzyMethodResolver host) {
        Object point = value(inject, "at");
        if (point instanceof List<?> ats) point = ats.size() == 1 ? ats.get(0) : null;
        String kind = point instanceof AnnotationNode at ? String.valueOf(value(at, "value")) : "";
        if (!kind.equals("RETURN") && !kind.equals("TAIL")) return null;
        // A selector naming a constructor the host still has is left alone.
        List<FuzzyMethodResolver.MethodInfo> constructors = host.getConstructors(target);
        if (constructors.size() != 1 || (desc != null && constructors.get(0).descriptor().equals(desc))) return null;
        return constructors.get(0);
    }

    /** Whether every sugar parameter still finds its local once the dropped parameters are gone. */
    private static boolean sugarStaysValid(MethodNode handler, Type[] args, int firstSugar, Map<Integer, Drop> dropped) {
        // MixinExtras fills sugar parameters from the target's locals, which include its parameters, so none may have a
        // dropped type or a fixed index; a generic LocalRef keeps its type argument only in the Signature this retype drops.
        for (int i = firstSugar; i < args.length; i++) {
            Type sugar = args[i];
            if (sugar.getDescriptor().equals(GENERIC_REF) && handler.signature != null) return false;
            for (Drop drop : dropped.values()) if (drop.type().equals(sugar)) return false;
            AnnotationNode local = parameterAnnotation(handler, i, LOCAL);
            if (local != null && value(local, "index") != null) return false;
        }
        return true;
    }

    private static void remapSlots(MethodNode method, Map<Integer, Integer> slotMap, int oldEnd, int delta, List<Integer> droppedSlots) {
        for (AbstractInsnNode insn : method.instructions) {
            if (insn instanceof VarInsnNode var) var.var = remap(var.var, slotMap, oldEnd, delta);
            else if (insn instanceof IincInsnNode inc) inc.var = remap(inc.var, slotMap, oldEnd, delta);
        }
        if (method.localVariables == null) return;
        List<LocalVariableNode> kept = new ArrayList<>();
        for (LocalVariableNode local : method.localVariables) {
            // A dropped parameter's entry would cover code before the prologue fills it, so it goes.
            if (droppedSlots.contains(local.index) || (local.index < oldEnd && !slotMap.containsKey(local.index))) continue;
            local.index = remap(local.index, slotMap, oldEnd, delta);
            kept.add(local);
        }
        method.localVariables = kept;
    }

    private static int remap(int slot, Map<Integer, Integer> slotMap, int oldEnd, int delta) {
        if (slot >= oldEnd) return slot + delta;
        Integer mapped = slotMap.get(slot);
        return mapped != null ? mapped : slot;
    }

    @SuppressWarnings("unchecked")
    private static void dropParameterAnnotations(MethodNode handler, Map<Integer, Drop> dropped, int count) {
        handler.visibleParameterAnnotations = without(handler.visibleParameterAnnotations, dropped, count);
        handler.invisibleParameterAnnotations = without(handler.invisibleParameterAnnotations, dropped, count);
        handler.visibleAnnotableParameterCount = 0;
        handler.invisibleAnnotableParameterCount = 0;
    }

    @SuppressWarnings("unchecked")
    private static List<AnnotationNode>[] without(List<AnnotationNode>[] annotations, Map<Integer, Drop> dropped, int count) {
        if (annotations == null) return null;
        List<List<AnnotationNode>> kept = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            Drop drop = dropped.get(i);
            if (drop == null || drop.keptAs() != null) kept.add(i < annotations.length ? annotations[i] : null);
        }
        return kept.toArray(new List[0]);
    }

    /** Whether the captures at {@code i} are an int, an int and a float that end before the callback. */
    private static boolean startsMouseRun(Type[] args, int i, int callback) {
        if (i + MOUSE_AND_TICK.length > callback) return false;
        for (int k = 0; k < MOUSE_AND_TICK.length; k++) if (!args[i + k].equals(MOUSE_AND_TICK[k])) return false;
        return true;
    }

    private static Adapt adaptOf(String owner, String method, Type capture, Type live) {
        if (method == null) return null;
        for (Adapt adapt : ADAPTS) {
            if (owner.startsWith(adapt.ownerPrefix()) && method.equals(adapt.method()) && capture.getDescriptor().equals(adapt.oldType())
                    && live.getDescriptor().equals(adapt.newType())) {
                return adapt;
            }
        }
        return null;
    }

    private static Supply supplyOf(Type type, List<Supply> supplies) {
        for (Supply supply : supplies) if (supply.type().equals(type.getDescriptor())) return supply;
        return null;
    }

    private static boolean fitsCallback(Type callback, Type liveReturn) {
        return callback.getInternalName().equals(liveReturn.getSort() == Type.VOID ? CALLBACK : CALLBACK_RETURNABLE);
    }

    private static int callbackIndex(Type[] args) {
        for (int i = 0; i < args.length; i++) {
            if (args[i].getSort() == Type.OBJECT
                    && (args[i].getInternalName().equals(CALLBACK) || args[i].getInternalName().equals(CALLBACK_RETURNABLE))) {
                return i;
            }
        }
        return -1;
    }

    private static int[] slots(Type[] args, int first) {
        int[] slots = new int[args.length];
        int slot = first;
        for (int i = 0; i < args.length; i++) {
            slots[i] = slot;
            slot += args[i].getSize();
        }
        return slots;
    }

    private static boolean readsSlot(MethodNode method, int slot) {
        for (AbstractInsnNode insn : method.instructions) {
            if (insn instanceof VarInsnNode var && var.var == slot) return true;
            if (insn instanceof IincInsnNode inc && inc.var == slot) return true;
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

    private static AnnotationNode parameterAnnotation(MethodNode method, int index, String desc) {
        for (List<AnnotationNode>[] all : Arrays.asList(method.visibleParameterAnnotations, method.invisibleParameterAnnotations)) {
            if (all == null || index >= all.length || all[index] == null) continue;
            for (AnnotationNode annotation : all[index]) if (desc.equals(annotation.desc)) return annotation;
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

    private static void put(AnnotationNode annotation, String key, Object value) {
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
}
