/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.forge;

import com.retromod.core.ClassResourceInspector;
import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import com.retromod.util.SafeClassWriter;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.LabelNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TryCatchBlockNode;
import org.objectweb.asm.tree.VarInsnNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.BiPredicate;
import java.util.function.Function;

/** Lets Forge and NeoForge 1.20 to 1.21.1 call the pose stack draws of an old screen, widget, container, list entry or tooltip. */
public final class LegacyPoseGraphicsAdapter {

    private static final Logger LOGGER = LoggerFactory.getLogger("Retromod");
    static final String HELPER = LegacyPoseGraphicsBridge.HELPER;
    static final String POSE_STACK = "com/mojang/blaze3d/vertex/PoseStack";
    static final String GRAPHICS = "net/minecraft/client/gui/GuiGraphics";
    static final String SCREEN = "net/minecraft/client/gui/screens/Screen";
    static final String CONTAINER = "net/minecraft/client/gui/screens/inventory/AbstractContainerScreen";
    static final String WIDGET = "net/minecraft/client/gui/components/AbstractWidget";
    static final String RENDERABLE = "net/minecraft/client/gui/components/Renderable";
    static final String ENTRY = "net/minecraft/client/gui/components/AbstractSelectionList$Entry";
    static final String TOOLTIP = "net/minecraft/client/gui/screens/inventory/tooltip/ClientTooltipComponent";
    static final String ITEM_RENDERER = "net/minecraft/client/renderer/entity/ItemRenderer";

    static final String P = "L" + POSE_STACK + ";";
    static final String G = "L" + GRAPHICS + ";";
    static final String OBJECT = "Ljava/lang/Object;";
    static final String FONT = "Lnet/minecraft/client/gui/Font;";
    static final String OLD_RENDER = "(" + P + "IIF)V";
    static final String NEW_RENDER = "(" + G + "IIF)V";
    static final String OLD_BACKGROUND = "(" + P + ")V";
    static final String OLD_BACKGROUND_OFFSET = "(" + P + "I)V";
    static final String NEW_BACKGROUND_120 = "(" + G + ")V";
    static final String NEW_BACKGROUND_1202 = "(" + G + "IIF)V";
    static final String OLD_ENTRY = "(" + P + "IIIIIIIZF)V";
    static final String NEW_ENTRY = "(" + G + "IIIIIIIZF)V";
    static final String OLD_IMAGE = "(" + FONT + "II" + P + "L" + ITEM_RENDERER + ";I)V";
    static final String NEW_IMAGE = "(" + FONT + "II" + G + ")V";
    static final String RUNS_OLD_DESC = "(" + OBJECT + "Ljava/lang/String;)Z";

    /** The first host whose {@code AbstractWidget.render} is final, so an old widget's render runs from renderWidget. */
    static final String FINAL_WIDGET_RENDER_HOST = "1.20.3";

    /** Names a host method the way the host runs it, which is its SRG name on Forge 1.20 to 1.20.4. */
    @FunctionalInterface
    public interface HostNames {
        String method(String owner, String name, String desc);
    }

    /** What the adapter reads: the jar's hierarchy and class shapes, the host's classes, and the host's names. */
    record Lookup(BiPredicate<String, String> inherits, Function<String, ClassNode> jarShapes,
                  Function<String, ClassNode> hostClasses, HostNames names, String host) {}

    /** An old method and the host method that calls it now, as the host class that declares it names them. */
    record Bridge(String host, String oldName, String oldDesc, String newName, String newDesc) {
        String key() {
            return oldName + oldDesc;
        }
    }

    /** Which host types a class is, as far as its old methods go. */
    record Kind(boolean widget, boolean screen, boolean container, boolean entry, boolean renderable, boolean tooltip) {
        boolean any() {
            return widget || screen || entry || renderable || tooltip;
        }
    }

    private LegacyPoseGraphicsAdapter() {}

    /** The class with its old methods reachable from the host's, or the original bytes when nothing applies. */
    public static byte[] apply(byte[] classBytes, HostNames names) {
        return apply(classBytes, new Lookup(RetromodTransformer::currentJarClassInheritsFrom,
                RetromodTransformer::readCurrentJarClassShapeForAdapter, ClassResourceInspector::read, names,
                RetromodVersion.TARGET_MC_VERSION));
    }

    static byte[] apply(byte[] classBytes, Lookup lookup) {
        if (classBytes == null || !mentions(classBytes, POSE_STACK)) return classBytes;
        String className = null;
        try {
            ClassReader reader = new ClassReader(classBytes);
            className = reader.getClassName();
            ClassNode node = new ClassNode();
            reader.accept(node, 0);
            // A mixin merges into a host class that already has the new methods.
            if ((node.access & Opcodes.ACC_INTERFACE) != 0 || node.superName == null || node.name.startsWith("com/retromod/")
                    || node.name.startsWith("net/minecraft/") || isMixin(node)) {
                return classBytes;
            }
            Kind kind = kindOf(node, lookup);
            if (!kind.any()) return classBytes;
            List<Bridge> bridges = bridges(node, kind, lookup.host());
            int changes = rewriteCalls(node, kind, lookup);
            for (Bridge bridge : bridges) changes += addBridge(node, bridge, kind, lookup);
            if (kind.screen() && LegacyPoseGraphicsBridge.backgroundInRender(lookup.host())) {
                changes += addBackgroundGate(node, kind, lookup);
            }
            if (changes == 0) return classBytes;
            SafeClassWriter writer = new SafeClassWriter(reader, ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
            node.accept(writer);
            return writer.toByteArray();
        } catch (Throwable unreadable) {
            LOGGER.debug("Retromod left the old GUI methods of {} unbridged, since it could not rewrite the class: {}", className,
                    unreadable.toString());
            return classBytes;
        }
    }

    static Kind kindOf(ClassNode node, Lookup lookup) {
        boolean widget = lookup.inherits().test(node.name, WIDGET);
        boolean screen = !widget && lookup.inherits().test(node.name, SCREEN);
        boolean container = screen && lookup.inherits().test(node.name, CONTAINER);
        boolean entry = lookup.inherits().test(node.name, ENTRY);
        boolean renderable = !widget && !screen && !entry && lookup.inherits().test(node.name, RENDERABLE);
        boolean tooltip = lookup.inherits().test(node.name, TOOLTIP);
        return new Kind(widget, screen, container, entry, renderable, tooltip);
    }

    /** The bridges a class's own old methods need on this host. */
    static List<Bridge> bridges(ClassNode node, Kind kind, String host) {
        List<Bridge> bridges = new ArrayList<>();
        boolean finalWidgetRender = RetromodVersion.compareMcVersions(host, FINAL_WIDGET_RENDER_HOST) >= 0;
        if (kind.widget()) {
            boolean oldRender = declaresConcrete(node, "render", OLD_RENDER);
            // From 1.20.3 the host's render is final and calls renderWidget, which an old render then takes.
            if (oldRender) bridges.add(new Bridge(WIDGET, "render", OLD_RENDER, finalWidgetRender ? "renderWidget" : "render", NEW_RENDER));
            if (declaresConcrete(node, "renderButton", OLD_RENDER) && !(finalWidgetRender && oldRender)) {
                bridges.add(new Bridge(WIDGET, "renderButton", OLD_RENDER, "renderWidget", NEW_RENDER));
            }
        }
        if (kind.screen()) {
            if (declaresConcrete(node, "render", OLD_RENDER)) bridges.add(new Bridge(SCREEN, "render", OLD_RENDER, "render", NEW_RENDER));
            String background = declaresConcrete(node, "renderBackground", OLD_BACKGROUND) ? OLD_BACKGROUND
                    : declaresConcrete(node, "renderBackground", OLD_BACKGROUND_OFFSET) ? OLD_BACKGROUND_OFFSET : null;
            if (background != null) {
                bridges.add(new Bridge(SCREEN, "renderBackground", background, "renderBackground",
                        LegacyPoseGraphicsBridge.backgroundInRender(host) ? NEW_BACKGROUND_1202 : NEW_BACKGROUND_120));
            }
        }
        if (kind.container()) {
            addIfDeclared(bridges, node, CONTAINER, "renderBg", "(" + P + "FII)V", "(" + G + "FII)V");
            addIfDeclared(bridges, node, CONTAINER, "renderLabels", "(" + P + "II)V", "(" + G + "II)V");
            addIfDeclared(bridges, node, CONTAINER, "renderTooltip", "(" + P + "II)V", "(" + G + "II)V");
        }
        if (kind.entry()) addIfDeclared(bridges, node, ENTRY, "render", OLD_ENTRY, NEW_ENTRY);
        if (kind.renderable()) addIfDeclared(bridges, node, RENDERABLE, "render", OLD_RENDER, NEW_RENDER);
        if (kind.tooltip()) addIfDeclared(bridges, node, TOOLTIP, "renderImage", OLD_IMAGE, NEW_IMAGE);
        return bridges;
    }

    private static void addIfDeclared(List<Bridge> bridges, ClassNode node, String host, String name, String oldDesc, String newDesc) {
        if (declaresConcrete(node, name, oldDesc)) bridges.add(new Bridge(host, name, oldDesc, name, newDesc));
    }

    // ---- the bridge methods --------------------------------------------------------------------

    /**
     * Adds the host method, which runs the old one with the frame's pose stack. An old method that throws is logged once
     * and skipped for its class from then on, and the host's own method draws instead, then and later.
     */
    static int addBridge(ClassNode node, Bridge bridge, Kind kind, Lookup lookup) {
        String newName = lookup.names().method(bridge.host(), bridge.newName(), bridge.newDesc());
        if (declares(node, newName, bridge.newDesc())) return 0;
        Type[] newArgs = Type.getArgumentTypes(bridge.newDesc());
        int[] newSlots = slots(newArgs);
        int graphics = graphicsSlot(newArgs, newSlots);
        int pose = newSlots.length == 0 ? 1 : newSlots[newSlots.length - 1] + newArgs[newArgs.length - 1].getSize();
        int mark = pose + 1;
        int failure = mark + 1;
        MethodNode method = new MethodNode(Opcodes.ACC_PUBLIC | Opcodes.ACC_SYNTHETIC, newName, bridge.newDesc(), null, null);
        InsnList code = method.instructions;
        LabelNode start = new LabelNode();
        LabelNode end = new LabelNode();
        LabelNode failed = new LabelNode();
        LabelNode host = new LabelNode();
        boolean background = bridge.oldName().equals("renderBackground") && bridge.newDesc().equals(NEW_BACKGROUND_1202);
        if (background) code.add(implicitBackground(node, kind, lookup, newSlots));

        // A class whose old method failed before goes straight to the host's.
        code.add(new VarInsnNode(Opcodes.ALOAD, 0));
        code.add(new LdcInsnNode(bridge.key()));
        code.add(new MethodInsnNode(Opcodes.INVOKESTATIC, HELPER, "runsOld", RUNS_OLD_DESC, false));
        code.add(new JumpInsnNode(Opcodes.IFEQ, host));
        code.add(poseFor(bridge, graphics, newSlots));
        code.add(new VarInsnNode(Opcodes.ASTORE, pose));
        code.add(new VarInsnNode(Opcodes.ALOAD, pose));
        // The host's guard keeps what a failure has to put back, the open batch included where the host shares one.
        String guard = LegacyPoseGraphicsBridge.guardClass(lookup.host());
        code.add(new MethodInsnNode(Opcodes.INVOKESTATIC, guard, "mark", "(" + P + ")" + OBJECT, false));
        code.add(new VarInsnNode(Opcodes.ASTORE, mark));
        code.add(start);
        // Virtual, so a subclass's own old method runs, as the game called it before.
        code.add(new VarInsnNode(Opcodes.ALOAD, 0));
        code.add(oldArguments(bridge, newArgs, newSlots, pose));
        code.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, node.name, bridge.oldName(), bridge.oldDesc(), false));
        code.add(end);
        code.add(new InsnNode(Opcodes.RETURN));
        code.add(failed);
        code.add(new VarInsnNode(Opcodes.ASTORE, failure));
        code.add(new VarInsnNode(Opcodes.ALOAD, 0));
        code.add(new LdcInsnNode(bridge.key()));
        code.add(new VarInsnNode(Opcodes.ALOAD, failure));
        code.add(new VarInsnNode(Opcodes.ALOAD, pose));
        code.add(new VarInsnNode(Opcodes.ALOAD, mark));
        code.add(new MethodInsnNode(Opcodes.INVOKESTATIC, guard, "oldFailed",
                "(" + OBJECT + "Ljava/lang/String;Ljava/lang/Throwable;" + P + OBJECT + ")V", false));
        code.add(host);
        if (superDeclares(node, bridge, newName, lookup)) code.add(guardedSuperCall(node, method, newName, bridge.newDesc(), newArgs, newSlots));
        code.add(new InsnNode(Opcodes.RETURN));
        method.tryCatchBlocks.add(new TryCatchBlockNode(start, end, failed, "java/lang/RuntimeException"));
        method.tryCatchBlocks.add(new TryCatchBlockNode(start, end, failed, "java/lang/LinkageError"));
        node.methods.add(method);
        return 1;
    }

    /** The frame's pose stack for the old method; a screen's render also hands over the mouse and frame time. */
    private static InsnList poseFor(Bridge bridge, int graphics, int[] newSlots) {
        InsnList code = new InsnList();
        boolean screenRender = bridge.host().equals(SCREEN) && bridge.oldName().equals("render");
        if (screenRender) {
            code.add(new VarInsnNode(Opcodes.ALOAD, 0));
            code.add(new VarInsnNode(Opcodes.ALOAD, graphics));
            code.add(new VarInsnNode(Opcodes.ILOAD, newSlots[1]));
            code.add(new VarInsnNode(Opcodes.ILOAD, newSlots[2]));
            code.add(new VarInsnNode(Opcodes.FLOAD, newSlots[3]));
            code.add(new MethodInsnNode(Opcodes.INVOKESTATIC, HELPER, "beginRender", "(" + OBJECT + G + "IIF)" + P, false));
        } else {
            code.add(new VarInsnNode(Opcodes.ALOAD, graphics));
            code.add(new MethodInsnNode(Opcodes.INVOKESTATIC, HELPER, "poseFor", "(" + G + ")" + P, false));
        }
        return code;
    }

    /** The old method's arguments: the pose stack for the GuiGraphics, the same value where both have one, else a default. */
    private static InsnList oldArguments(Bridge bridge, Type[] newArgs, int[] newSlots, int pose) {
        InsnList code = new InsnList();
        Type[] oldArgs = Type.getArgumentTypes(bridge.oldDesc());
        for (int i = 0; i < oldArgs.length; i++) {
            Type type = oldArgs[i];
            if (type.getDescriptor().equals(P)) {
                code.add(new VarInsnNode(Opcodes.ALOAD, pose));
            } else if (type.getInternalName().equals(ITEM_RENDERER)) {
                code.add(new MethodInsnNode(Opcodes.INVOKESTATIC, HELPER, "itemRenderer", "()L" + ITEM_RENDERER + ";", false));
            } else if (i < newArgs.length && newArgs[i].equals(type)) {
                code.add(new VarInsnNode(type.getOpcode(Opcodes.ILOAD), newSlots[i]));
            } else {
                code.add(defaultValue(type));
            }
        }
        return code;
    }

    /**
     * From 1.20.2 the host's render asks every screen for a background, which an old screen drew only when its own code
     * asked. Only that call draws it; the host's own call draws nothing but a container's background layer, which the host
     * reaches only from here, unless the old code's call already drew it into this frame.
     */
    private static InsnList implicitBackground(ClassNode node, Kind kind, Lookup lookup, int[] newSlots) {
        InsnList code = new InsnList();
        LabelNode asked = new LabelNode();
        code.add(new VarInsnNode(Opcodes.ALOAD, 0));
        code.add(new MethodInsnNode(Opcodes.INVOKESTATIC, HELPER, "inExplicitBackground", "(" + OBJECT + ")Z", false));
        code.add(new JumpInsnNode(Opcodes.IFNE, asked));
        if (kind.container()) {
            LabelNode done = new LabelNode();
            code.add(new VarInsnNode(Opcodes.ALOAD, 0));
            code.add(new VarInsnNode(Opcodes.ALOAD, newSlots[0]));
            code.add(new MethodInsnNode(Opcodes.INVOKESTATIC, HELPER, "drewBackground", "(" + OBJECT + G + ")Z", false));
            code.add(new JumpInsnNode(Opcodes.IFNE, done));
            String renderBg = lookup.names().method(CONTAINER, "renderBg", "(" + G + "FII)V");
            code.add(new VarInsnNode(Opcodes.ALOAD, 0));
            code.add(new VarInsnNode(Opcodes.ALOAD, newSlots[0]));
            code.add(new VarInsnNode(Opcodes.FLOAD, newSlots[3]));
            code.add(new VarInsnNode(Opcodes.ILOAD, newSlots[1]));
            code.add(new VarInsnNode(Opcodes.ILOAD, newSlots[2]));
            code.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, node.name, renderBg, "(" + G + "FII)V", false));
            code.add(done);
        }
        code.add(new InsnNode(Opcodes.RETURN));
        code.add(asked);
        return code;
    }

    /** From 1.20.2, an old screen's render gets the background method that draws only when the old code asks. */
    static int addBackgroundGate(ClassNode node, Kind kind, Lookup lookup) {
        if (!declaresConcrete(node, "render", OLD_RENDER)) return 0;
        String name = lookup.names().method(SCREEN, "renderBackground", NEW_BACKGROUND_1202);
        if (declares(node, name, NEW_BACKGROUND_1202)) return 0;
        Type[] args = Type.getArgumentTypes(NEW_BACKGROUND_1202);
        int[] slots = slots(args);
        MethodNode method = new MethodNode(Opcodes.ACC_PUBLIC | Opcodes.ACC_SYNTHETIC, name, NEW_BACKGROUND_1202, null, null);
        method.instructions.add(implicitBackground(node, kind, lookup, slots));
        method.instructions.add(guardedSuperCall(node, method, name, NEW_BACKGROUND_1202, args, slots));
        method.instructions.add(new InsnNode(Opcodes.RETURN));
        node.methods.add(method);
        return 1;
    }

    /** {@code super.name(args)}, where a missing or abstract host method is skipped rather than thrown into the frame. */
    private static InsnList guardedSuperCall(ClassNode node, MethodNode method, String name, String desc, Type[] args, int[] slots) {
        InsnList code = new InsnList();
        LabelNode start = new LabelNode();
        LabelNode end = new LabelNode();
        LabelNode skipped = new LabelNode();
        LabelNode done = new LabelNode();
        code.add(start);
        code.add(new VarInsnNode(Opcodes.ALOAD, 0));
        for (int i = 0; i < args.length; i++) code.add(new VarInsnNode(args[i].getOpcode(Opcodes.ILOAD), slots[i]));
        code.add(new MethodInsnNode(Opcodes.INVOKESPECIAL, node.superName, name, desc, false));
        code.add(end);
        code.add(new JumpInsnNode(Opcodes.GOTO, done));
        code.add(skipped);
        // Said once for the class, since the error may come from anything the host method reaches.
        code.add(new VarInsnNode(Opcodes.ALOAD, 0));
        code.add(new InsnNode(Opcodes.SWAP));
        code.add(new LdcInsnNode(name));
        code.add(new InsnNode(Opcodes.SWAP));
        code.add(new MethodInsnNode(Opcodes.INVOKESTATIC, HELPER, "superFailed", "(" + OBJECT + "Ljava/lang/String;Ljava/lang/Throwable;)V", false));
        code.add(done);
        method.tryCatchBlocks.add(new TryCatchBlockNode(start, end, skipped, "java/lang/LinkageError"));
        return code;
    }

    /** Whether a class above this one has the host method, so the bridge can fall back to it. */
    static boolean superDeclares(ClassNode node, Bridge bridge, String newName, Lookup lookup) {
        return concreteFrom(node.superName, bridge, newName, lookup);
    }

    /** Whether a super call starting at {@code start} finds the host method with code. */
    static boolean concreteFrom(String start, Bridge bridge, String newName, Lookup lookup) {
        String current = start;
        Set<String> seen = new HashSet<>();
        while (current != null && seen.add(current) && !current.equals("java/lang/Object")) {
            ClassNode jar = lookup.jarShapes().apply(current);
            if (jar != null) {
                // A class from this jar with the old method gets its own bridge.
                if (declaresConcrete(jar, bridge.oldName(), bridge.oldDesc())) return true;
                MethodNode own = find(jar, newName, bridge.newDesc());
                if (own != null) return (own.access & Opcodes.ACC_ABSTRACT) == 0;
                current = jar.superName;
                continue;
            }
            return hostDeclares(current, newName, bridge, lookup);
        }
        return false;
    }

    /** Whether the host class or a superclass has the method with code; an unreadable host answers from the known abstract ones. */
    private static boolean hostDeclares(String owner, String name, Bridge bridge, Lookup lookup) {
        Set<String> seen = new HashSet<>();
        for (String current = owner; current != null && seen.add(current); ) {
            ClassNode host = lookup.hostClasses().apply(current);
            if (host == null) return seen.size() > 1 || !knownAbstract(owner, bridge);
            MethodNode method = find(host, name, bridge.newDesc());
            if (method != null) return (method.access & Opcodes.ACC_ABSTRACT) == 0;
            current = host.superName;
        }
        return false;
    }

    /** The host classes that declare the bridged method abstract, for a host that cannot be read. */
    private static boolean knownAbstract(String owner, Bridge bridge) {
        return switch (bridge.newName()) {
            case "renderBg" -> owner.equals(CONTAINER);
            case "renderWidget" -> owner.equals(WIDGET);
            case "render" -> bridge.host().equals(ENTRY) || bridge.host().equals(RENDERABLE);
            case "renderImage" -> true;
            default -> false;
        };
    }

    // ---- calls in the old code ----------------------------------------------------------------

    /**
     * Rewrites the old code's calls that the host no longer has: a super call to an old method becomes the host's own
     * method with the pose stack's GuiGraphics, and a screen's own background and container tooltip calls do the same.
     */
    static int rewriteCalls(ClassNode node, Kind kind, Lookup lookup) {
        int changes = 0;
        boolean finalWidgetRender = RetromodVersion.compareMcVersions(lookup.host(), FINAL_WIDGET_RENDER_HOST) >= 0;
        boolean backgroundInRender = LegacyPoseGraphicsBridge.backgroundInRender(lookup.host());
        for (MethodNode method : node.methods) {
            if (method.instructions == null) continue;
            for (AbstractInsnNode insn : method.instructions.toArray()) {
                if (!(insn instanceof MethodInsnNode call) || call.owner.equals(node.name) && call.getOpcode() == Opcodes.INVOKESPECIAL) continue;
                Bridge target = callTarget(call, kind, finalWidgetRender, backgroundInRender);
                if (target == null || !reachesHost(call.owner, target, lookup)) continue;
                if (call.getOpcode() == Opcodes.INVOKESPECIAL) {
                    // An old widget's render called the old default, which ran its renderButton; that is still the mod's own.
                    if (kind.widget() && finalWidgetRender && target.oldName().equals("render") && classChainDeclares(node,
                            "renderButton", OLD_RENDER, lookup)) {
                        method.instructions.set(call, new MethodInsnNode(Opcodes.INVOKEVIRTUAL, node.name, "renderButton", OLD_RENDER, false));
                        changes++;
                        continue;
                    }
                    String newName = lookup.names().method(target.host(), target.newName(), target.newDesc());
                    // The old default drew something the host's abstract method no longer does, such as the plain
                    // AbstractWidget frame, so the call is dropped instead of failing the whole old method.
                    InsnList replacement = concreteFrom(call.owner, target, newName, lookup)
                            ? hostCall(method, Opcodes.INVOKESPECIAL, call.owner, newName, target) : dropCall(call.desc);
                    method.instructions.insertBefore(call, replacement);
                    method.instructions.remove(call);
                    changes++;
                } else if (call.getOpcode() == Opcodes.INVOKEVIRTUAL && kind.screen()
                        && target.oldName().equals("renderBackground")) {
                    // The helper asks the screen itself, which then draws through its own background method.
                    method.instructions.set(call, new MethodInsnNode(Opcodes.INVOKESTATIC, backgrounds(lookup.host()),
                            "renderBackground", "(" + OBJECT + call.desc.substring(1), false));
                    changes++;
                } else if (call.getOpcode() == Opcodes.INVOKEVIRTUAL && kind.container()
                        && target.oldName().equals("renderTooltip")) {
                    // Protected on the host, so only the screen's own code can make this call.
                    String newName = lookup.names().method(target.host(), target.newName(), target.newDesc());
                    method.instructions.insertBefore(call, hostCall(method, Opcodes.INVOKEVIRTUAL, call.owner, newName, target));
                    method.instructions.remove(call);
                    changes++;
                }
            }
        }
        return changes;
    }

    /** The bridge a call names, if it is a call this class's kind makes to an old method the host replaced. */
    private static Bridge callTarget(MethodInsnNode call, Kind kind, boolean finalWidgetRender, boolean backgroundInRender) {
        int opcode = call.getOpcode();
        boolean special = opcode == Opcodes.INVOKESPECIAL;
        if (!special && opcode != Opcodes.INVOKEVIRTUAL) return null;
        String name = call.name;
        String desc = call.desc;
        if (special && name.equals("render") && desc.equals(OLD_RENDER)) {
            if (kind.widget()) return new Bridge(WIDGET, name, desc, finalWidgetRender ? "renderWidget" : "render", NEW_RENDER);
            if (kind.screen()) return new Bridge(SCREEN, name, desc, "render", NEW_RENDER);
            if (kind.renderable()) return new Bridge(RENDERABLE, name, desc, "render", NEW_RENDER);
        }
        if (special && kind.widget() && name.equals("renderButton") && desc.equals(OLD_RENDER)) {
            return new Bridge(WIDGET, name, desc, "renderWidget", NEW_RENDER);
        }
        if (kind.screen() && name.equals("renderBackground") && (desc.equals(OLD_BACKGROUND) || desc.equals(OLD_BACKGROUND_OFFSET))) {
            return new Bridge(SCREEN, name, desc, name, backgroundInRender ? NEW_BACKGROUND_1202 : NEW_BACKGROUND_120);
        }
        if (kind.container() && (name.equals("renderTooltip") && desc.equals("(" + P + "II)V"))) {
            return new Bridge(CONTAINER, name, desc, name, "(" + G + "II)V");
        }
        if (special && kind.container() && name.equals("renderBg") && desc.equals("(" + P + "FII)V")) {
            return new Bridge(CONTAINER, name, desc, name, "(" + G + "FII)V");
        }
        if (special && kind.container() && name.equals("renderLabels") && desc.equals("(" + P + "II)V")) {
            return new Bridge(CONTAINER, name, desc, name, "(" + G + "II)V");
        }
        if (special && kind.entry() && name.equals("render") && desc.equals(OLD_ENTRY)) {
            return new Bridge(ENTRY, name, desc, name, NEW_ENTRY);
        }
        return null;
    }

    /**
     * With {@code [receiver, old arguments]} on the stack: the host method with the pose stack's GuiGraphics, or nothing for a
     * pose stack the mod made itself, which has no frame to draw into. Extra host arguments take the old render's mouse
     * and frame time.
     */
    private static InsnList hostCall(MethodNode method, int opcode, String owner, String newName, Bridge target) {
        Type[] oldArgs = Type.getArgumentTypes(target.oldDesc());
        Type[] newArgs = Type.getArgumentTypes(target.newDesc());
        int base = method.maxLocals;
        int[] oldSlots = new int[oldArgs.length];
        int next = base;
        for (int i = 0; i < oldArgs.length; i++) {
            oldSlots[i] = next;
            next += oldArgs[i].getSize();
        }
        int graphics = next;
        method.maxLocals = next + 1;
        int pose = indexOf(oldArgs, P);
        InsnList code = new InsnList();
        LabelNode skip = new LabelNode();
        LabelNode done = new LabelNode();
        for (int i = oldArgs.length - 1; i >= 0; i--) code.add(new VarInsnNode(oldArgs[i].getOpcode(Opcodes.ISTORE), oldSlots[i]));
        code.add(new VarInsnNode(Opcodes.ALOAD, oldSlots[pose]));
        code.add(new MethodInsnNode(Opcodes.INVOKESTATIC, HELPER, "graphicsOf", "(" + P + ")" + G, false));
        code.add(new VarInsnNode(Opcodes.ASTORE, graphics));
        code.add(new VarInsnNode(Opcodes.ALOAD, graphics));
        code.add(new JumpInsnNode(Opcodes.IFNULL, skip));
        // The old code asked for this background, so a screen above with the background gate lets it through.
        boolean background = target.oldName().equals("renderBackground") && target.newDesc().equals(NEW_BACKGROUND_1202);
        if (background) {
            code.add(new VarInsnNode(Opcodes.ALOAD, 0));
            code.add(new MethodInsnNode(Opcodes.INVOKESTATIC, HELPER, "beginExplicitBackground", "(" + OBJECT + ")V", false));
        }
        int extraInts = 0;
        for (int i = 0; i < newArgs.length; i++) {
            Type type = newArgs[i];
            if (type.getDescriptor().equals(G)) {
                code.add(new VarInsnNode(Opcodes.ALOAD, graphics));
            } else if (i < oldArgs.length && oldArgs[i].equals(type)) {
                code.add(new VarInsnNode(type.getOpcode(Opcodes.ILOAD), oldSlots[i]));
            } else if (type.equals(Type.INT_TYPE)) {
                code.add(new MethodInsnNode(Opcodes.INVOKESTATIC, HELPER, extraInts++ == 0 ? "mouseX" : "mouseY", "()I", false));
            } else if (type.equals(Type.FLOAT_TYPE)) {
                code.add(new MethodInsnNode(Opcodes.INVOKESTATIC, HELPER, "partialTick", "()F", false));
            } else {
                code.add(defaultValue(type));
            }
        }
        code.add(new MethodInsnNode(opcode, owner, newName, target.newDesc(), false));
        if (background) {
            code.add(new VarInsnNode(Opcodes.ALOAD, 0));
            code.add(new VarInsnNode(Opcodes.ALOAD, graphics));
            code.add(new MethodInsnNode(Opcodes.INVOKESTATIC, HELPER, "endExplicitBackground", "(" + OBJECT + G + ")V", false));
        }
        code.add(new JumpInsnNode(Opcodes.GOTO, done));
        code.add(skip);
        code.add(new InsnNode(Opcodes.POP));
        code.add(done);
        return code;
    }

    /** Pops a void call's arguments and receiver. */
    private static InsnList dropCall(String desc) {
        InsnList code = new InsnList();
        Type[] args = Type.getArgumentTypes(desc);
        for (int i = args.length - 1; i >= 0; i--) code.add(new InsnNode(args[i].getSize() == 2 ? Opcodes.POP2 : Opcodes.POP));
        code.add(new InsnNode(Opcodes.POP));
        return code;
    }

    /** Whether the call reaches the host: no class of this jar on the way up declares the old method. */
    static boolean reachesHost(String owner, Bridge target, Lookup lookup) {
        Set<String> seen = new HashSet<>();
        for (String current = owner; current != null && seen.add(current); ) {
            if (current.startsWith("net/minecraft/")) return true;
            ClassNode jar = lookup.jarShapes().apply(current);
            // A class outside the jar and the game, such as a library's, may declare it.
            if (jar == null) return false;
            if (declares(jar, target.oldName(), target.oldDesc())) return false;
            current = jar.superName;
        }
        return false;
    }

    private static boolean classChainDeclares(ClassNode node, String name, String desc, Lookup lookup) {
        if (declaresConcrete(node, name, desc)) return true;
        Set<String> seen = new HashSet<>();
        for (String current = node.superName; current != null && seen.add(current) && !current.startsWith("net/minecraft/"); ) {
            ClassNode jar = lookup.jarShapes().apply(current);
            if (jar == null) return false;
            if (declaresConcrete(jar, name, desc)) return true;
            current = jar.superName;
        }
        return false;
    }

    static String backgrounds(String host) {
        return LegacyPoseGraphicsBridge.backgroundInRender(host)
                ? LegacyPoseGraphicsBridge.BACKGROUNDS_1202 : LegacyPoseGraphicsBridge.BACKGROUNDS_120;
    }

    // ---- what the guards leave alone ----------------------------------------------------------

    /**
     * The old methods this adapter bridged in a class, as name and descriptor. The missing-member guards leave them
     * alone: the bridge already catches their failures and draws the host's own method instead.
     */
    public static Set<String> bridgedOldMethods(ClassNode node) {
        Set<String> bridged = new HashSet<>();
        for (MethodNode method : node.methods) {
            if (method.instructions == null) continue;
            for (AbstractInsnNode insn : method.instructions) {
                if (insn instanceof MethodInsnNode call && call.owner.equals(HELPER) && call.name.equals("runsOld")
                        && call.getPrevious() instanceof LdcInsnNode key && key.cst instanceof String text) {
                    bridged.add(text);
                }
            }
        }
        return bridged;
    }

    // ---- small helpers ----------------------------------------------------------------------

    private static int[] slots(Type[] args) {
        int[] slots = new int[args.length];
        int next = 1;
        for (int i = 0; i < args.length; i++) {
            slots[i] = next;
            next += args[i].getSize();
        }
        return slots;
    }

    private static int graphicsSlot(Type[] args, int[] slots) {
        return slots[indexOf(args, G)];
    }

    private static int indexOf(Type[] args, String descriptor) {
        for (int i = 0; i < args.length; i++) {
            if (args[i].getDescriptor().equals(descriptor)) return i;
        }
        throw new IllegalArgumentException("no " + descriptor);
    }

    private static AbstractInsnNode defaultValue(Type type) {
        return switch (type.getSort()) {
            case Type.FLOAT -> new InsnNode(Opcodes.FCONST_0);
            case Type.LONG -> new InsnNode(Opcodes.LCONST_0);
            case Type.DOUBLE -> new InsnNode(Opcodes.DCONST_0);
            case Type.OBJECT, Type.ARRAY -> new InsnNode(Opcodes.ACONST_NULL);
            default -> new InsnNode(Opcodes.ICONST_0);
        };
    }

    private static boolean isMixin(ClassNode node) {
        for (List<org.objectweb.asm.tree.AnnotationNode> annotations : java.util.Arrays.asList(
                node.visibleAnnotations, node.invisibleAnnotations)) {
            if (annotations == null) continue;
            for (org.objectweb.asm.tree.AnnotationNode annotation : annotations) {
                if (annotation.desc.equals("Lorg/spongepowered/asm/mixin/Mixin;")) return true;
            }
        }
        return false;
    }

    static boolean declares(ClassNode node, String name, String desc) {
        return find(node, name, desc) != null;
    }

    static boolean declaresConcrete(ClassNode node, String name, String desc) {
        MethodNode method = find(node, name, desc);
        return method != null && (method.access & (Opcodes.ACC_STATIC | Opcodes.ACC_ABSTRACT | Opcodes.ACC_PRIVATE)) == 0;
    }

    private static MethodNode find(ClassNode node, String name, String desc) {
        for (MethodNode method : node.methods) {
            if (method.name.equals(name) && method.desc.equals(desc)) return method;
        }
        return null;
    }

    private static boolean mentions(byte[] classBytes, String text) {
        byte[] needle = text.getBytes(StandardCharsets.ISO_8859_1);
        outer:
        for (int i = 0; i <= classBytes.length - needle.length; i++) {
            for (int j = 0; j < needle.length; j++) {
                if (classBytes[i + j] != needle[j]) continue outer;
            }
            return true;
        }
        return false;
    }
}
