/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.RetromodTransformer;
import com.retromod.util.SafeClassWriter;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/** Keeps old screen and widget render overrides and calls working on 26.4, whose render methods dropped the mouse and tick arguments. */
public final class LegacyGuiExtract264Adapter {

    private static final Logger LOGGER = LoggerFactory.getLogger("retromod-gui-extract");

    public static final String FLAG = "gui-extract-264";
    static final String GUI = "net/minecraft/client/gui/GuiGraphicsExtractor";
    private static final String G = "L" + GUI + ";";
    static final String NEW_DESC = "(" + G + ")V";

    /** Which of the dropped arguments a method took, read back from the extractor in its bridge. */
    enum Shape {
        MOUSE_AND_TICK("(" + G + "IIF)V", true, true),
        MOUSE("(" + G + "II)V", true, false),
        TICK("(" + G + "F)V", false, true);

        final String oldDesc;
        final boolean mouse;
        final boolean tick;

        Shape(String oldDesc, boolean mouse, boolean tick) {
            this.oldDesc = oldDesc;
            this.mouse = mouse;
            this.tick = tick;
        }
    }

    // No 26.4 class keeps any of these names with its old arguments, so an old call on a vanilla owner is always stale.
    // Each 26.3 class that declared one declares or inherits the extractor-only form on 26.4.
    static final Map<String, Shape> OLD = Map.ofEntries(
            Map.entry("extractRenderState", Shape.MOUSE_AND_TICK),
            Map.entry("extractWidgetRenderState", Shape.MOUSE_AND_TICK),
            Map.entry("extractBackground", Shape.MOUSE_AND_TICK),
            Map.entry("extractRenderStateWithTooltipAndSubtitles", Shape.MOUSE_AND_TICK),
            Map.entry("extractTooltipForNextRenderPass", Shape.MOUSE),
            Map.entry("extractPanorama", Shape.TICK),
            // Button and container screen parts an old widget or screen overrides and calls as super.
            Map.entry("extractContents", Shape.MOUSE_AND_TICK),
            Map.entry("extractListItems", Shape.MOUSE_AND_TICK),
            Map.entry("extractLabels", Shape.MOUSE),
            Map.entry("extractSlots", Shape.MOUSE),
            Map.entry("extractCarriedItem", Shape.MOUSE),
            Map.entry("extractScrollbar", Shape.MOUSE));

    private static final String ENTRY = "Lnet/minecraft/client/gui/components/AbstractSelectionList$Entry;";

    /** A render method that kept other arguments around the ones 26.4 reads from the extractor. */
    record Reshaped(String name, String oldDesc, String newDesc, String roles) {}

    // A list's item draw and an entry's content draw, which every old selection list and entry overrides or calls.
    // Each letter of a roles string is one old argument: k kept, x and y the mouse, t the tick.
    static final List<Reshaped> RESHAPED = List.of(
            new Reshaped("extractItem", "(" + G + "IIF" + ENTRY + ")V", "(" + G + ENTRY + ")V", "kxytk"),
            new Reshaped("extractContent", "(" + G + "IIZF)V", "(" + G + "Z)V", "kxykt"));

    private static final String GUI_PACKAGE = "net/minecraft/client/gui/";
    private static final String COMMAND_SUGGESTIONS = GUI_PACKAGE + "components/CommandSuggestions";
    // The 26.3 classes whose extractRenderState(graphics, x, y) 26.4 cut to the extractor, read from both jars.
    private static final java.util.Set<String> MOUSE_DROPPED = java.util.Set.of(COMMAND_SUGGESTIONS,
            COMMAND_SUGGESTIONS + "$SuggestionsList", GUI_PACKAGE + "screens/inventory/EffectsInInventory");
    private static final String CONTAINER_SCREENS = GUI_PACKAGE + "screens/inventory/";
    private static final String SLOTS = "extractSlots";
    private static final String POSE = "org/joml/Matrix3x2fStack";

    private LegacyGuiExtract264Adapter() {}

    /** Turns the adapter on for every class the transformer handles; the 26.4 shim calls it. */
    public static void register(RetromodTransformer transformer) {
        transformer.enablePostProcess(FLAG);
    }

    /** Returns the original bytes when the class has no old render method or call, or when rewriting fails. */
    public static byte[] apply(byte[] classBytes) {
        String text = classBytes == null ? "" : new String(classBytes, StandardCharsets.ISO_8859_1);
        if (!text.contains(G)) return classBytes;
        try {
            ClassReader reader = new ClassReader(classBytes);
            ClassNode node = new ClassNode();
            reader.accept(node, 0);
            Function<String, byte[]> jarClasses = RetromodTransformer::readCurrentJarClassForAdapter;
            boolean container = text.contains(SLOTS) && isContainerScreen(node, jarClasses);
            int changes = rewriteCalls(node, jarClasses, container);
            changes += addBridges(node, container);
            if (changes == 0) return classBytes;
            SafeClassWriter writer = new SafeClassWriter(reader, ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
            node.accept(writer);
            LOGGER.debug("Adapted {} old GUI render call(s) or override(s) in {}", changes, node.name);
            return writer.toByteArray();
        } catch (Throwable t) {
            LOGGER.debug("Old GUI render adaptation skipped ({}); left unchanged", t.toString());
            return classBytes;
        }
    }

    // A call to an old render method that ends at a vanilla class drops the arguments 26.4 no longer takes.
    private static int rewriteCalls(ClassNode node, Function<String, byte[]> jarClasses, boolean container) {
        int changes = 0;
        for (MethodNode method : node.methods) {
            if (method.instructions == null) continue;
            for (AbstractInsnNode insn : method.instructions.toArray()) {
                if (!(insn instanceof MethodInsnNode call) || call.getOpcode() == Opcodes.INVOKESTATIC) continue;
                Reshaped reshaped = reshaped(call.name, call.desc);
                if (reshaped != null) {
                    if (modDeclares(call.owner, call.name, call.desc, node, jarClasses)) continue;
                    dropArguments(method, call, reshaped);
                    changes++;
                    continue;
                }
                Shape shape = OLD.get(call.name);
                String newName = call.name;
                if (shape == null || !shape.oldDesc.equals(call.desc)) {
                    shape = oldRender(call);
                    if (shape == null) continue;
                    newName = "extractRenderState";
                }
                if (modDeclares(call.owner, call.name, call.desc, node, jarClasses)) continue;
                InsnList pops = new InsnList();
                if (shape.tick) pops.add(new InsnNode(Opcodes.POP));
                if (shape.mouse) {
                    pops.add(new InsnNode(Opcodes.POP));
                    pops.add(new InsnNode(Opcodes.POP));
                }
                method.instructions.insertBefore(call, pops);
                call.name = newName;
                call.desc = NEW_DESC;
                // 26.4 draws the slots in screen space, and an old override's super call runs in the container space
                // its bridge sets up, so the call steps back out of it.
                if (container && call.getOpcode() == Opcodes.INVOKESPECIAL && call.name.equals(SLOTS)) {
                    method.instructions.insertBefore(call, enterScreenSpace(node.name));
                    method.instructions.insert(call, popPose());
                }
                changes++;
            }
        }
        return changes;
    }

    // 26.3 found an old render call through its extractRenderState twin, which on 26.4 takes the extractor alone.
    private static Shape oldRender(MethodInsnNode call) {
        boolean render = call.name.equals("render");
        if (!(render || call.name.equals("extractRenderState")) || !call.owner.startsWith(GUI_PACKAGE)) return null;
        if (render && call.desc.equals(Shape.MOUSE_AND_TICK.oldDesc)) return Shape.MOUSE_AND_TICK;
        // Other 26.4 classes keep extractRenderState(graphics, x, y), so only those in MOUSE_DROPPED drop the mouse here.
        return call.desc.equals(Shape.MOUSE.oldDesc) && MOUSE_DROPPED.contains(call.owner) ? Shape.MOUSE : null;
    }

    // An override of an old render method gets the new one, which calls it with the extractor's own mouse and tick.
    private static int addBridges(ClassNode node, boolean container) {
        if ((node.access & Opcodes.ACC_INTERFACE) != 0 || StaticFieldIdStamper.isMixin(node)) return 0;
        List<MethodNode> bridges = new ArrayList<>();
        for (MethodNode method : node.methods) {
            Reshaped reshaped = reshaped(method.name, method.desc);
            if (reshaped != null && (method.access & (Opcodes.ACC_STATIC | Opcodes.ACC_PRIVATE)) == 0
                    && !declares(node, method.name, reshaped.newDesc())) {
                bridges.add(reshapedBridge(node.name, method, reshaped));
                continue;
            }
            Shape shape = OLD.get(method.name);
            if (shape == null || !shape.oldDesc.equals(method.desc)) continue;
            if ((method.access & Opcodes.ACC_STATIC) != 0 || (method.access & Opcodes.ACC_PRIVATE) != 0) continue;
            if (declares(node, method.name, NEW_DESC)) continue;
            bridges.add(bridge(node.name, method, shape, container && method.name.equals(SLOTS)));
        }
        node.methods.addAll(bridges);
        return bridges.size();
    }

    private static MethodNode bridge(String owner, MethodNode old, Shape shape, boolean containerSpace) {
        int access = old.access & (Opcodes.ACC_PUBLIC | Opcodes.ACC_PROTECTED);
        MethodNode bridge = new MethodNode(access, old.name, NEW_DESC, null, null);
        InsnList code = bridge.instructions;
        // 26.3 drew a container screen's slots after moving to the container's corner; 26.4 draws them in screen space.
        if (containerSpace) code.add(enterContainerSpace(owner));
        code.add(new VarInsnNode(Opcodes.ALOAD, 0));
        code.add(new VarInsnNode(Opcodes.ALOAD, 1));
        if (shape.mouse) {
            code.add(new VarInsnNode(Opcodes.ALOAD, 1));
            code.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, GUI, "mouseX", "()I", false));
            code.add(new VarInsnNode(Opcodes.ALOAD, 1));
            code.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, GUI, "mouseY", "()I", false));
        }
        if (shape.tick) {
            code.add(new VarInsnNode(Opcodes.ALOAD, 1));
            code.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, GUI, "partialTicks", "()F", false));
        }
        code.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, owner, old.name, old.desc, false));
        if (containerSpace) {
            code.add(new VarInsnNode(Opcodes.ALOAD, 1));
            code.add(popPose());
        }
        code.add(new InsnNode(Opcodes.RETURN));
        bridge.maxLocals = 2;
        bridge.maxStack = 5;
        return bridge;
    }

    private static Reshaped reshaped(String name, String desc) {
        for (Reshaped reshaped : RESHAPED) {
            if (reshaped.name().equals(name) && reshaped.oldDesc().equals(desc)) return reshaped;
        }
        return null;
    }

    // The arguments sit on the stack in order; each is stored, then the kept ones are loaded back for the 26.4 call.
    private static void dropArguments(MethodNode method, MethodInsnNode call, Reshaped reshaped) {
        Type[] arguments = Type.getArgumentTypes(reshaped.oldDesc());
        int[] slots = new int[arguments.length];
        int next = method.maxLocals;
        for (int i = 0; i < arguments.length; i++) {
            slots[i] = next;
            next += arguments[i].getSize();
        }
        method.maxLocals = next;
        InsnList code = new InsnList();
        for (int i = arguments.length - 1; i >= 0; i--) {
            code.add(new VarInsnNode(arguments[i].getOpcode(Opcodes.ISTORE), slots[i]));
        }
        for (int i = 0; i < arguments.length; i++) {
            if (reshaped.roles().charAt(i) == 'k') code.add(new VarInsnNode(arguments[i].getOpcode(Opcodes.ILOAD), slots[i]));
        }
        method.instructions.insertBefore(call, code);
        call.desc = reshaped.newDesc();
    }

    // The 26.4 method an old override needs: it calls the old one with the mouse and tick the extractor holds.
    private static MethodNode reshapedBridge(String owner, MethodNode old, Reshaped reshaped) {
        int access = old.access & (Opcodes.ACC_PUBLIC | Opcodes.ACC_PROTECTED);
        MethodNode bridge = new MethodNode(access, old.name, reshaped.newDesc(), null, null);
        InsnList code = bridge.instructions;
        Type[] kept = Type.getArgumentTypes(reshaped.newDesc());
        int[] slots = new int[kept.length];
        for (int i = 0, slot = 1; i < kept.length; slot += kept[i].getSize(), i++) slots[i] = slot;
        code.add(new VarInsnNode(Opcodes.ALOAD, 0));
        // Kept arguments come from the bridge's own parameters in order; the extractor is the first of them.
        int keptIndex = 0;
        for (char role : reshaped.roles().toCharArray()) {
            switch (role) {
                case 'x' -> readFromExtractor(code, "mouseX", "()I");
                case 'y' -> readFromExtractor(code, "mouseY", "()I");
                case 't' -> readFromExtractor(code, "partialTicks", "()F");
                default -> {
                    code.add(new VarInsnNode(kept[keptIndex].getOpcode(Opcodes.ILOAD), slots[keptIndex]));
                    keptIndex++;
                }
            }
        }
        code.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, owner, old.name, old.desc, false));
        code.add(new InsnNode(Opcodes.RETURN));
        return bridge;
    }

    private static void readFromExtractor(InsnList code, String getter, String desc) {
        code.add(new VarInsnNode(Opcodes.ALOAD, 1));
        code.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, GUI, getter, desc, false));
    }

    // graphics.pose().pushMatrix().translate(leftPos, topPos), with the graphics in local 1.
    private static InsnList enterContainerSpace(String owner) {
        InsnList code = new InsnList();
        code.add(new VarInsnNode(Opcodes.ALOAD, 1));
        code.add(pushPose());
        code.add(new VarInsnNode(Opcodes.ALOAD, 1));
        code.add(translateByCorner(owner, false));
        return code;
    }

    // [.., screen, graphics] -> [.., graphics, screen, graphics], with a pose pushed and moved back by the corner, so the
    // popPose after the call finds the graphics.
    private static InsnList enterScreenSpace(String owner) {
        InsnList code = new InsnList();
        code.add(new InsnNode(Opcodes.DUP_X1));
        code.add(new InsnNode(Opcodes.DUP));
        code.add(pushPose());
        code.add(new InsnNode(Opcodes.DUP));
        code.add(translateByCorner(owner, true));
        return code;
    }

    // [.., graphics] -> [..]: pose().pushMatrix(), its result dropped.
    private static InsnList pushPose() {
        InsnList code = new InsnList();
        code.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, GUI, "pose", "()L" + POSE + ";", false));
        code.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, POSE, "pushMatrix", "()L" + POSE + ";", false));
        code.add(new InsnNode(Opcodes.POP));
        return code;
    }

    // [.., graphics] -> [..]: pose().popMatrix(), its result dropped.
    private static InsnList popPose() {
        InsnList code = new InsnList();
        code.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, GUI, "pose", "()L" + POSE + ";", false));
        code.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, POSE, "popMatrix", "()L" + POSE + ";", false));
        code.add(new InsnNode(Opcodes.POP));
        return code;
    }

    // [.., graphics] -> [..]: pose().translate(leftPos, topPos), or by the negated corner, read from this screen.
    private static InsnList translateByCorner(String owner, boolean back) {
        InsnList code = new InsnList();
        code.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, GUI, "pose", "()L" + POSE + ";", false));
        for (String corner : new String[] {"leftPos", "topPos"}) {
            code.add(new VarInsnNode(Opcodes.ALOAD, 0));
            code.add(new FieldInsnNode(Opcodes.GETFIELD, owner, corner, "I"));
            if (back) code.add(new InsnNode(Opcodes.INEG));
            code.add(new InsnNode(Opcodes.I2F));
        }
        code.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, POSE, "translate", "(FF)Lorg/joml/Matrix3x2f;", false));
        code.add(new InsnNode(Opcodes.POP));
        return code;
    }

    // Whether the class is a mod container screen: its first vanilla ancestor is one of 26.3's inventory screens.
    private static boolean isContainerScreen(ClassNode self, Function<String, byte[]> jarClasses) {
        String current = self.superName;
        for (int depth = 0; current != null && depth < 32; depth++) {
            if (current.startsWith("net/minecraft/") || current.startsWith("java/")) return current.startsWith(CONTAINER_SCREENS);
            ClassNode node = read(current, jarClasses);
            if (node == null) return false;
            current = node.superName;
        }
        return false;
    }

    // Whether the call's owner, or a class above it in this jar, still declares the old method itself.
    private static boolean modDeclares(String owner, String name, String desc, ClassNode self,
            Function<String, byte[]> jarClasses) {
        String current = owner;
        for (int depth = 0; current != null && depth < 32; depth++) {
            if (current.startsWith("net/minecraft/") || current.startsWith("com/mojang/")) return false;
            ClassNode node = current.equals(self.name) ? self : read(current, jarClasses);
            if (node == null) return true;
            if (declares(node, name, desc)) return true;
            current = node.superName;
        }
        return true;
    }

    private static ClassNode read(String name, Function<String, byte[]> jarClasses) {
        byte[] bytes = jarClasses.apply(name);
        if (bytes == null) return null;
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        return node;
    }

    private static boolean declares(ClassNode node, String name, String desc) {
        for (MethodNode method : node.methods) {
            if (name.equals(method.name) && desc.equals(method.desc)) return true;
        }
        return false;
    }
}
