/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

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
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.FrameNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.LabelNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;

/** Gives a mod's classes and lambdas the methods a newer host made abstract in an interface or base class, answered as the old host did. */
public final class LegacyAddedAbstractMethods {

    public static final String FLAG = "legacy-added-abstract-methods";

    static final String DYNAMIC_OPS = "com/mojang/serialization/DynamicOps";
    static final String AXIS = "com/mojang/math/Axis";
    static final String VERTEX_CONSUMER = "com/mojang/blaze3d/vertex/VertexConsumer";
    static final String NARRATION_OUTPUT = "net/minecraft/client/gui/narration/NarrationElementOutput";
    static final String NARRATION_TRIGGER = "net/minecraft/client/gui/narration/NarrationTrigger";
    static final String COMPONENT_PATH = "net/minecraft/client/gui/ComponentPath";
    static final String LISTENER = "net/minecraft/client/gui/components/events/GuiEventListener";
    static final String TAB = "net/minecraft/client/gui/components/tabs/Tab";
    static final String SPRITE_SET = "net/minecraft/client/particle/SpriteSet";
    static final String ENUM_ARGUMENT = "net/minecraft/commands/arguments/StringRepresentableArgument";
    static final String CLIENT_ADVANCEMENTS = "net/minecraft/client/multiplayer/ClientAdvancements";
    static final String ADVANCEMENT_LISTENER = CLIENT_ADVANCEMENTS + "$Listener";
    static final String BOOLEANS = RebuiltApiClasses.ROOT + "minecraft/serialization/LegacyDynamicOpsBooleans";
    static final String AXIS_LAMBDA = RebuiltApiClasses.ROOT + "minecraft/math/LegacyAxisLambda";
    static final String TAB_LAYOUT = RebuiltApiClasses.ROOT + "minecraft/client/gui/components/tabs/LegacyTabLayout";
    static final String ENUM_ARGUMENT_TYPES = RebuiltApiClasses.ROOT + "minecraft/commands/LegacyEnumArgumentTypes";
    static final String ADVANCEMENT_UPDATES = RebuiltApiClasses.ROOT + "minecraft/client/multiplayer/LegacyAdvancementUpdates";
    static final String TREE_LISTENER = RebuiltApiClasses.ROOT + "minecraft/client/multiplayer/LegacyAdvancementTreeListener";

    private static final String SPRITE = "Lnet/minecraft/client/renderer/texture/TextureAtlasSprite;";
    private static final String NODE = "Lnet/minecraft/advancements/AdvancementNode;";
    // The lookups a sprite set answers from the sprites it keeps.
    private static final Set<String> SPRITE_LOOKUPS = Set.of("get(II)" + SPRITE,
            "get(Lnet/minecraft/util/RandomSource;)" + SPRITE, "first()" + SPRITE);
    // 26.1's per-node callbacks that an old advancement listener implements, by name and descriptor.
    private static final List<String> TREE_CALLBACKS = List.of("onAddAdvancementRoot(" + NODE + ")V",
            "onRemoveAdvancementRoot(" + NODE + ")V", "onAddAdvancementTask(" + NODE + ")V", "onRemoveAdvancementTask(" + NODE + ")V",
            "onUpdateAdvancementProgress(" + NODE + "Lnet/minecraft/advancements/AdvancementProgress;)V");

    /** One method a host made abstract, its first host, the rebuilt class its body calls, that body, and any other registration. */
    record Gap(String owner, String name, String desc, String firstHost, String helper, Body body,
            Consumer<RetromodTransformer> alsoRegister) {
        Gap(String owner, String name, String desc, String firstHost, String helper, Body body) {
            this(owner, name, desc, firstHost, helper, body, null);
        }

        String flag() {
            return FLAG + ":" + owner + "." + name + desc;
        }
    }

    /** Writes a gap's code for one class, which may read other classes of the jar or host, or answers false to leave it without. */
    @FunctionalInterface
    interface Body {
        boolean write(Gap gap, ClassNode node, InsnList code, Function<String, ClassNode> classes);
    }

    /** A lambda interface that gained abstract methods: built as {@code lambdaIface} and handed to {@code wrapper.wrap}. */
    record LambdaGap(String iface, String sam, String samDesc, String wrapper, String lambdaIface, String wrap) {}

    // Each row was checked with javap on the 26.1.2 to 26.4.1 clients and DFU 9.0.19 to 11.0.22: abstract from its first
    // host, a default or missing before it. An owner is an interface, or an abstract class a mod's class extends.
    static final List<Gap> GAPS = List.of(
            // DFU 10, which 26.2 ships, made both abstract; DFU 9's defaults stored a boolean as a byte.
            new Gap(DYNAMIC_OPS, "createBoolean", "(Z)Ljava/lang/Object;", "26.2", BOOLEANS,
                    LegacyAddedAbstractMethods::callHelper),
            new Gap(DYNAMIC_OPS, "getBooleanValue", "(Ljava/lang/Object;)Lcom/mojang/serialization/DataResult;", "26.2",
                    BOOLEANS, LegacyAddedAbstractMethods::callHelper),
            // The focused end of a path: vanilla's Path asks its child path, and its Leaf answers its own component.
            new Gap(COMPONENT_PATH, "leafComponent", "()L" + LISTENER + ";", "26.2", null,
                    LegacyAddedAbstractMethods::leafOfPath),
            // An axis turns a matrix by its rotation for the angle, the turn 26.3's own axes make.
            new Gap(AXIS, "rotate", "(Lorg/joml/Matrix3f;F)Lorg/joml/Matrix3f;", "26.3", AXIS_LAMBDA,
                    LegacyAddedAbstractMethods::callHelper),
            new Gap(AXIS, "rotate", "(Lorg/joml/Matrix4f;F)Lorg/joml/Matrix4f;", "26.3", AXIS_LAMBDA,
                    LegacyAddedAbstractMethods::callHelper),
            // An old consumer has no third UV element, so setting one changes nothing, as BufferBuilder skips an element
            // its format lacks.
            new Gap(VERTEX_CONSUMER, "setUv3", "(FF)L" + VERTEX_CONSUMER + ";", "26.3", null,
                    LegacyAddedAbstractMethods::returnThis),
            // Any trigger but KEYBOARD narrates the hovered child before the focused one and keeps 26.1's priorities, and
            // SYSTEM is the one no input caused.
            new Gap(NARRATION_OUTPUT, "narrationTrigger", "()L" + NARRATION_TRIGGER + ";", "26.3", null,
                    LegacyAddedAbstractMethods::systemTrigger),
            // An old tab lists and places its own widgets; its layout is those widgets where the tab put them.
            new Gap(TAB, "getLayout", "()Lnet/minecraft/client/gui/layouts/Layout;", "26.2", TAB_LAYOUT,
                    LegacyAddedAbstractMethods::callHelper),
            // 26.3 calls one update where 26.1 called the listener for each node added, removed or progressed.
            new Gap(ADVANCEMENT_LISTENER, "onAdvancementsUpdated", "()V", "26.3", ADVANCEMENT_UPDATES,
                    LegacyAddedAbstractMethods::sendTreeCallbacks, LegacyAddedAbstractMethods::restartOnRegister),
            // A sprite set counts the sprites it keeps.
            new Gap(SPRITE_SET, "size", "()I", "26.4", null, LegacyAddedAbstractMethods::spriteCount),
            // An old enum argument is its own one value, as 26.4's enum arguments are.
            new Gap(ENUM_ARGUMENT, "type", "()Lnet/minecraft/commands/arguments/SerializableArgument$Type;", "26.4",
                    ENUM_ARGUMENT_TYPES, LegacyAddedAbstractMethods::callHelper));

    // Axis had one abstract method before 26.3, so mods built it with lambdas; no other gap type did.
    static final List<LambdaGap> LAMBDAS = List.of(
            new LambdaGap(AXIS, "rotation", "(F)Lorg/joml/Quaternionf;", AXIS_LAMBDA, AXIS_LAMBDA + "$Rotation", "axis"));

    private static final Set<String> PLAIN_BASES = Set.of("java/lang/Object", "java/lang/Record");

    private LegacyAddedAbstractMethods() {}

    /** Turns on the gaps that first appear at {@code step} and that the host declares abstract. */
    public static void register(RetromodTransformer t, String step) {
        register(t, step, ClassResourceInspector::read, RetromodVersion.TARGET_MC_VERSION);
    }

    static void register(RetromodTransformer t, String step, Function<String, ClassNode> host, String target) {
        Set<String> owners = new HashSet<>();
        for (Gap gap : GAPS) {
            if (!gap.firstHost().equals(step) || !hostRequires(gap, host, target)) continue;
            if (gap.helper() != null) RebuiltApiClasses.registerTree(t, gap.helper());
            t.enablePostProcess(FLAG);
            t.enablePostProcess(gap.flag());
            if (gap.alsoRegister() != null) gap.alsoRegister().accept(t);
            owners.add(gap.owner());
        }
        // A lambda of the old single-method interface is built as the rebuilt class's interface, which it wraps.
        for (LambdaGap lambda : LAMBDAS) {
            if (!owners.contains(lambda.iface())) continue;
            RebuiltApiClasses.registerTree(t, lambda.wrapper());
            t.registerLambdaAdapter(lambda.iface(), lambda.sam(), lambda.samDesc(), new RetromodTransformer.LambdaAdapter(
                    lambda.lambdaIface(), lambda.sam(), lambda.samDesc(), lambda.wrapper(), lambda.wrap(),
                    "(L" + lambda.lambdaIface() + ";)L" + lambda.iface() + ";"));
        }
    }

    /** Whether the host declares the gap abstract; a host type that cannot be read, such as DFU offline, goes by the target. */
    static boolean hostRequires(Gap gap, Function<String, ClassNode> host, String target) {
        ClassNode owner = host.apply(gap.owner());
        if (owner == null) return target != null && RetromodVersion.compareMcVersions(target, gap.firstHost()) >= 0;
        return owner.methods.stream().anyMatch(m -> m.name.equals(gap.name()) && m.desc.equals(gap.desc())
                && (m.access & Opcodes.ACC_ABSTRACT) != 0);
    }

    /** The class with each turned-on gap it lacks, when its mod predates the gap's host; else the same array. */
    public static byte[] apply(byte[] classBytes, Predicate<String> enabled, String modVersion) {
        return apply(classBytes, enabled, modVersion, LegacyAddedAbstractMethods::readClass);
    }

    static byte[] apply(byte[] classBytes, Predicate<String> enabled, String modVersion,
            Function<String, ClassNode> classes) {
        if (classBytes == null) return null;
        try {
            ClassReader reader = new ClassReader(classBytes);
            // Most classes list none of these types, so the header decides before the class is read.
            List<Gap> gaps = gapsFor(reader.getSuperName(), reader.getInterfaces(), enabled, modVersion);
            if (gaps.isEmpty()) return classBytes;
            ClassNode node = new ClassNode();
            reader.accept(node, 0);
            // A mixin's target already has the method, and a class in a game package is not the mod's own.
            if (OldRenderShapes.isMixin(node) || node.name.startsWith("net/minecraft/") || node.name.startsWith("com/mojang/")) {
                return classBytes;
            }
            boolean changed = false;
            for (Gap gap : gaps) changed |= add(node, gap, classes);
            if (!changed) return classBytes;
            SafeClassWriter writer = new SafeClassWriter(reader, ClassWriter.COMPUTE_MAXS);
            node.accept(writer);
            return writer.toByteArray();
        } catch (RuntimeException unreadable) {
            return classBytes;
        }
    }

    private static List<Gap> gapsFor(String superName, String[] interfaces, Predicate<String> enabled, String modVersion) {
        List<Gap> gaps = new ArrayList<>();
        for (Gap gap : GAPS) {
            boolean extendsOwner = gap.owner().equals(superName) || List.of(interfaces).contains(gap.owner());
            if (!extendsOwner || !enabled.test(gap.flag())) continue;
            // A mod built for the gap's host or later wrote the method or meant to inherit it, so it keeps its shape.
            if (modVersion != null && RetromodVersion.compareMcVersions(modVersion, gap.firstHost()) >= 0) continue;
            gaps.add(gap);
        }
        return gaps;
    }

    /** Adds one gap's method, unless the class, a superclass or another interface it inherits already has it. */
    private static boolean add(ClassNode node, Gap gap, Function<String, ClassNode> classes) {
        boolean isInterface = (node.access & Opcodes.ACC_INTERFACE) != 0;
        // An interface gets a default method, which needs a Java 8 class file.
        if (isInterface && (node.version & 0xFFFF) < Opcodes.V1_8) return false;
        if (declares(node, gap) || !isInterface && superclassHas(node.superName, gap, classes)) return false;
        // A default from another interface the mod implements answers the call, and an added body would hide it.
        if (superinterfaceHas(node, gap, classes)) return false;
        MethodNode method = new MethodNode(Opcodes.ACC_PUBLIC, gap.name(), gap.desc(), null, null);
        if (!gap.body().write(gap, node, method.instructions, classes)) return false;
        node.methods.add(method);
        return true;
    }

    private static boolean declares(ClassNode node, Gap gap) {
        return node.methods.stream().anyMatch(m -> m.name.equals(gap.name()) && m.desc.equals(gap.desc()));
    }

    /** Whether a superclass, from the jar or the host, declares the method with a body, which the class inherits. */
    private static boolean superclassHas(String superName, Gap gap, Function<String, ClassNode> classes) {
        Set<String> seen = new HashSet<>();
        for (String next = superName; next != null && !next.equals("java/lang/Object") && seen.add(next); ) {
            ClassNode parent = classes.apply(next);
            if (parent == null) return false;
            if (parent.methods.stream().anyMatch(m -> m.name.equals(gap.name()) && m.desc.equals(gap.desc())
                    && (m.access & Opcodes.ACC_ABSTRACT) == 0)) {
                return true;
            }
            next = parent.superName;
        }
        return false;
    }

    /** Whether an interface the class or its superclasses implement, other than the gap's owner, has a default for the method. */
    private static boolean superinterfaceHas(ClassNode node, Gap gap, Function<String, ClassNode> classes) {
        ArrayDeque<String> todo = new ArrayDeque<>(node.interfaces);
        // A superclass's interfaces are inherited too; an unreadable superclass ends that part of the walk.
        Set<String> seen = new HashSet<>();
        for (String next = node.superName; next != null && !PLAIN_BASES.contains(next) && seen.add(next); ) {
            ClassNode parent = classes.apply(next);
            if (parent == null) break;
            todo.addAll(parent.interfaces);
            next = parent.superName;
        }
        while (!todo.isEmpty()) {
            String name = todo.poll();
            if (name.equals(gap.owner()) || !seen.add(name)) continue;
            // Each interface is read as the superclasses are, the jar's own first, then the host's.
            ClassNode iface = classes.apply(name);
            if (iface == null) continue;
            if (iface.methods.stream().anyMatch(m -> m.name.equals(gap.name()) && m.desc.equals(gap.desc())
                    && (m.access & (Opcodes.ACC_ABSTRACT | Opcodes.ACC_STATIC | Opcodes.ACC_PRIVATE)) == 0)) {
                return true;
            }
            todo.addAll(iface.interfaces);
        }
        return false;
    }

    /** A class's shape: the jar's own as the class pass names it, else the host's, else null. */
    private static ClassNode readClass(String name) {
        ClassNode own = RetromodTransformer.readCurrentJarClassShapeForAdapter(name);
        return own != null ? own : ClassResourceInspector.read(name);
    }

    // return Helper.name(this, arguments...): the rebuilt default, which Retromod embeds in the mod beside the class.
    private static boolean callHelper(Gap gap, ClassNode node, InsnList code, Function<String, ClassNode> classes) {
        code.add(new VarInsnNode(Opcodes.ALOAD, 0));
        int slot = 1;
        for (Type argument : Type.getArgumentTypes(gap.desc())) {
            code.add(new VarInsnNode(argument.getOpcode(Opcodes.ILOAD), slot));
            slot += argument.getSize();
        }
        String helperDesc = "(L" + gap.owner() + ";" + gap.desc().substring(1);
        code.add(new MethodInsnNode(Opcodes.INVOKESTATIC, gap.helper(), gap.name(), helperDesc, false));
        code.add(new InsnNode(Type.getReturnType(gap.desc()).getOpcode(Opcodes.IRETURN)));
        return true;
    }

    private static boolean returnThis(Gap gap, ClassNode node, InsnList code, Function<String, ClassNode> classes) {
        code.add(new VarInsnNode(Opcodes.ALOAD, 0));
        code.add(new InsnNode(Opcodes.ARETURN));
        return true;
    }

    private static boolean systemTrigger(Gap gap, ClassNode node, InsnList code, Function<String, ClassNode> classes) {
        code.add(new FieldInsnNode(Opcodes.GETSTATIC, NARRATION_TRIGGER, "SYSTEM", "L" + NARRATION_TRIGGER + ";"));
        code.add(new InsnNode(Opcodes.ARETURN));
        return true;
    }

    // A sprite set counts what its own getSprites() lists, as architectury's do, or the one list its sprite lookups read.
    private static boolean spriteCount(Gap gap, ClassNode node, InsnList code, Function<String, ClassNode> classes) {
        boolean isInterface = (node.access & Opcodes.ACC_INTERFACE) != 0;
        boolean listsSprites = reaches(node, "getSprites", "()Ljava/util/List;", classes);
        FieldNode sprites = listsSprites ? null : spriteList(node);
        if (!listsSprites && sprites == null) return false;
        code.add(new VarInsnNode(Opcodes.ALOAD, 0));
        if (listsSprites) {
            code.add(new MethodInsnNode(isInterface ? Opcodes.INVOKEINTERFACE : Opcodes.INVOKEVIRTUAL, node.name, "getSprites",
                    "()Ljava/util/List;", isInterface));
        } else {
            code.add(new FieldInsnNode(Opcodes.GETFIELD, node.name, sprites.name, sprites.desc));
        }
        code.add(new MethodInsnNode(Opcodes.INVOKEINTERFACE, "java/util/List", "size", "()I", true));
        code.add(new InsnNode(Opcodes.IRETURN));
        return true;
    }

    /** The one List field a class's own sprite lookups read, as vanilla's sprite set keeps its sprites; else null. */
    private static FieldNode spriteList(ClassNode node) {
        if ((node.access & Opcodes.ACC_INTERFACE) != 0) return null;
        Set<String> read = new HashSet<>();
        for (MethodNode method : node.methods) {
            if (!SPRITE_LOOKUPS.contains(method.name + method.desc)) continue;
            for (AbstractInsnNode insn : method.instructions) {
                if (insn instanceof FieldInsnNode field && field.getOpcode() == Opcodes.GETFIELD && field.owner.equals(node.name)
                        && field.desc.equals("Ljava/util/List;")) {
                    read.add(field.name);
                }
            }
        }
        List<FieldNode> lists = node.fields.stream()
                .filter(f -> (f.access & Opcodes.ACC_STATIC) == 0 && read.contains(f.name))
                .toList();
        return lists.size() == 1 ? lists.get(0) : null;
    }

    /** Whether the type, a superclass or an interface it inherits, from the jar or the host, declares an instance method. */
    private static boolean reaches(ClassNode node, String name, String desc, Function<String, ClassNode> classes) {
        ArrayDeque<ClassNode> todo = new ArrayDeque<>(List.of(node));
        Set<String> seen = new HashSet<>();
        while (!todo.isEmpty()) {
            ClassNode each = todo.poll();
            if (!seen.add(each.name)) continue;
            if (each.methods.stream().anyMatch(m -> m.name.equals(name) && m.desc.equals(desc)
                    && (m.access & (Opcodes.ACC_STATIC | Opcodes.ACC_PRIVATE)) == 0)) {
                return true;
            }
            List<String> supers = new ArrayList<>(each.interfaces);
            if (each.superName != null) supers.add(each.superName);
            for (String next : supers) {
                ClassNode parent = classes.apply(next);
                if (parent != null) todo.add(parent);
            }
        }
        return false;
    }

    // An old listener still has 26.1's per-node callbacks; the rebuilt update tells it what changed through them.
    private static boolean sendTreeCallbacks(Gap gap, ClassNode node, InsnList code, Function<String, ClassNode> classes) {
        if ((node.access & Opcodes.ACC_INTERFACE) != 0) return false;
        for (String callback : TREE_CALLBACKS) {
            int split = callback.indexOf('(');
            if (!hasPublicBody(node, callback.substring(0, split), callback.substring(split), classes)) return false;
        }
        // The class already implements the rebuilt interface of those callbacks, so listing it lets the update call them.
        if (!node.interfaces.contains(TREE_LISTENER)) node.interfaces.add(TREE_LISTENER);
        code.add(new VarInsnNode(Opcodes.ALOAD, 0));
        code.add(new MethodInsnNode(Opcodes.INVOKESTATIC, gap.helper(), gap.name(), "(L" + TREE_LISTENER + ";)V", false));
        code.add(new InsnNode(Opcodes.RETURN));
        return true;
    }

    /** Whether the class or a superclass, from the jar or the host, has a public method of this shape with a body. */
    private static boolean hasPublicBody(ClassNode node, String name, String desc, Function<String, ClassNode> classes) {
        Set<String> seen = new HashSet<>();
        for (ClassNode each = node; each != null && seen.add(each.name);
                each = each.superName == null ? null : classes.apply(each.superName)) {
            for (MethodNode method : each.methods) {
                if (method.name.equals(name) && method.desc.equals(desc)) {
                    return (method.access & Opcodes.ACC_PUBLIC) != 0
                            && (method.access & (Opcodes.ACC_ABSTRACT | Opcodes.ACC_STATIC)) == 0;
                }
            }
        }
        return false;
    }

    // 26.1 told a listener of the whole tree when it registered, so the old call starts what it heard over.
    private static void restartOnRegister(RetromodTransformer t) {
        String listener = "L" + ADVANCEMENT_LISTENER + ";";
        t.registerWrappingMethodRedirect(CLIENT_ADVANCEMENTS, "setListener", "(" + listener + ")V", ADVANCEMENT_UPDATES,
                "setListener", "(L" + CLIENT_ADVANCEMENTS + ";" + listener + ")V");
        // The host still has setListener, and a mod built for 26.3 or later wrote its listener for the one update call.
        t.limitRedirectToModsBefore(CLIENT_ADVANCEMENTS, "setListener", "(" + listener + ")V", "26.3");
    }

    // A class shaped like vanilla's Path, with one child path, answers the child's leaf; one with none is its own leaf.
    private static boolean leafOfPath(Gap gap, ClassNode node, InsnList code, Function<String, ClassNode> classes) {
        // An interface or a subclass could keep its child elsewhere, so only a plain class decides from its own fields.
        if ((node.access & Opcodes.ACC_INTERFACE) != 0 || !PLAIN_BASES.contains(node.superName)) return false;
        List<FieldNode> children = node.fields.stream()
                .filter(f -> (f.access & Opcodes.ACC_STATIC) == 0 && holdsPath(f.desc, classes))
                .toList();
        if (children.size() > 1) return false;
        if (children.isEmpty()) {
            ownComponent(code);
            return true;
        }
        FieldNode child = children.get(0);
        // The last node of a mod's own chain often holds a null child, and then it is the leaf itself.
        LabelNode hasChild = new LabelNode();
        code.add(new VarInsnNode(Opcodes.ALOAD, 0));
        code.add(new FieldInsnNode(Opcodes.GETFIELD, node.name, child.name, child.desc));
        code.add(new JumpInsnNode(Opcodes.IFNONNULL, hasChild));
        ownComponent(code);
        code.add(hasChild);
        code.add(new FrameNode(Opcodes.F_SAME, 0, null, 0, null));
        code.add(new VarInsnNode(Opcodes.ALOAD, 0));
        code.add(new FieldInsnNode(Opcodes.GETFIELD, node.name, child.name, child.desc));
        code.add(new MethodInsnNode(Opcodes.INVOKEINTERFACE, COMPONENT_PATH, gap.name(), gap.desc(), true));
        code.add(new InsnNode(Opcodes.ARETURN));
        return true;
    }

    /** Returns this path's own component, as vanilla's Leaf does. */
    private static void ownComponent(InsnList code) {
        code.add(new VarInsnNode(Opcodes.ALOAD, 0));
        code.add(new MethodInsnNode(Opcodes.INVOKEINTERFACE, COMPONENT_PATH, "component", "()L" + LISTENER + ";", true));
        code.add(new InsnNode(Opcodes.ARETURN));
    }

    /** Whether a field of this type holds a path: ComponentPath, vanilla's Path or Leaf, or a class that implements it. */
    private static boolean holdsPath(String desc, Function<String, ClassNode> classes) {
        if (desc.charAt(0) != 'L') return false;
        String type = desc.substring(1, desc.length() - 1);
        if (type.equals(COMPONENT_PATH) || type.equals(COMPONENT_PATH + "$Path") || type.equals(COMPONENT_PATH + "$Leaf")) {
            return true;
        }
        // A mod's own path class counts when it or a supertype lists ComponentPath; no JDK class does.
        ArrayDeque<String> todo = new ArrayDeque<>(List.of(type));
        Set<String> seen = new HashSet<>();
        while (!todo.isEmpty()) {
            String name = todo.poll();
            if (name.startsWith("java/") || !seen.add(name)) continue;
            ClassNode each = classes.apply(name);
            if (each == null) continue;
            if (each.interfaces.contains(COMPONENT_PATH)) return true;
            if (each.superName != null) todo.add(each.superName);
            todo.addAll(each.interfaces);
        }
        return false;
    }
}
