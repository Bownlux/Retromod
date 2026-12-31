/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.RetromodTransformer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Handle;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.commons.ClassRemapper;
import org.objectweb.asm.commons.SimpleRemapper;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.util.CheckClassAdapter;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.InvocationTargetException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.*;

/** Old classes and Axis lambdas get the methods 26.2 and 26.3 made abstract, answered as the old host did. */
class LegacyAddedAbstractMethodsTest {

    private static final String SELF = LegacyAddedAbstractMethodsTest.class.getName().replace('.', '/');
    private static final String DATA_RESULT = "com/mojang/serialization/DataResult";
    private static final String MATRIX3 = "org/joml/Matrix3f";
    private static final String MATRIX4 = "org/joml/Matrix4f";

    // The stand-ins below are compiled as nested types and renamed into the host names they stand for.
    private static final Map<String, String> HOST_NAMES = Map.of(
            SELF + "$OldDynamicOps", LegacyAddedAbstractMethods.DYNAMIC_OPS,
            SELF + "$NewDynamicOps", LegacyAddedAbstractMethods.DYNAMIC_OPS,
            SELF + "$DataResult", DATA_RESULT,
            SELF + "$OldAxis", LegacyAddedAbstractMethods.AXIS,
            SELF + "$NewAxis", LegacyAddedAbstractMethods.AXIS,
            SELF + "$Quaternionfc", "org/joml/Quaternionfc",
            SELF + "$Quaternionf", "org/joml/Quaternionf",
            SELF + "$Matrix3f", MATRIX3,
            SELF + "$Matrix4f", MATRIX4);

    private final RetromodTransformer transformer = RetromodTransformer.getInstance();

    @BeforeEach
    @AfterEach
    void reset() {
        transformer.clearRedirectsForTesting();
        transformer.setModSourceVersion(null);
    }

    @Test
    @DisplayName("an old DynamicOps answers createBoolean and getBooleanValue as DFU 9's defaults did")
    void dynamicOpsGetDfu9Booleans() throws Exception {
        LegacyAddedAbstractMethods.register(transformer, "26.2", hostOf(NewDynamicOps.class), "26.4.1");
        transformer.setModSourceVersion("26.1");
        String ops = SELF + "$OldOps";
        Map<String, byte[]> classes = hostClasses(NewDynamicOps.class, DataResult.class, Success.class, Failure.class);

        // Untranslated, the old class fails as it does on 26.4.1.
        classes.put(ops, renamed(OldOps.class));
        Object old = load(childFirst(classes), ops).getConstructor().newInstance();
        InvocationTargetException missing = assertThrows(InvocationTargetException.class,
                () -> call(old, "createBoolean", boolean.class, true));
        assertInstanceOf(AbstractMethodError.class, missing.getCause());

        classes.put(ops, transformer.transformClass(renamed(OldOps.class), ops));
        classes.putAll(transformer.getSyntheticClasses());
        Object translated = load(childFirst(classes), ops).getConstructor().newInstance();
        assertEquals((byte) 1, call(translated, "createBoolean", boolean.class, true), "true is the byte 1");
        assertEquals((byte) 0, call(translated, "createBoolean", boolean.class, false), "false is the byte 0");
        assertEquals(Optional.of(true), result(call(translated, "getBooleanValue", Object.class, 3)));
        assertEquals(Optional.of(false), result(call(translated, "getBooleanValue", Object.class, 0)));
        assertEquals(Optional.of(false), result(call(translated, "getBooleanValue", Object.class, 256)),
                "only the low byte counts, as in DFU 9");
        assertEquals(Optional.empty(), result(call(translated, "getBooleanValue", Object.class, "yes")),
                "a value that is no number keeps the ops class's own error");
    }

    @Test
    @DisplayName("an Axis lambda and a named Axis turn a matrix by the rotation they give")
    void axisLambdasAndClassesRotateMatrices() throws Exception {
        LegacyAddedAbstractMethods.register(transformer, "26.3", hostOf(NewAxis.class), "26.4.1");
        transformer.setModSourceVersion("26.1");
        Map<String, byte[]> classes = hostClasses(NewAxis.class, Quaternionfc.class, Quaternionf.class, Matrix3f.class,
                Matrix4f.class);
        String axes = SELF + "$OldAxes";
        String named = SELF + "$OldNamedAxis";
        classes.put(axes, transformer.transformClass(renamed(OldAxes.class), axes));
        classes.put(named, transformer.transformClass(renamed(OldNamedAxis.class), named));
        classes.putAll(transformer.getSyntheticClasses());

        ClassLoader loader = childFirst(classes);
        Class<?> axis = load(loader, LegacyAddedAbstractMethods.AXIS);
        Class<?> matrix3 = load(loader, MATRIX3);
        Class<?> matrix4 = load(loader, MATRIX4);
        Object lambda = load(loader, axes).getField("XP").get(null);
        assertTrue(axis.isInstance(lambda), "the wrapped lambda is still an Axis");
        Object quaternion = axis.getMethod("rotation", float.class).invoke(lambda, 0.5f);
        assertEquals(0.5f, quaternion.getClass().getField("angle").getFloat(quaternion), "rotation runs the lambda");

        Object m3 = matrix3.getConstructor().newInstance();
        assertSame(m3, axis.getMethod("rotate", matrix3, float.class).invoke(lambda, m3, 0.25f), "rotate returns the matrix");
        assertEquals(0.25f, matrix3.getField("turned").getFloat(m3));
        Object m4 = matrix4.getConstructor().newInstance();
        axis.getMethod("rotate", matrix4, float.class).invoke(lambda, m4, 0.75f);
        assertEquals(0.75f, matrix4.getField("turned").getFloat(m4));

        Object own = load(loader, named).getConstructor().newInstance();
        Object turned = matrix3.getConstructor().newInstance();
        axis.getMethod("rotate", matrix3, float.class).invoke(own, turned, 0.25f);
        assertEquals(0.5f, matrix3.getField("turned").getFloat(turned), "a named axis turns by its own rotation");
    }

    @Test
    @DisplayName("a readable host decides; an unreadable one goes by the target")
    void hostDecides() {
        LegacyAddedAbstractMethods.Gap createBoolean = gap(LegacyAddedAbstractMethods.DYNAMIC_OPS, "createBoolean");
        assertTrue(LegacyAddedAbstractMethods.hostRequires(createBoolean, hostOf(NewDynamicOps.class), "26.1"),
                "DFU 10 or newer on the classpath");
        ClassNode dfu9 = shapeOf(NewDynamicOps.class);
        dfu9.methods.forEach(m -> m.access &= ~Opcodes.ACC_ABSTRACT);
        assertFalse(LegacyAddedAbstractMethods.hostRequires(createBoolean, name -> dfu9, "26.4.1"),
                "DFU 9's default needs nothing");
        assertTrue(LegacyAddedAbstractMethods.hostRequires(createBoolean, name -> null, "26.2"));
        assertFalse(LegacyAddedAbstractMethods.hostRequires(createBoolean, name -> null, "26.1.2"));
    }

    @Test
    @DisplayName("each step turns on only the gaps its host added, and the Axis lambda only with them")
    void stepsTurnOnTheirOwnGaps() {
        LegacyAddedAbstractMethods.register(transformer, "26.3", name -> null, "26.4.1");
        assertTrue(transformer.isPostProcessEnabled(gap(LegacyAddedAbstractMethods.VERTEX_CONSUMER, "setUv3").flag()));
        assertFalse(transformer.isPostProcessEnabled(gap(LegacyAddedAbstractMethods.DYNAMIC_OPS, "createBoolean").flag()));
        assertTrue(transformer.getSyntheticClasses().containsKey(LegacyAddedAbstractMethods.AXIS_LAMBDA + "$Rotation"));

        transformer.clearRedirectsForTesting();
        LegacyAddedAbstractMethods.register(transformer, "26.3", name -> null, "26.2");
        assertFalse(transformer.isPostProcessEnabled(LegacyAddedAbstractMethods.FLAG), "a 26.2 host has none of them");
        assertFalse(transformer.getSyntheticClasses().containsKey(LegacyAddedAbstractMethods.AXIS_LAMBDA));
    }

    @Test
    @DisplayName("an old vertex consumer and an interface over it return themselves from setUv3; a mixin is left alone")
    void vertexConsumersIgnoreUv3() {
        String consumer = LegacyAddedAbstractMethods.VERTEX_CONSUMER;
        MethodNode own = added(apply(type("mod/Wrapper", Opcodes.ACC_PUBLIC, consumer), "26.1"), "setUv3");
        assertEquals(List.of(Opcodes.ALOAD, Opcodes.ARETURN), opcodes(own));

        MethodNode inherited = added(apply(type("mod/QuadConsumer", Opcodes.ACC_PUBLIC | Opcodes.ACC_INTERFACE
                | Opcodes.ACC_ABSTRACT, consumer), "26.1"), "setUv3");
        assertEquals(0, inherited.access & Opcodes.ACC_ABSTRACT, "an interface gets a default method");

        ClassWriter mixin = typeWriter("mod/mixin/BufferBuilderMixin", Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, consumer);
        mixin.visitAnnotation("Lorg/spongepowered/asm/mixin/Mixin;", false).visitEnd();
        byte[] mixinBytes = finish(mixin);
        assertSame(mixinBytes, apply(mixinBytes, "26.1"), "the mixin's target already has the method");
    }

    @Test
    @DisplayName("a mod built for the gap's host, a class that declares the method and one whose superclass has it keep their shape")
    void ownAndInheritedMethodsWin() {
        byte[] wrapper = type("mod/Wrapper", Opcodes.ACC_PUBLIC, LegacyAddedAbstractMethods.VERTEX_CONSUMER);
        assertSame(wrapper, apply(wrapper, "26.3"));
        assertNotSame(wrapper, apply(wrapper, null), "a mod of unknown version gets it");

        ClassWriter declared = typeWriter("mod/Declared", Opcodes.ACC_PUBLIC, LegacyAddedAbstractMethods.VERTEX_CONSUMER);
        method(declared, "setUv3", "(FF)L" + LegacyAddedAbstractMethods.VERTEX_CONSUMER + ";");
        byte[] declaredBytes = finish(declared);
        assertSame(declaredBytes, apply(declaredBytes, "26.1"));

        ClassWriter child = new ClassWriter(0);
        child.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, "mod/Child", null, "mod/Base",
                new String[]{LegacyAddedAbstractMethods.VERTEX_CONSUMER});
        byte[] childBytes = finish(child);
        ClassNode base = new ClassNode();
        base.name = "mod/Base";
        base.superName = "java/lang/Object";
        base.methods.add(new MethodNode(Opcodes.ACC_PUBLIC, "setUv3", "(FF)L" + LegacyAddedAbstractMethods.VERTEX_CONSUMER + ";",
                null, null));
        assertSame(childBytes, LegacyAddedAbstractMethods.apply(childBytes, flag -> true, "26.1",
                name -> name.equals("mod/Base") ? base : null));
    }

    @Test
    @DisplayName("a default from another interface the class, its superclass or the interface inherits keeps the call; a static one does not")
    void superinterfaceDefaultsWin() {
        String consumer = LegacyAddedAbstractMethods.VERTEX_CONSUMER;
        String uv3 = "(FF)L" + consumer + ";";
        Map<String, ClassNode> shapes = new HashMap<>();
        // A mod interface with its own default setUv3, read from the jar, and one with only a static of that shape.
        shapes.put("mod/Uv3Default", shape("mod/Uv3Default", Opcodes.ACC_PUBLIC | Opcodes.ACC_INTERFACE | Opcodes.ACC_ABSTRACT,
                "java/lang/Object", new MethodNode(Opcodes.ACC_PUBLIC, "setUv3", uv3, null, null)));
        shapes.put("mod/Uv3Static", shape("mod/Uv3Static", Opcodes.ACC_PUBLIC | Opcodes.ACC_INTERFACE | Opcodes.ACC_ABSTRACT,
                "java/lang/Object", new MethodNode(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "setUv3", uv3, null, null)));
        // It reaches a class through an interface it extends, or through a superclass that implements it.
        shapes.put("mod/Uv3Child", shape("mod/Uv3Child", Opcodes.ACC_PUBLIC | Opcodes.ACC_INTERFACE | Opcodes.ACC_ABSTRACT,
                "java/lang/Object", null, "mod/Uv3Default"));
        shapes.put("mod/DefaultBase", shape("mod/DefaultBase", Opcodes.ACC_PUBLIC, "java/lang/Object", null, "mod/Uv3Default"));
        Function<String, ClassNode> classes = shapes::get;

        for (byte[] keeps : List.of(
                implementing("mod/Both", Opcodes.ACC_PUBLIC, "java/lang/Object", consumer, "mod/Uv3Default"),
                implementing("mod/Deep", Opcodes.ACC_PUBLIC, "java/lang/Object", consumer, "mod/Uv3Child"),
                implementing("mod/Child", Opcodes.ACC_PUBLIC, "mod/DefaultBase", consumer),
                implementing("mod/Quads", Opcodes.ACC_PUBLIC | Opcodes.ACC_INTERFACE | Opcodes.ACC_ABSTRACT, "java/lang/Object",
                        consumer, "mod/Uv3Default"))) {
            assertSame(keeps, LegacyAddedAbstractMethods.apply(keeps, flag -> true, "26.1", classes),
                    "the inherited default answers setUv3: " + new ClassReader(keeps).getClassName());
        }
        byte[] staticOnly = implementing("mod/StaticOnly", Opcodes.ACC_PUBLIC, "java/lang/Object", consumer, "mod/Uv3Static");
        assertEquals(List.of(Opcodes.ALOAD, Opcodes.ARETURN),
                opcodes(added(LegacyAddedAbstractMethods.apply(staticOnly, flag -> true, "26.1", classes), "setUv3")),
                "a static method is not inherited, so the class still needs the body");
    }

    @Test
    @DisplayName("a child kept as vanilla's Path or Leaf, or as a mod class that implements ComponentPath, counts as the one child path")
    void typedChildPathsCount() {
        String path = LegacyAddedAbstractMethods.COMPONENT_PATH;
        // A mod's own path class, and a class beside it that is no path.
        Map<String, ClassNode> shapes = new HashMap<>();
        shapes.put("mod/OwnPath", shape("mod/OwnPath", Opcodes.ACC_PUBLIC, "java/lang/Object", null, path));
        shapes.put("mod/SubPath", shape("mod/SubPath", Opcodes.ACC_PUBLIC, "mod/OwnPath", null));
        shapes.put("mod/Label", shape("mod/Label", Opcodes.ACC_PUBLIC, "java/lang/Object", null));
        Function<String, ClassNode> classes = shapes::get;

        for (String child : List.of(path + "$Path", path + "$Leaf", "mod/OwnPath", "mod/SubPath")) {
            byte[] one = withFields("mod/Layered", path, "L" + child + ";", "Lmod/Label;");
            MethodNode leaf = added(LegacyAddedAbstractMethods.apply(one, flag -> true, "26.1", classes), "leafComponent");
            FieldInsnNode read = first(leaf, FieldInsnNode.class);
            assertEquals("f0:L" + child + ";", read.name + ":" + read.desc, "the one child path is " + child);
            assertEquals("leafComponent", last(leaf, MethodInsnNode.class).name);
        }
        byte[] two = withFields("mod/TwoKinds", path, "L" + path + "$Path;", "Lmod/OwnPath;");
        assertSame(two, LegacyAddedAbstractMethods.apply(two, flag -> true, "26.1", classes), "two child paths leave the leaf unclear");
        byte[] none = withFields("mod/Labelled", path, "Lmod/Label;");
        assertEquals("component", first(added(LegacyAddedAbstractMethods.apply(none, flag -> true, "26.1", classes), "leafComponent"),
                MethodInsnNode.class).name, "a field that holds no path leaves the class its own leaf");
    }

    @Test
    @DisplayName("an Axis lambda named in intermediary or SRG that captures a value is wrapped and turns by its rotation")
    void obfuscatedAxisLambdasAreWrapped() throws Exception {
        // Fabric names Axis class_7833 and keeps rotation; Forge 1.20.1 keeps the class and names rotation m_252961_.
        String[][] namings = {
            {"net/minecraft/class_7833", "rotation", "1.21.1"},
            {LegacyAddedAbstractMethods.AXIS, "m_252961_", "1.20.1"},
        };
        String target = com.retromod.core.RetromodVersion.TARGET_MC_VERSION;
        com.retromod.core.RetromodVersion.TARGET_MC_VERSION = "26.4.1";
        try {
            for (String[] naming : namings) assertAxisLambdaWrapped(naming[0], naming[1], naming[2]);
        } finally {
            com.retromod.core.RetromodVersion.TARGET_MC_VERSION = target;
        }
    }

    // Transforms one naming's scaled-axis lambda, checks it calls the wrapper, and runs it against the 26.3 Axis.
    private void assertAxisLambdaWrapped(String axisName, String samName, String modVersion) throws Exception {
        transformer.clearRedirectsForTesting();
        if (axisName.startsWith("net/")) {
            com.retromod.mapping.IntermediaryToMojangMapper.applyTo(transformer);
        } else {
            com.retromod.mapping.SrgToMojangMapper.getInstance().applyTo(transformer);
        }
        LegacyAddedAbstractMethods.register(transformer, "26.3", hostOf(NewAxis.class), "26.4.1");
        transformer.setModSourceVersion(modVersion);
        String axes = "mod/ScaledAxes";
        byte[] translated = transformer.transformClass(scaledAxis(axes, axisName, samName), axes);

        String wrap = LegacyAddedAbstractMethods.AXIS_LAMBDA + ".axis(L" + LegacyAddedAbstractMethods.AXIS_LAMBDA + "$Rotation;)L"
                + LegacyAddedAbstractMethods.AXIS + ";";
        MethodInsnNode call = first(method(translated, "scaled"), MethodInsnNode.class);
        assertEquals(wrap, call.owner + "." + call.name + call.desc, samName + " on " + axisName + " goes through the wrapper");

        Map<String, byte[]> classes = hostClasses(NewAxis.class, Quaternionfc.class, Quaternionf.class, Matrix3f.class, Matrix4f.class);
        classes.put(axes, translated);
        classes.putAll(transformer.getSyntheticClasses());
        ClassLoader loader = childFirst(classes);
        Class<?> axis = load(loader, LegacyAddedAbstractMethods.AXIS);
        Object scaled = load(loader, axes).getMethod("scaled", float.class).invoke(null, 3f);
        Object quaternion = axis.getMethod("rotation", float.class).invoke(scaled, 0.5f);
        assertEquals(1.5f, quaternion.getClass().getField("angle").getFloat(quaternion), "the captured scale reaches the lambda body");
        Class<?> matrix3 = load(loader, MATRIX3);
        Object turned = matrix3.getConstructor().newInstance();
        axis.getMethod("rotate", matrix3, float.class).invoke(scaled, turned, 0.25f);
        assertEquals(0.75f, matrix3.getField("turned").getFloat(turned), "rotate turns by the captured rotation");
    }

    @Test
    @DisplayName("narrationTrigger answers SYSTEM, which keeps 26.1's hovered-first narration")
    void narrationOutputsAnswerSystem() {
        MethodNode trigger = added(apply(type("mod/Narrator", Opcodes.ACC_PUBLIC,
                LegacyAddedAbstractMethods.NARRATION_OUTPUT), "26.1"), "narrationTrigger");
        FieldInsnNode read = first(trigger, FieldInsnNode.class);
        assertEquals(LegacyAddedAbstractMethods.NARRATION_TRIGGER + ".SYSTEM", read.owner + "." + read.name);
    }

    @Test
    @DisplayName("a path with one child path asks it for the leaf, one with none answers its component, and others are left alone")
    void componentPathsFindTheirLeaf() {
        String path = LegacyAddedAbstractMethods.COMPONENT_PATH;
        ClassWriter layered = typeWriter("mod/Layered", Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL, path);
        layered.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "childPath", "L" + path + ";", null, null).visitEnd();
        MethodNode child = added(apply(finish(layered), "26.1"), "leafComponent");
        assertEquals("childPath", first(child, FieldInsnNode.class).name);
        assertEquals("leafComponent", last(child, MethodInsnNode.class).name);

        MethodNode leaf = added(apply(type("mod/Leaf", Opcodes.ACC_PUBLIC, path), "26.1"), "leafComponent");
        assertEquals("component", first(leaf, MethodInsnNode.class).name);

        ClassWriter twoPaths = typeWriter("mod/TwoPaths", Opcodes.ACC_PUBLIC, path);
        twoPaths.visitField(Opcodes.ACC_PRIVATE, "first", "L" + path + ";", null, null).visitEnd();
        twoPaths.visitField(Opcodes.ACC_PRIVATE, "second", "L" + path + ";", null, null).visitEnd();
        byte[] twoBytes = finish(twoPaths);
        assertSame(twoBytes, apply(twoBytes, "26.1"), "two child paths leave the leaf unclear");
    }

    @Test
    @DisplayName("a mod's own path chain answers the last node's component when that node holds no child")
    void ownPathChainEndsAtItsLastNode() throws Exception {
        String path = LegacyAddedAbstractMethods.COMPONENT_PATH;
        String listener = LegacyAddedAbstractMethods.LISTENER;
        Map<String, byte[]> classes = new HashMap<>();
        classes.put(listener, interfaceOf(listener));
        classes.put(path, interfaceOf(path, "component", "()L" + listener + ";", "leafComponent", "()L" + listener + ";"));
        classes.put("mod/Widget", widgetClass("mod/Widget", listener));
        // The jar tells the adapter that the child field's own type is a path.
        ClassNode chainShape = shape("mod/Chain", Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL, "java/lang/Object", null, path);
        byte[] chain = LegacyAddedAbstractMethods.apply(chainNode("mod/Chain", path, listener), flag -> true, "26.1",
                name -> name.equals("mod/Chain") ? chainShape : null);
        assertEquals("child", first(added(chain, "leafComponent"), FieldInsnNode.class).name, "the self-typed field is the child path");
        new ClassReader(chain).accept(new CheckClassAdapter(new ClassWriter(0), true), 0);
        classes.put("mod/Chain", chain);
        ClassLoader loader = childFirst(classes);

        Class<?> node = load(loader, "mod/Chain");
        Class<?> widget = load(loader, "mod/Widget");
        Object inner = widgetInstance(widget);
        Object outer = widgetInstance(widget);
        Object last = node.getConstructor(Object.class, node).newInstance(inner, null);
        Object first = node.getConstructor(Object.class, node).newInstance(outer, last);
        Class<?> pathType = load(loader, path);
        assertSame(inner, pathType.getMethod("leafComponent").invoke(first), "the chain's leaf is the last node's widget");
        assertSame(inner, pathType.getMethod("leafComponent").invoke(last), "a node with no child is its own leaf");
    }

    // ---- Stand-ins compiled here and renamed into host names ----

    /** DynamicOps as DFU 9 let an old class compile: the boolean methods were defaults it never wrote. */
    public interface OldDynamicOps<T> {
        T createByte(byte value);
        DataResult<Number> getNumberValue(T input);
    }

    /** DynamicOps from DFU 10, which 26.2 ships. */
    public interface NewDynamicOps<T> {
        T createByte(byte value);
        DataResult<Number> getNumberValue(T input);
        T createBoolean(boolean value);
        DataResult<Boolean> getBooleanValue(T input);
    }

    public interface DataResult<R> {
        <R2> DataResult<R2> map(Function<? super R, ? extends R2> function);
        Optional<R> result();
    }

    public static final class Success<R> implements DataResult<R> {
        private final R value;

        public Success(R value) {
            this.value = value;
        }

        @Override
        public <R2> DataResult<R2> map(Function<? super R, ? extends R2> function) {
            return new Success<>(function.apply(value));
        }

        @Override
        public Optional<R> result() {
            return Optional.of(value);
        }
    }

    public static final class Failure<R> implements DataResult<R> {
        @Override
        @SuppressWarnings("unchecked")
        public <R2> DataResult<R2> map(Function<? super R, ? extends R2> function) {
            return (DataResult<R2>) this;
        }

        @Override
        public Optional<R> result() {
            return Optional.empty();
        }
    }

    /** An ops class written for DFU 9, as placeholder-api's StringArgOps is. */
    public static final class OldOps implements OldDynamicOps<Object> {
        @Override
        public Object createByte(byte value) {
            return value;
        }

        @Override
        public DataResult<Number> getNumberValue(Object input) {
            return input instanceof Number number ? new Success<>(number) : new Failure<>();
        }
    }

    public interface Quaternionfc {
    }

    public static final class Quaternionf implements Quaternionfc {
        public final float angle;

        public Quaternionf(float angle) {
            this.angle = angle;
        }
    }

    public static final class Matrix3f {
        public float turned;

        public Matrix3f rotate(Quaternionfc rotation) {
            turned += ((Quaternionf) rotation).angle;
            return this;
        }
    }

    public static final class Matrix4f {
        public float turned;

        public Matrix4f rotate(Quaternionfc rotation) {
            turned += ((Quaternionf) rotation).angle;
            return this;
        }
    }

    /** Axis before 26.3: one abstract method, so mods wrote it as a lambda. */
    public interface OldAxis {
        Quaternionf rotation(float angle);
    }

    /** Axis from 26.3. */
    public interface NewAxis {
        Quaternionf rotation(float angle);
        Matrix3f rotate(Matrix3f matrix, float angle);
        Matrix4f rotate(Matrix4f matrix, float angle);
    }

    /** TRansition's MathUtil: axes built as lambdas. */
    public static final class OldAxes {
        public static final OldAxis XP = angle -> new Quaternionf(angle);
    }

    public static final class OldNamedAxis implements OldAxis {
        @Override
        public Quaternionf rotation(float angle) {
            return new Quaternionf(angle * 2);
        }
    }

    // ---- Helpers ----

    private static LegacyAddedAbstractMethods.Gap gap(String owner, String name) {
        return LegacyAddedAbstractMethods.GAPS.stream().filter(g -> g.owner().equals(owner) && g.name().equals(name))
                .findFirst().orElseThrow();
    }

    private static byte[] apply(byte[] bytes, String modVersion) {
        return LegacyAddedAbstractMethods.apply(bytes, flag -> true, modVersion, name -> null);
    }

    /** The one method the adapter added, after checking the class still reads as valid. */
    private static MethodNode added(byte[] bytes, String name) {
        new ClassReader(bytes).accept(new CheckClassAdapter(new ClassWriter(0), false), 0);
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        return node.methods.stream().filter(m -> m.name.equals(name)).findFirst()
                .orElseThrow(() -> new AssertionError(name + " was not added"));
    }

    private static <T extends AbstractInsnNode> T last(MethodNode method, Class<T> kind) {
        T found = null;
        for (AbstractInsnNode insn : method.instructions) {
            if (kind.isInstance(insn)) found = kind.cast(insn);
        }
        if (found == null) throw new AssertionError("no " + kind.getSimpleName() + " in " + method.name);
        return found;
    }

    private static <T extends AbstractInsnNode> T first(MethodNode method, Class<T> kind) {
        for (AbstractInsnNode insn : method.instructions) {
            if (kind.isInstance(insn)) return kind.cast(insn);
        }
        throw new AssertionError("no " + kind.getSimpleName() + " in " + method.name);
    }

    private static List<Integer> opcodes(MethodNode method) {
        return java.util.Arrays.stream(method.instructions.toArray()).map(AbstractInsnNode::getOpcode)
                .filter(opcode -> opcode >= 0).toList();
    }

    /** A class or interface shape as the jar or the host would give it, with an optional method. */
    private static ClassNode shape(String name, int access, String superName, MethodNode method, String... interfaces) {
        ClassNode node = new ClassNode();
        node.name = name;
        node.access = access;
        node.superName = superName;
        node.interfaces.addAll(List.of(interfaces));
        if (method != null) node.methods.add(method);
        return node;
    }

    /** A public interface with the given abstract methods, as name and descriptor pairs. */
    private static byte[] interfaceOf(String name, String... methods) {
        ClassWriter cw = new ClassWriter(0);
        cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC | Opcodes.ACC_INTERFACE | Opcodes.ACC_ABSTRACT, name, null, "java/lang/Object", null);
        for (int i = 0; i < methods.length; i += 2) {
            cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, methods[i], methods[i + 1], null, null).visitEnd();
        }
        return finish(cw);
    }

    /** {@code final class name implements ComponentPath { Object widget; name child; component() returns widget }}, built for 26.1. */
    private static byte[] chainNode(String name, String path, String listener) {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL, name, null, "java/lang/Object", new String[]{path});
        cw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "widget", "Ljava/lang/Object;", null, null).visitEnd();
        cw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "child", "L" + name + ";", null, null).visitEnd();
        MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "(Ljava/lang/Object;L" + name + ";)V", null, null);
        init.visitCode();
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitVarInsn(Opcodes.ALOAD, 1);
        init.visitFieldInsn(Opcodes.PUTFIELD, name, "widget", "Ljava/lang/Object;");
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitVarInsn(Opcodes.ALOAD, 2);
        init.visitFieldInsn(Opcodes.PUTFIELD, name, "child", "L" + name + ";");
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();
        MethodVisitor component = cw.visitMethod(Opcodes.ACC_PUBLIC, "component", "()L" + listener + ";", null, null);
        component.visitCode();
        component.visitVarInsn(Opcodes.ALOAD, 0);
        component.visitFieldInsn(Opcodes.GETFIELD, name, "widget", "Ljava/lang/Object;");
        component.visitTypeInsn(Opcodes.CHECKCAST, listener);
        component.visitInsn(Opcodes.ARETURN);
        component.visitMaxs(0, 0);
        component.visitEnd();
        return finish(cw);
    }

    /** A public class with a no-argument constructor that implements the given interface. */
    private static byte[] widgetClass(String name, String iface) {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, name, null, "java/lang/Object", new String[]{iface});
        MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();
        return finish(cw);
    }

    private static Object widgetInstance(Class<?> widget) throws Exception {
        return widget.getConstructor().newInstance();
    }

    private static byte[] implementing(String name, int access, String superName, String... interfaces) {
        ClassWriter cw = new ClassWriter(0);
        cw.visit(Opcodes.V21, access, name, null, superName, interfaces);
        return finish(cw);
    }

    /** A final path class with one instance field per descriptor, named f0, f1 and so on. */
    private static byte[] withFields(String name, String iface, String... fieldDescs) {
        ClassWriter cw = typeWriter(name, Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL, iface);
        for (int i = 0; i < fieldDescs.length; i++) {
            cw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "f" + i, fieldDescs[i], null, null).visitEnd();
        }
        return finish(cw);
    }

    /** {@code static Axis scaled(float scale) { return angle -> new Quaternionf(angle * scale); }} under the given Axis names. */
    private static byte[] scaledAxis(String name, String axis, String sam) {
        String quaternion = "org/joml/Quaternionf";
        String body = "(FF)L" + quaternion + ";";
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, name, null, "java/lang/Object", null);
        MethodVisitor scaled = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "scaled", "(F)L" + axis + ";", null, null);
        scaled.visitCode();
        scaled.visitVarInsn(Opcodes.FLOAD, 0);
        scaled.visitInvokeDynamicInsn(sam, "(F)L" + axis + ";", new Handle(Opcodes.H_INVOKESTATIC, "java/lang/invoke/LambdaMetafactory",
                "metafactory", "(Ljava/lang/invoke/MethodHandles$Lookup;Ljava/lang/String;Ljava/lang/invoke/MethodType;"
                        + "Ljava/lang/invoke/MethodType;Ljava/lang/invoke/MethodHandle;Ljava/lang/invoke/MethodType;)Ljava/lang/invoke/CallSite;",
                false), Type.getMethodType("(F)L" + quaternion + ";"),
                new Handle(Opcodes.H_INVOKESTATIC, name, "lambda$scaled$0", body, false), Type.getMethodType("(F)L" + quaternion + ";"));
        scaled.visitInsn(Opcodes.ARETURN);
        scaled.visitMaxs(0, 0);
        scaled.visitEnd();
        MethodVisitor lambda = cw.visitMethod(Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC | Opcodes.ACC_SYNTHETIC, "lambda$scaled$0", body, null, null);
        lambda.visitCode();
        lambda.visitTypeInsn(Opcodes.NEW, quaternion);
        lambda.visitInsn(Opcodes.DUP);
        lambda.visitVarInsn(Opcodes.FLOAD, 1);
        lambda.visitVarInsn(Opcodes.FLOAD, 0);
        lambda.visitInsn(Opcodes.FMUL);
        lambda.visitMethodInsn(Opcodes.INVOKESPECIAL, quaternion, "<init>", "(F)V", false);
        lambda.visitInsn(Opcodes.ARETURN);
        lambda.visitMaxs(0, 0);
        lambda.visitEnd();
        return finish(cw);
    }

    private static MethodNode method(byte[] bytes, String name) {
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        return node.methods.stream().filter(m -> m.name.equals(name)).findFirst().orElseThrow();
    }

    private static byte[] type(String name, int access, String iface) {
        return finish(typeWriter(name, access, iface));
    }

    private static ClassWriter typeWriter(String name, int access, String iface) {
        ClassWriter cw = new ClassWriter(0);
        cw.visit(Opcodes.V21, access, name, null, "java/lang/Object", new String[]{iface});
        return cw;
    }

    private static void method(ClassWriter cw, String name, String desc) {
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, name, desc, null, null);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitInsn(Opcodes.ARETURN);
        mv.visitMaxs(1, 3);
        mv.visitEnd();
    }

    private static byte[] finish(ClassWriter cw) {
        cw.visitEnd();
        return cw.toByteArray();
    }

    /** The host's shape of a stand-in, under its host name. */
    private static ClassNode shapeOf(Class<?> standIn) {
        ClassNode node = new ClassNode();
        new ClassReader(renamed(standIn)).accept(node, ClassReader.SKIP_CODE);
        return node;
    }

    private static Function<String, ClassNode> hostOf(Class<?> standIn) {
        ClassNode node = shapeOf(standIn);
        return name -> name.equals(node.name) ? node : null;
    }

    private static Map<String, byte[]> hostClasses(Class<?>... standIns) {
        Map<String, byte[]> classes = new HashMap<>();
        for (Class<?> standIn : standIns) {
            String own = standIn.getName().replace('.', '/');
            classes.put(HOST_NAMES.getOrDefault(own, own), renamed(standIn));
        }
        return classes;
    }

    /** A compiled stand-in with every stand-in name replaced by its host name, and no longer nested in this test. */
    private static byte[] renamed(Class<?> standIn) {
        String resource = standIn.getName().replace('.', '/') + ".class";
        byte[] bytes;
        try (InputStream in = LegacyAddedAbstractMethodsTest.class.getClassLoader().getResourceAsStream(resource)) {
            bytes = in.readAllBytes();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        ClassWriter out = new ClassWriter(0);
        ClassVisitor unnested = new ClassVisitor(Opcodes.ASM9, out) {
            @Override
            public void visitNestHost(String nestHost) {
            }

            @Override
            public void visitNestMember(String nestMember) {
            }

            @Override
            public void visitInnerClass(String name, String outerName, String innerName, int access) {
            }

            @Override
            public void visitOuterClass(String owner, String name, String descriptor) {
            }
        };
        new ClassReader(bytes).accept(new ClassRemapper(unnested, new SimpleRemapper(HOST_NAMES)), 0);
        return out.toByteArray();
    }

    private static Class<?> load(ClassLoader loader, String name) throws ClassNotFoundException {
        return Class.forName(name.replace('/', '.'), true, loader);
    }

    /** A loader that defines the given classes itself, so the stand-ins win over anything else of that name. */
    private static ClassLoader childFirst(Map<String, byte[]> classes) {
        Map<String, byte[]> snapshot = new HashMap<>(classes);
        return new ClassLoader(LegacyAddedAbstractMethodsTest.class.getClassLoader()) {
            @Override
            protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
                byte[] bytes = snapshot.get(name.replace('.', '/'));
                if (bytes == null) return super.loadClass(name, resolve);
                synchronized (getClassLoadingLock(name)) {
                    Class<?> found = findLoadedClass(name);
                    return found != null ? found : defineClass(name, bytes, 0, bytes.length);
                }
            }
        };
    }

    private static Object call(Object target, String name, Class<?> parameter, Object argument) throws Exception {
        Class<?> ops = Class.forName(LegacyAddedAbstractMethods.DYNAMIC_OPS.replace('/', '.'), false,
                target.getClass().getClassLoader());
        return ops.getMethod(name, parameter).invoke(target, argument);
    }

    private static Object result(Object dataResult) throws Exception {
        return Class.forName(DATA_RESULT.replace('/', '.'), false, dataResult.getClass().getClassLoader())
                .getMethod("result").invoke(dataResult);
    }
}
