/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.mixin;

import com.retromod.core.RetromodTransformer;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.AnnotationVisitor;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;
import org.objectweb.asm.tree.analysis.Analyzer;
import org.objectweb.asm.tree.analysis.BasicVerifier;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MixinRelocatedHandlersTest {

    private static final String BASE = "net/minecraft/standin/Base";
    private static final String SUB = "net/minecraft/standin/Sub";
    private static final String PACKET = "net/minecraft/standin/Packet";
    private static final String MIXIN = "mod/mixin/SubMixin";
    private static final String MOVED = MIXIN + "RetromodMoved";
    private static final String TICK = "(L" + PACKET + ";)V";
    private static final String CI = "Lorg/spongepowered/asm/mixin/injection/callback/CallbackInfo;";
    private static final String INJECT = "Lorg/spongepowered/asm/mixin/injection/Inject;";
    private static final String MODIFY_RETURN = "Lcom/llamalad7/mixinextras/injector/ModifyReturnValue;";
    private static final String REDIRECT = "Lorg/spongepowered/asm/mixin/injection/Redirect;";

    @TempDir
    Path temp;

    @Test
    @DisplayName("Hooks at the head and the return of a method 26.4 left to the superclass move into a new mixin with a guard")
    void movesHeadAndReturnHooks() throws Exception {
        RetromodTransformer t = registered(host(true));
        Map<String, byte[]> out = apply(mod(mixin(cw -> {
            inject(cw, "onTick", "(L" + PACKET + ";" + CI + ")V", "tick", "HEAD", null);
            modifyReturn(cw, "onValue", "value");
        })), t);
        ClassNode moved = MixinRelocationsTest.node(out.get(MOVED + ".class"));
        assertEquals(BASE, MixinRelocatedHandlers.soleTarget(moved));
        assertEquals(List.of("tick" + TICK), MixinRelocationsTest.value(MixinRelocationsTest.annotation(
                MixinRelocationsTest.method(moved, "onTick"), INJECT), "method"));
        // A modified value from another instance goes back as it came.
        List<AbstractInsnNode> value = MixinRelocationsTest.real(MixinRelocationsTest.method(moved, "onValue"));
        assertTrue(value.get(1) instanceof TypeInsnNode guard && guard.desc.equals(SUB));
        assertEquals(Opcodes.ILOAD, value.get(3).getOpcode());
        assertEquals(Opcodes.IRETURN, value.get(4).getOpcode());
        for (MethodNode method : moved.methods) {
            if (!method.name.equals("<init>")) new Analyzer<>(new BasicVerifier()).analyze(moved.name, method);
        }
        ClassNode old = MixinRelocationsTest.node(out.get(MIXIN + ".class"));
        assertNull(MixinRelocationsTest.method(old, "onTick"));
        assertNull(MixinRelocationsTest.method(old, "onValue"));
        String config = new String(out.get("mod.mixins.json"), StandardCharsets.UTF_8);
        assertTrue(config.contains("\"SubMixinRetromodMoved\""), config);
    }

    @Test
    @DisplayName("An older mod's development-name selector is read through its refmap, and the moved hook names the host's method")
    void readsSelectorsThroughTheRefmap() throws Exception {
        RetromodTransformer t = registered(host(true));
        Map<String, byte[]> files = mod(mixin(cw -> inject(cw, "onTick", "(L" + PACKET + ";" + CI + ")V", "onPacketTick", "HEAD", null)));
        files.put("mod.mixins.json", bytes("{\"package\": \"mod.mixin\", \"refmap\": \"mod.refmap.json\", \"mixins\": [\"SubMixin\"]}"));
        files.put("mod.refmap.json", bytes("{\"mappings\": {\"" + MIXIN + "\": {\"onPacketTick\": \"L" + SUB + ";tick" + TICK + "\"}}}"));
        Map<String, byte[]> out = apply(files, t);
        ClassNode moved = MixinRelocationsTest.node(out.get(MOVED + ".class"));
        assertNotNull(moved, "the refmap names the moved method, so the hook moves");
        assertEquals(List.of("tick" + TICK), MixinRelocationsTest.value(MixinRelocationsTest.annotation(
                MixinRelocationsTest.method(moved, "onTick"), INJECT), "method"));
    }

    @Test
    @DisplayName("A 26.3-shaped host still has the method on the subclass, so the jar comes back as it was")
    void leaves263ShapeAlone() throws Exception {
        RetromodTransformer t = registered(host(false));
        byte[] jar = MixinRelocationsTest.jarOf(mod(mixin(cw -> inject(cw, "onTick", "(L" + PACKET + ";" + CI + ")V", "tick", "HEAD", null))));
        assertSame(jar, MixinRelocations.applyToJarBytes(jar, t));
    }

    @Test
    @DisplayName("A point inside the old body, a read of the mixin's own field, or a missing host member keeps the hook where it was")
    void declines() throws Exception {
        RetromodTransformer t = registered(host(true));
        // A call point names a place in the subclass's old body, which the superclass's method does not share.
        Map<String, byte[]> out = apply(mod(mixin(cw -> inject(cw, "inside", "(L" + PACKET + ";" + CI + ")V", "tick", "INVOKE",
                "L" + PACKET + ";read()V", null))), t);
        assertNull(out.get(MOVED + ".class"));
        // A field of the mixin's own stays with the old class, so a hook that reads it stays too.
        out = apply(mod(mixin(cw -> {
            cw.visitField(Opcodes.ACC_PRIVATE, "counter", "I", null, null).visitEnd();
            inject(cw, "own", "(L" + PACKET + ";" + CI + ")V", "tick", "HEAD", mv -> {
                mv.visitVarInsn(Opcodes.ALOAD, 0);
                mv.visitFieldInsn(Opcodes.GETFIELD, MIXIN, "counter", "I");
                mv.visitInsn(Opcodes.POP);
            });
        })), t);
        assertNull(out.get(MOVED + ".class"));
        // The link guard: a hook that calls what the host lacks leaves the jar as it was.
        byte[] jar = MixinRelocationsTest.jarOf(mod(mixin(cw -> inject(cw, "missing", "(L" + PACKET + ";" + CI + ")V", "tick", "HEAD",
                mv -> mv.visitMethodInsn(Opcodes.INVOKESTATIC, BASE, "gone", "()V", false)))));
        assertSame(jar, MixinRelocations.applyToJarBytes(jar, t));
    }

    @Test
    @DisplayName("A static method moved unchanged to another class takes its hook there, with no guard")
    void staticMove() throws Exception {
        RetromodTransformer t = MixinRelocationsTest.transformerOn(host(true));
        MixinRelocations.registerStaticMove(t, "net/minecraft/standin/Old", "s", "()V", "net/minecraft/standin/New");
        Map<String, byte[]> files = mod(classOf("mod/mixin/SubMixin", "net/minecraft/standin/Old", cw -> {
            MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC, "onS", "(" + CI + ")V", null, null);
            annotate(mv, INJECT, "s", "TAIL", null);
            mv.visitCode();
            mv.visitInsn(Opcodes.RETURN);
            mv.visitMaxs(0, 1);
            mv.visitEnd();
        }));
        Map<String, byte[]> out = apply(files, t);
        ClassNode moved = MixinRelocationsTest.node(out.get(MOVED + ".class"));
        assertEquals("net/minecraft/standin/New", MixinRelocatedHandlers.soleTarget(moved));
        MethodNode hook = MixinRelocationsTest.method(moved, "onS");
        assertEquals(List.of("s()V"), MixinRelocationsTest.value(MixinRelocationsTest.annotation(hook, INJECT), "method"));
        assertEquals(Opcodes.RETURN, MixinRelocationsTest.real(hook).get(0).getOpcode());
    }

    @Test
    @DisplayName("A static move is found through a refmap value that Retromod's own redirect already points at the new class")
    void staticMoveThroughARedirectedRefmapValue() throws Exception {
        RetromodTransformer t = MixinRelocationsTest.transformerOn(host(true));
        MixinRelocations.registerStaticMove(t, "net/minecraft/standin/Old", "s", "()V", "net/minecraft/standin/New");
        Map<String, byte[]> files = mod(classOf(MIXIN, "net/minecraft/standin/Old", cw -> {
            MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC, "onS", "(" + CI + ")V", null, null);
            annotate(mv, INJECT, "devName", "TAIL", null);
            mv.visitCode();
            mv.visitInsn(Opcodes.RETURN);
            mv.visitMaxs(0, 1);
            mv.visitEnd();
        }));
        files.put("mod.mixins.json", bytes("{\"package\": \"mod.mixin\", \"refmap\": \"mod.refmap.json\", \"mixins\": [\"SubMixin\"]}"));
        files.put("mod.refmap.json", bytes("{\"mappings\": {\"" + MIXIN + "\": {\"devName\": \"Lnet/minecraft/standin/New;s()V\"}}}"));
        Map<String, byte[]> out = apply(files, t);
        ClassNode moved = MixinRelocationsTest.node(out.get(MOVED + ".class"));
        assertNotNull(moved, "the refmap value names the static method's new class, so the hook moves there");
        assertEquals("net/minecraft/standin/New", MixinRelocatedHandlers.soleTarget(moved));
        assertEquals(List.of("s()V"), MixinRelocationsTest.value(MixinRelocationsTest.annotation(
                MixinRelocationsTest.method(moved, "onS"), INJECT), "method"));
    }

    @Test
    @DisplayName("A refmap value naming another class fits no superclass move")
    void otherOwnerFitsNoSuperclassMove() throws Exception {
        RetromodTransformer t = registered(host(true));
        Map<String, byte[]> files = mod(mixin(cw -> inject(cw, "onTick", "(L" + PACKET + ";" + CI + ")V", "onPacketTick", "HEAD", null)));
        files.put("mod.mixins.json", bytes("{\"package\": \"mod.mixin\", \"refmap\": \"mod.refmap.json\", \"mixins\": [\"SubMixin\"]}"));
        files.put("mod.refmap.json", bytes("{\"mappings\": {\"" + MIXIN + "\": {\"onPacketTick\": \"L" + BASE + ";tick" + TICK + "\"}}}"));
        assertNull(apply(files, t).get(MOVED + ".class"), "only a static move's new class may qualify the selector");
    }

    @Test
    @DisplayName("Mixin configs are found from fabric.mod.json, quilt.mod.json, a NeoForge toml, the manifest, and by name")
    void findsEveryConfigForm() throws Exception {
        Map<String, byte[]> files = new LinkedHashMap<>();
        files.put("fabric.mod.json", bytes("{\"mixins\": [\"a.json\", {\"config\": \"b.json\", \"environment\": \"client\"}]}"));
        files.put("quilt.mod.json", bytes("{\"mixin\": \"c.json\"}"));
        files.put("META-INF/neoforge.mods.toml", bytes("modLoader=\"javafml\"\n[[mixins]]\nconfig=\"d.json\"\n[[mixins]]\nconfig = 'e.json'\n"));
        files.put("META-INF/MANIFEST.MF", bytes("Manifest-Version: 1.0\r\nMixinConfigs: f.json,g.json\r\n\r\n"));
        files.put("named.mixins.json", bytes("{}"));
        files.put("data/mod/recipe/mixin.json", bytes("{}"));
        for (String name : List.of("a.json", "b.json", "c.json", "d.json", "e.json", "f.json", "g.json")) files.put(name, bytes("{}"));
        Set<String> configs = MixinRelocations.mixinConfigs(filesOf(files));
        assertEquals(Set.of("a.json", "b.json", "c.json", "d.json", "e.json", "f.json", "g.json", "named.mixins.json"), configs);
    }

    @Test
    @DisplayName("An extracted folder, a jar on disk and a jar in memory get the same files")
    void everyFormAgrees() throws Exception {
        RetromodTransformer t = registered(host(true));
        Map<String, byte[]> files = mod(mixin(cw -> inject(cw, "onTick", "(L" + PACKET + ";" + CI + ")V", "tick", "HEAD", null)));
        Map<String, byte[]> fromBytes = apply(files, t);
        Path jar = temp.resolve("mod.jar");
        Files.write(jar, MixinRelocationsTest.jarOf(files));
        assertTrue(MixinRelocations.applyToJar(jar, t));
        Map<String, byte[]> fromJar = MixinRelocationsTest.entries(Files.readAllBytes(jar));
        Path folder = temp.resolve("mod");
        for (Map.Entry<String, byte[]> file : files.entrySet()) {
            Path target = folder.resolve(file.getKey());
            Files.createDirectories(target.getParent());
            Files.write(target, file.getValue());
        }
        assertEquals(3, MixinRelocations.applyToDirectory(folder, t));
        assertEquals(fromBytes.keySet(), fromJar.keySet());
        for (String name : fromBytes.keySet()) {
            assertArrayEquals(fromBytes.get(name), fromJar.get(name), name);
            assertArrayEquals(fromBytes.get(name), Files.readAllBytes(folder.resolve(name)), name);
        }
    }

    @Test
    @DisplayName("A config plugin moves the hook only when it judges the new name as the old: no name read, equality with other names, annotations")
    void configPlugins() throws Exception {
        RetromodTransformer t = registered(host(true));
        String old = MIXIN.replace('/', '.');
        // Answers the same for every mixin, or compares the name only with another mixin's: the hook moves.
        assertTrue(movesWith(t, "mod.Plugin", plugin("mod/Plugin", "java/lang/Object", mv -> mv.visitInsn(Opcodes.ICONST_1))));
        assertTrue(movesWith(t, "mod.Plugin", plugin("mod/Plugin", "java/lang/Object", mv -> notEqualTo(mv, 2, "mod.mixin.OtherMixin"))));
        // Inherited unchanged from ConditionalMixin's plugin, which reads the mixin's annotations, kept on the new mixin.
        assertTrue(movesWith(t, "mod.Plugin", plugin("mod/Plugin",
                "me/fallenbreath/conditionalmixin/api/mixin/RestrictiveMixinConfigPlugin", null)));
        // Names this mixin, reads it any other way, reads the target's name, or is not in the jar: the hook stays.
        assertFalse(movesWith(t, "mod.Plugin", plugin("mod/Plugin", "java/lang/Object", mv -> notEqualTo(mv, 2, old))));
        assertFalse(movesWith(t, "mod.Plugin", plugin("mod/Plugin", "java/lang/Object", mv -> {
            mv.visitVarInsn(Opcodes.ALOAD, 2);
            mv.visitLdcInsn("SubMixin");
            mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/String", "endsWith", "(Ljava/lang/String;)Z", false);
        })));
        assertFalse(movesWith(t, "mod.Plugin", plugin("mod/Plugin", "java/lang/Object", mv -> notEqualTo(mv, 1, "net.minecraft.standin.Base"))));
        assertFalse(movesWith(t, "lib.Plugin", null));
    }

    @Test
    @DisplayName("A jar in memory keeps its entry order, so a manifest that came first is still read by a JarInputStream")
    void keepsEntryOrder() throws Exception {
        RetromodTransformer t = registered(host(true));
        Map<String, byte[]> files = new LinkedHashMap<>();
        files.put("META-INF/", null);
        files.put("META-INF/MANIFEST.MF", bytes("Manifest-Version: 1.0\r\n\r\n"));
        files.put("mod/", null);
        files.put("mod/mixin/", null);
        files.putAll(mod(mixin(cw -> inject(cw, "onTick", "(L" + PACKET + ";" + CI + ")V", "tick", "HEAD", null))));
        byte[] out = MixinRelocations.applyToJarBytes(zip(files), t);
        List<String> names = new java.util.ArrayList<>();
        try (var in = new java.util.zip.ZipInputStream(new java.io.ByteArrayInputStream(out))) {
            for (java.util.zip.ZipEntry entry; (entry = in.getNextEntry()) != null; ) names.add(entry.getName());
        }
        List<String> expected = new java.util.ArrayList<>(files.keySet());
        expected.add(MOVED + ".class");
        assertEquals(expected, names);
        try (var jar = new java.util.jar.JarInputStream(new java.io.ByteArrayInputStream(out))) {
            assertNotNull(jar.getManifest(), "the manifest is still where a JarInputStream looks for it");
        }
    }

    @Test
    @DisplayName("A transformer whose mods' chains registered no move leaves every jar as it was")
    void nothingRegistered() throws Exception {
        RetromodTransformer t = MixinRelocationsTest.transformerOn(host(true));
        byte[] jar = MixinRelocationsTest.jarOf(mod(mixin(cw -> inject(cw, "onTick", "(L" + PACKET + ";" + CI + ")V", "tick", "HEAD", null))));
        assertSame(jar, MixinRelocations.applyToJarBytes(jar, t));
    }

    @Test
    @DisplayName("A redirect follows a method whose superclass body is marked whole, and another instance's call is made as written")
    void movesARedirectOnlyForAWholeBody() throws Exception {
        RetromodTransformer t = MixinRelocationsTest.transformerOn(host(true));
        MixinRelocations.registerSuperclassMove(t, SUB, "tick", TICK, BASE, true);
        Map<String, byte[]> out = apply(mod(mixin(cw -> redirect(cw, "onRead"))), t);
        ClassNode moved = MixinRelocationsTest.node(out.get(MOVED + ".class"));
        assertNotNull(moved, "the superclass's tick makes the redirected call, so the hook follows it");
        assertEquals(BASE, MixinRelocatedHandlers.soleTarget(moved));
        MethodNode hook = MixinRelocationsTest.method(moved, "onRead");
        assertEquals(List.of("tick" + TICK), MixinRelocationsTest.value(MixinRelocationsTest.annotation(hook, REDIRECT), "method"));
        // The guard: only a Sub reaches the mod's handler, any other instance reads its packet as the body wrote it.
        List<AbstractInsnNode> code = MixinRelocationsTest.real(hook);
        assertTrue(code.get(1) instanceof TypeInsnNode guard && guard.getOpcode() == Opcodes.INSTANCEOF && guard.desc.equals(SUB));
        assertEquals(Opcodes.ALOAD, code.get(3).getOpcode());
        assertTrue(code.get(4) instanceof MethodInsnNode call && call.owner.equals(PACKET) && call.name.equals("read"));
        assertEquals(Opcodes.RETURN, code.get(5).getOpcode());
        new Analyzer<>(new BasicVerifier()).analyze(moved.name, hook);
        assertNull(MixinRelocationsTest.method(MixinRelocationsTest.node(out.get(MIXIN + ".class")), "onRead"));
    }

    @Test
    @DisplayName("A redirect stays where it was for a method whose row is not marked whole")
    void leavesARedirectForABodyNotMarkedWhole() throws Exception {
        RetromodTransformer t = registered(host(true));
        assertNull(apply(mod(mixin(cw -> redirect(cw, "onRead"))), t).get(MOVED + ".class"),
                "the superclass's body may not make the call the redirect was written for");
    }

    @Test
    @DisplayName("The 26.2 slime table marks tick whole, so a redirect in it follows to AbstractCubeMob, and leaves save data unmarked")
    void theSlimeTableMarksOnlyProvenBodiesWhole() throws Exception {
        String cube = "net/minecraft/world/entity/monster/cubemob/AbstractCubeMob";
        String slime = "net/minecraft/world/entity/monster/cubemob/Slime";
        String level = "net/minecraft/world/level/Level";
        String particle = "(Lnet/minecraft/core/particles/ParticleOptions;DDDDDD)V";
        int abstractPublic = Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT;
        Map<String, byte[]> classes = new LinkedHashMap<>();
        classes.put(cube, hostClass(cube, "java/lang/Object", cw -> {
            cw.visitMethod(abstractPublic, "tick", "()V", null, null).visitEnd();
            cw.visitMethod(abstractPublic, "addAdditionalSaveData", "(Lnet/minecraft/world/level/storage/ValueOutput;)V", null, null)
                    .visitEnd();
        }));
        classes.put(slime, hostClass(slime, cube, cw -> {}));
        classes.put(level, hostClass(level, "java/lang/Object", cw -> cw.visitMethod(abstractPublic, "addParticle", particle, null, null)
                .visitEnd()));
        Path jar = temp.resolve("host-cube.jar");
        try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(jar))) {
            for (Map.Entry<String, byte[]> entry : classes.entrySet()) {
                out.putNextEntry(new JarEntry(entry.getKey() + ".class"));
                out.write(entry.getValue());
                out.closeEntry();
            }
        }
        RetromodTransformer t = MixinRelocationsTest.transformerOn(jar);
        MixinRelocations.registerSuperclassMoves(t, "/retromod/mixin/moved-overrides-26.2.tsv");
        // A slime particle redirect, on tick and on a method whose body the table does not prove.
        for (String method : List.of("tick", "addAdditionalSaveData")) {
            Map<String, byte[]> out = apply(mod(classOf(MIXIN, slime, cw -> {
                MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PRIVATE, "addParticle", "(L" + level + ";" + particle.substring(1), null, null);
                AnnotationVisitor annotation = mv.visitAnnotation(REDIRECT, true);
                AnnotationVisitor methods = annotation.visitArray("method");
                methods.visit(null, method);
                methods.visitEnd();
                AnnotationVisitor at = annotation.visitAnnotation("at", "Lorg/spongepowered/asm/mixin/injection/At;");
                at.visit("value", "INVOKE");
                at.visit("target", "L" + level + ";addParticle" + particle);
                at.visitEnd();
                annotation.visitEnd();
                mv.visitCode();
                mv.visitInsn(Opcodes.RETURN);
                mv.visitMaxs(0, 0);
                mv.visitEnd();
            })), t);
            assertEquals(method.equals("tick"), out.containsKey(MOVED + ".class"), method);
        }
    }

    @Test
    @DisplayName("A handler that is not private moves when no mixin of the jar extends its mixin and it adds no interface")
    void movesAHandlerThatIsNotPrivate() throws Exception {
        RetromodTransformer t = registered(host(true));
        Map<String, byte[]> out = apply(mod(mixin(cw -> publicInject(cw, "onTick"))), t);
        assertNotNull(out.get(MOVED + ".class"), "nothing can override the public handler, so it moves like a private one");
        assertNotNull(MixinRelocationsTest.method(MixinRelocationsTest.node(out.get(MOVED + ".class")), "onTick"));
    }

    @Test
    @DisplayName("A handler that is not private stays when another listed mixin extends its mixin, directly or through a class")
    void keepsAHandlerAnotherMixinExtends() throws Exception {
        RetromodTransformer t = registered(host(true));
        String child = "mod/mixin/ChildMixin";
        String config = "{\"package\": \"mod.mixin\", \"mixins\": [\"SubMixin\", \"ChildMixin\"]}";
        // A listed mixin that extends SubMixin may override onTick.
        Map<String, byte[]> direct = mod(mixin(cw -> publicInject(cw, "onTick")));
        direct.put("mod.mixins.json", bytes(config));
        direct.put(child + ".class", subclass(child, MIXIN, SUB));
        assertNull(apply(direct, t).get(MOVED + ".class"));
        // The same through an abstract class the config does not list.
        Map<String, byte[]> throughMiddle = mod(mixin(cw -> publicInject(cw, "onTick")));
        throughMiddle.put("mod.mixins.json", bytes(config));
        throughMiddle.put("mod/mixin/Middle.class", subclass("mod/mixin/Middle", MIXIN, null));
        throughMiddle.put(child + ".class", subclass(child, "mod/mixin/Middle", SUB));
        assertNull(apply(throughMiddle, t).get(MOVED + ".class"));
    }

    @Test
    @DisplayName("A handler that is not private stays when its mixin adds an interface, which the handler may implement")
    void keepsAHandlerOfAMixinThatAddsAnInterface() throws Exception {
        RetromodTransformer t = registered(host(true));
        ClassNode duck = MixinRelocationsTest.node(mixin(cw -> publicInject(cw, "onTick")));
        duck.interfaces.add("mod/api/SlimeDuck");
        ClassWriter writer = new ClassWriter(0);
        duck.accept(writer);
        assertNull(apply(mod(writer.toByteArray()), t).get(MOVED + ".class"));
    }

    @Test
    @DisplayName("Every transform path runs the pass: both runtime loaders, their nested jars, the CLI and AOT")
    void everyPathRunsThePass() throws Exception {
        assertCalls(com.retromod.core.FabricModTransformer.class, "applyToDirectory", 3);
        assertCalls(com.retromod.core.ForgeModTransformer.class, "applyToDirectory", 2);
        assertCalls(com.retromod.cli.RetromodCli.class, "applyToJar", 1);
        assertCalls(com.retromod.cli.RetromodCli.class, "applyToJarBytes", 1);
        assertCalls(com.retromod.aot.AotCompiler.class, "applyToJar", 1);
        assertCalls(com.retromod.aot.AotCompiler.class, "applyToJarBytes", 1);
    }

    // ---- fixtures ----

    private static void assertCalls(Class<?> path, String method, int expected) throws Exception {
        ClassNode node = new ClassNode();
        try (var in = path.getResourceAsStream(path.getSimpleName() + ".class")) {
            new ClassReader(in).accept(node, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        }
        int calls = 0;
        for (MethodNode m : node.methods) {
            for (AbstractInsnNode insn : m.instructions) {
                if (insn instanceof MethodInsnNode call && call.owner.equals("com/retromod/mixin/MixinRelocations") && call.name.equals(method)) {
                    calls++;
                }
            }
        }
        assertEquals(expected, calls, path.getSimpleName() + " calls MixinRelocations." + method);
    }

    private RetromodTransformer registered(Path host) throws Exception {
        RetromodTransformer t = MixinRelocationsTest.transformerOn(host);
        MixinRelocations.registerSuperclassMove(t, SUB, "tick", TICK, BASE);
        MixinRelocations.registerSuperclassMove(t, SUB, "value", "()I", BASE);
        return t;
    }

    private static Map<String, byte[]> apply(Map<String, byte[]> files, RetromodTransformer t) throws Exception {
        return MixinRelocationsTest.entries(MixinRelocations.applyToJarBytes(MixinRelocationsTest.jarOf(files), t));
    }

    /** Base declares tick and value; on the 26.3 shape Sub overrides both, on the 26.4 shape it inherits them. */
    private Path host(boolean v264) throws Exception {
        Path jar = temp.resolve(v264 ? "host264.jar" : "host263.jar");
        if (Files.exists(jar)) return jar;
        int abstractPublic = Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT;
        Map<String, byte[]> classes = new LinkedHashMap<>();
        classes.put(BASE, hostClass(BASE, "java/lang/Object", cw -> {
            cw.visitMethod(abstractPublic, "tick", TICK, null, null).visitEnd();
            cw.visitMethod(abstractPublic, "value", "()I", null, null).visitEnd();
        }));
        classes.put(SUB, hostClass(SUB, BASE, cw -> {
            if (v264) return;
            cw.visitMethod(abstractPublic, "tick", TICK, null, null).visitEnd();
            cw.visitMethod(abstractPublic, "value", "()I", null, null).visitEnd();
        }));
        classes.put(PACKET, hostClass(PACKET, "java/lang/Object", cw -> cw.visitMethod(abstractPublic, "read", "()V", null, null).visitEnd()));
        int abstractStatic = Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC | Opcodes.ACC_ABSTRACT;
        classes.put("net/minecraft/standin/Old", hostClass("net/minecraft/standin/Old", "java/lang/Object", cw -> {
            if (!v264) cw.visitMethod(abstractStatic, "s", "()V", null, null).visitEnd();
        }));
        classes.put("net/minecraft/standin/New", hostClass("net/minecraft/standin/New", "java/lang/Object", cw -> {
            if (v264) cw.visitMethod(abstractStatic, "s", "()V", null, null).visitEnd();
        }));
        try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(jar))) {
            for (Map.Entry<String, byte[]> entry : classes.entrySet()) {
                out.putNextEntry(new JarEntry(entry.getKey() + ".class"));
                out.write(entry.getValue());
                out.closeEntry();
            }
        }
        return jar;
    }

    private static byte[] hostClass(String name, String superName, Consumer<ClassWriter> members) {
        ClassWriter cw = new ClassWriter(0);
        cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, name, null, superName, null);
        members.accept(cw);
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static Map<String, byte[]> mod(byte[] mixin) {
        Map<String, byte[]> files = new LinkedHashMap<>();
        files.put("fabric.mod.json", bytes("{\"schemaVersion\": 1, \"id\": \"mod\", \"mixins\": [\"mod.mixins.json\"]}"));
        files.put("mod.mixins.json", bytes("{\"package\": \"mod.mixin\", \"mixins\": [\"SubMixin\"]}"));
        files.put(MIXIN + ".class", mixin);
        return files;
    }

    private static byte[] mixin(Consumer<ClassWriter> handlers) {
        return classOf(MIXIN, SUB, handlers);
    }

    private static byte[] classOf(String name, String target, Consumer<ClassWriter> handlers) {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS) {
            @Override
            protected String getCommonSuperClass(String a, String b) {
                return "java/lang/Object";
            }
        };
        cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, name, null, "java/lang/Object", null);
        AnnotationVisitor mixin = cw.visitAnnotation("Lorg/spongepowered/asm/mixin/Mixin;", false);
        AnnotationVisitor targets = mixin.visitArray("value");
        targets.visit(null, org.objectweb.asm.Type.getObjectType(target));
        targets.visitEnd();
        mixin.visitEnd();
        MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();
        handlers.accept(cw);
        cw.visitEnd();
        return cw.toByteArray();
    }

    /** An instance {@code @Inject} handler whose body runs {@code body} inside a branch, so it carries a frame, then returns. */
    private static void inject(ClassWriter cw, String name, String desc, String method, String point, String target,
            Consumer<MethodVisitor> body) {
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PRIVATE, name, desc, null, null);
        annotate(mv, INJECT, method, point, target);
        mv.visitCode();
        Label done = new Label();
        mv.visitVarInsn(Opcodes.ALOAD, 1);
        mv.visitJumpInsn(Opcodes.IFNULL, done);
        if (body != null) body.accept(mv);
        mv.visitLabel(done);
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }

    private static void inject(ClassWriter cw, String name, String desc, String method, String point, Consumer<MethodVisitor> body) {
        inject(cw, name, desc, method, point, null, body);
    }

    /** A public {@code @Inject} handler at the head of tick. */
    private static void publicInject(ClassWriter cw, String name) {
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, name, "(L" + PACKET + ";" + CI + ")V", null, null);
        annotate(mv, INJECT, "tick", "HEAD", null);
        mv.visitCode();
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }

    /** A redirect of tick's {@code packet.read()} whose handler makes the call itself. */
    private static void redirect(ClassWriter cw, String name) {
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PRIVATE, name, "(L" + PACKET + ";)V", null, null);
        AnnotationVisitor annotation = mv.visitAnnotation(REDIRECT, true);
        AnnotationVisitor methods = annotation.visitArray("method");
        methods.visit(null, "tick");
        methods.visitEnd();
        AnnotationVisitor at = annotation.visitAnnotation("at", "Lorg/spongepowered/asm/mixin/injection/At;");
        at.visit("value", "INVOKE");
        at.visit("target", "L" + PACKET + ";read()V");
        at.visitEnd();
        annotation.visitEnd();
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 1);
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, PACKET, "read", "()V", false);
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }

    /** A class of the mod that extends {@code superName}; a mixin on {@code target} when that is given. */
    private static byte[] subclass(String name, String superName, String target) {
        ClassWriter cw = new ClassWriter(0);
        cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, name, null, superName, null);
        if (target != null) {
            AnnotationVisitor mixin = cw.visitAnnotation("Lorg/spongepowered/asm/mixin/Mixin;", false);
            AnnotationVisitor targets = mixin.visitArray("value");
            targets.visit(null, org.objectweb.asm.Type.getObjectType(target));
            targets.visitEnd();
            mixin.visitEnd();
        }
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static void modifyReturn(ClassWriter cw, String name, String method) {
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PRIVATE, name, "(I)I", null, null);
        annotate(mv, MODIFY_RETURN, method, "RETURN", null);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ILOAD, 1);
        mv.visitInsn(Opcodes.ICONST_1);
        mv.visitInsn(Opcodes.IADD);
        mv.visitInsn(Opcodes.IRETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }

    private static void annotate(MethodVisitor mv, String injector, String method, String point, String target) {
        AnnotationVisitor annotation = mv.visitAnnotation(injector, true);
        AnnotationVisitor methods = annotation.visitArray("method");
        methods.visit(null, method);
        methods.visitEnd();
        AnnotationVisitor at = annotation.visitArray("at");
        AnnotationVisitor one = at.visitAnnotation(null, "Lorg/spongepowered/asm/mixin/injection/At;");
        one.visit("value", point);
        if (target != null) one.visit("target", target);
        one.visitEnd();
        at.visitEnd();
        annotation.visitEnd();
    }

    /** Whether the stand-in mod's hook moves when its config names {@code plugin}, whose class is {@code pluginClass} or absent. */
    private static boolean movesWith(RetromodTransformer t, String plugin, byte[] pluginClass) throws Exception {
        Map<String, byte[]> files = mod(mixin(cw -> inject(cw, "onTick", "(L" + PACKET + ";" + CI + ")V", "tick", "HEAD", null)));
        files.put("mod.mixins.json", bytes("{\"package\": \"mod.mixin\", \"plugin\": \"" + plugin + "\", \"mixins\": [\"SubMixin\"]}"));
        if (pluginClass != null) files.put(plugin.replace('.', '/') + ".class", pluginClass);
        return apply(files, t).containsKey(MOVED + ".class");
    }

    /** A config plugin whose {@code shouldApplyMixin} runs {@code decide}, which leaves a boolean, or that declares none. */
    private static byte[] plugin(String name, String superName, Consumer<MethodVisitor> decide) {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS) {
            @Override
            protected String getCommonSuperClass(String a, String b) {
                return "java/lang/Object";
            }
        };
        cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, name, null, superName, null);
        if (decide != null) {
            MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, "shouldApplyMixin", "(Ljava/lang/String;Ljava/lang/String;)Z", null, null);
            mv.visitCode();
            decide.accept(mv);
            mv.visitInsn(Opcodes.IRETURN);
            mv.visitMaxs(0, 0);
            mv.visitEnd();
        }
        cw.visitEnd();
        return cw.toByteArray();
    }

    /** {@code !name.equals(constant)} for the name in {@code slot}: 1 for the target's, 2 for the mixin's. */
    private static void notEqualTo(MethodVisitor mv, int slot, String constant) {
        mv.visitVarInsn(Opcodes.ALOAD, slot);
        mv.visitLdcInsn(constant);
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/String", "equals", "(Ljava/lang/Object;)Z", false);
        mv.visitInsn(Opcodes.ICONST_1);
        mv.visitInsn(Opcodes.IXOR);
    }

    /** A jar of {@code entries} in their order; a null value writes a directory. */
    private static byte[] zip(Map<String, byte[]> entries) throws Exception {
        java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
        try (var out = new java.util.zip.ZipOutputStream(bytes)) {
            for (Map.Entry<String, byte[]> entry : entries.entrySet()) {
                out.putNextEntry(new java.util.zip.ZipEntry(entry.getKey()));
                if (entry.getValue() != null) out.write(entry.getValue());
                out.closeEntry();
            }
        }
        return bytes.toByteArray();
    }

    private static MixinRelocations.ModFiles filesOf(Map<String, byte[]> files) {
        return new MixinRelocations.ModFiles() {
            @Override
            public Set<String> names() {
                return files.keySet();
            }

            @Override
            public byte[] read(String name) {
                return files.get(name);
            }
        };
    }

    private static byte[] bytes(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }
}
