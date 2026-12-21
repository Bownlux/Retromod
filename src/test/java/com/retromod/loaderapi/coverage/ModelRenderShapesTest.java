/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.loaderapi.coverage;

import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import com.retromod.loaderapi.fabric.v26.HostSurface;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Old renderer, model loading and fluid calls end on a member each 26.x host has. */
class ModelRenderShapesTest {

    private static final String SHAPES = "/loaderapi/model-render-shapes.txt";
    private static final String MOD_CLASS = "test/oldmod/RenderCalls";

    private final RetromodTransformer transformer = RetromodTransformer.getInstance();
    private final String savedHost = RetromodVersion.TARGET_MC_VERSION;

    @AfterEach
    void restore() {
        transformer.setModSourceVersion(null);
        transformer.resetOfflineRegistrations();
        RetromodVersion.TARGET_MC_VERSION = savedHost;
    }

    @ParameterizedTest(name = "on {0}")
    @ValueSource(strings = {"26.1", "26.2", "26.3", "26.4"})
    @DisplayName("Every listed old shape lands on a member the host or a Retromod helper has")
    void everyShapeLinks(String host) throws IOException {
        List<Shape> shapes = shapes(host);
        assertTrue(shapes.size() >= 20, "the shape list lost its rows");
        LoaderApiCoverage.replay(transformer, host);
        HostSurface surface = HostSurface.forLine(host);
        List<String> broken = new ArrayList<>();
        for (Shape shape : shapes) {
            transformer.setModSourceVersion(shape.modVersion());
            String problem = shape.isClass() ? classProblem(shape.owner(), surface) : callProblem(shape, surface);
            if (problem != null) broken.add(shape.text() + " -> " + problem);
        }
        assertEquals(List.of(), broken, "on " + host);
    }

    // ---- shapes ----

    /** One line of the list: the hosts it holds on, the mod version that calls it, and the old call or class. */
    record Shape(String text, String modVersion, String kind, String owner, String name, String desc) {
        boolean isClass() {
            return kind.equals("class");
        }
    }

    // Lines read "<first host> <mod version> <kind> <owner>[.<name><desc>]", kind being class, static, static-itf, itf,
    // virtual or field.
    private static List<Shape> shapes(String host) throws IOException {
        List<Shape> shapes = new ArrayList<>();
        try (InputStream in = ModelRenderShapesTest.class.getResourceAsStream(SHAPES)) {
            for (String line : new String(in.readAllBytes(), StandardCharsets.UTF_8).split("\n")) {
                if (line.isBlank() || line.startsWith("#")) continue;
                String[] parts = line.trim().split(" ", 4);
                if (RetromodVersion.compareMcVersions(host, parts[0]) < 0) continue;
                String member = parts[3];
                int dot = member.indexOf('.');
                if (parts[2].equals("class") || dot < 0) {
                    shapes.add(new Shape(line, parts[1], parts[2], member, null, null));
                    continue;
                }
                String rest = member.substring(dot + 1);
                int split = parts[2].equals("field") ? rest.indexOf(':') : rest.indexOf('(');
                String desc = parts[2].equals("field") ? rest.substring(split + 1) : rest.substring(split);
                shapes.add(new Shape(line, parts[1], parts[2], member.substring(0, dot), rest.substring(0, split), desc));
            }
        }
        return shapes;
    }

    // ---- checks ----

    /** Why an old class reference does not reach a class this host has, or null when it does. */
    private String classProblem(String owner, HostSurface surface) {
        ClassNode out = transform(mv -> {
            mv.visitInsn(Opcodes.ACONST_NULL);
            mv.visitTypeInsn(Opcodes.CHECKCAST, owner);
            mv.visitInsn(Opcodes.POP);
        });
        for (AbstractInsnNode insn : instructions(out)) {
            if (insn instanceof TypeInsnNode type) return typeProblem(type.desc, surface);
        }
        return "the class reference disappeared";
    }

    /** Why an old call or field read does not reach a member this host has, or null when it does. */
    private String callProblem(Shape shape, HostSurface surface) {
        ClassNode out = transform(mv -> emit(mv, shape));
        for (AbstractInsnNode insn : instructions(out)) {
            if (insn instanceof MethodInsnNode call && !call.owner.startsWith("java/")) {
                return memberProblem(call.owner, call.name, call.desc, surface);
            }
            if (insn instanceof FieldInsnNode field) return memberProblem(field.owner, field.name, field.desc, surface);
        }
        return "the call disappeared";
    }

    private String typeProblem(String type, HostSurface surface) {
        if (type.contains("class_")) return "still intermediary: " + type;
        if (type.startsWith("net/fabricmc/fabric/")) return surface.hasClass(type) ? null : "no class " + type;
        if (type.startsWith("com/retromod/")) return retromodClass(type) != null ? null : "no Retromod class " + type;
        return null;
    }

    private String memberProblem(String owner, String name, String desc, HostSurface surface) {
        String target = owner + "." + name + desc;
        if (target.contains("class_")) return "still intermediary: " + target;
        if (owner.startsWith("net/fabricmc/fabric/")) {
            return surface.member(owner, name, desc) == HostSurface.Presence.PRESENT ? null : "host lacks " + target;
        }
        if (owner.startsWith("com/retromod/")) return declares(owner, name, desc) ? null : "no helper " + target;
        // Minecraft members belong to the Minecraft side, which other tests check.
        return null;
    }

    /** Whether a Retromod class, a synthetic one or one compiled into Retromod, has the member or inherits it. */
    private boolean declares(String owner, String name, String desc) {
        ClassNode node = retromodClass(owner);
        if (node == null) return false;
        for (MethodNode method : node.methods) {
            if (method.name.equals(name) && method.desc.equals(desc)) return true;
        }
        if (node.fields.stream().anyMatch(field -> field.name.equals(name) && field.desc.equals(desc))) return true;
        for (String parent : node.interfaces) {
            if (parent.startsWith("com/retromod/") && declares(parent, name, desc)) return true;
        }
        return node.superName != null && node.superName.startsWith("com/retromod/") && declares(node.superName, name, desc);
    }

    private ClassNode retromodClass(String name) {
        byte[] bytes = transformer.getSyntheticClasses().get(name);
        if (bytes == null) {
            try (InputStream in = getClass().getResourceAsStream("/" + name + ".class")) {
                if (in == null) return null;
                bytes = in.readAllBytes();
            } catch (IOException e) {
                return null;
            }
        }
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, ClassReader.SKIP_CODE);
        return node;
    }

    // ---- the old mod class ----

    private ClassNode transform(java.util.function.Consumer<MethodVisitor> body) {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, MOD_CLASS, null, "java/lang/Object", null);
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "call", "()V", null, null);
        mv.visitCode();
        body.accept(mv);
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();
        byte[] bytes = cw.toByteArray();
        byte[] out = transformer.transformClass(bytes, MOD_CLASS);
        ClassNode node = new ClassNode();
        new ClassReader(out != null ? out : bytes).accept(node, 0);
        return node;
    }

    // A call with null or zero arguments, or a static field read, as an old mod would make it.
    private static void emit(MethodVisitor mv, Shape shape) {
        if (shape.kind().equals("field")) {
            mv.visitFieldInsn(Opcodes.GETSTATIC, shape.owner(), shape.name(), shape.desc());
            mv.visitInsn(Type.getType(shape.desc()).getSize() == 2 ? Opcodes.POP2 : Opcodes.POP);
            return;
        }
        boolean isStatic = shape.kind().startsWith("static");
        if (!isStatic) {
            mv.visitInsn(Opcodes.ACONST_NULL);
            mv.visitTypeInsn(Opcodes.CHECKCAST, shape.owner());
        }
        for (Type argument : Type.getArgumentTypes(shape.desc())) {
            mv.visitInsn(switch (argument.getSort()) {
                case Type.OBJECT, Type.ARRAY -> Opcodes.ACONST_NULL;
                case Type.DOUBLE -> Opcodes.DCONST_0;
                case Type.FLOAT -> Opcodes.FCONST_0;
                case Type.LONG -> Opcodes.LCONST_0;
                default -> Opcodes.ICONST_0;
            });
        }
        int opcode = isStatic ? Opcodes.INVOKESTATIC : shape.kind().equals("itf") ? Opcodes.INVOKEINTERFACE : Opcodes.INVOKEVIRTUAL;
        // A static method of an interface, kind "static-itf", needs the interface flag too.
        mv.visitMethodInsn(opcode, shape.owner(), shape.name(), shape.desc(), shape.kind().endsWith("itf"));
        int size = Type.getReturnType(shape.desc()).getSize();
        if (size > 0) mv.visitInsn(size == 2 ? Opcodes.POP2 : Opcodes.POP);
    }

    private static List<AbstractInsnNode> instructions(ClassNode node) {
        List<AbstractInsnNode> list = new ArrayList<>();
        for (MethodNode method : node.methods) {
            if (method.name.equals("call")) method.instructions.forEach(list::add);
        }
        return list;
    }
}
