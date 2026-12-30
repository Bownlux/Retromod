/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.core;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** The last relink pass: which references move to Retromod's rebuilt old-shape members, and how a mod override still wins. */
public class OldShapeRelinkTest {

    // A stand-in game class, so the dispatch guard sees it as the game.
    static final String GAME = "net/minecraft/oldshape/test/GameBase";
    static final String FINAL_GAME = "net/minecraft/oldshape/test/FinalGame";
    static final String MOD_OVERRIDE = "example/mod/ModOverride";
    static final String CALLER = "example/mod/Caller";
    static final String BUILTINS = "com/retromod/core/OldShapeRelinkTest$Builtins";

    /** Rebuilt members the test rows point at; public, so generated mod classes can call them. */
    public static final class Builtins {
        public static String describe(Object base) {
            return "rebuilt";
        }

        public static Object create(int value) {
            return "made " + value;
        }

        public static int level() {
            return 7;
        }
    }

    // ---- Gates --------------------------------------------------------------------------------

    @Test
    @DisplayName("Runs for a Fabric, Quilt, Forge or NeoForge mod built for 26.1 on a 26.4 host")
    void gatesBySourceHostAndLoader() {
        assertTrue(OldShapeRelink.applies("fabric", "26.1.2", "26.4.1"));
        assertTrue(OldShapeRelink.applies("quilt", "26.1", "26.4"));
        assertTrue(OldShapeRelink.applies("neoforge", "26.1.2", "26.4.1"), "the rows are vanilla members every 26.x loader calls");
        assertTrue(OldShapeRelink.applies("forge", "26.1.2", "26.4"));
        assertFalse(OldShapeRelink.applies("unknown", "26.1.2", "26.4.1"));
        assertFalse(OldShapeRelink.applies(null, "26.1.2", "26.4.1"));
        assertFalse(OldShapeRelink.applies("fabric", "26.2", "26.4.1"), "rows describe 26.1 members only");
        assertFalse(OldShapeRelink.applies("fabric", "1.21.11", "26.4.1"));
        assertEquals(!OldShapeRows.bundled().forHost("26.3").rows().isEmpty(), OldShapeRelink.applies("fabric", "26.1.2", "26.3"),
                "an older host runs the pass only when a row's host_from serves it");
        assertFalse(OldShapeRelink.applies("fabric", "26.1.2", "26.5"));
        assertFalse(OldShapeRelink.applies("fabric", null, "26.4.1"), "an unknown source is never treated as 26.1");
    }

    @Test
    @DisplayName("Reads a Fabric lower bound of 1.26 as a 26.1 mod, the lowest release it allows")
    void readsFabricOneTwentySixAsTwentySixOne() {
        assertTrue(OldShapeRelink.applies("fabric", "1.26", "26.4.1"));
        assertFalse(OldShapeRelink.applies("fabric", "1.25", "26.4.1"));
    }

    @Test
    @DisplayName("Serves a row only from its host_from on, so a row first checked on 26.4.1 is not applied on 26.4")
    void honorsEachRowsFirstHost() {
        OldShapeRows.Row onFourOne = new OldShapeRows.Row(OldShapeRows.Kind.METHOD, GAME, "describe", "()Ljava/lang/String;",
                BUILTINS, "describe", "(Ljava/lang/Object;)Ljava/lang/String;", true, "26.4.1", "-");
        OldShapeRows rows = new OldShapeRows(List.of(onFourOne));

        assertTrue(rows.forHost("26.4").rows().isEmpty(), "26.4 is older than the row's first host");
        assertEquals(List.of(onFourOne), rows.forHost("26.4.1").rows());
        Map<String, byte[]> classes = Map.of(CALLER, caller(GAME));
        assertTrue(OldShapeRelink.relink(classes, host(classes, Map.of()), rows.forHost("26.4")).changed().isEmpty(),
                "the reference stays as it was on the older host");
        assertEquals(1, OldShapeRelink.relink(classes, host(classes, Map.of()), rows.forHost("26.4.1")).sites());
    }

    @Test
    @DisplayName("Refuses a table row whose host_from is not a release, since it would serve every host")
    void refusesARowWithoutAFirstHost() {
        String table = "kind\told_owner\told_name\told_desc\tbuiltin_class\tbuiltin_name\tbuiltin_desc\tlabel\thost_from\tnote\n"
                + "static\ta/B\tc\t()V\tD\te\t()V\texact\tany\t-\n";
        IOException refused = assertThrows(IOException.class,
                () -> OldShapeRows.parse(new java.io.ByteArrayInputStream(table.getBytes(StandardCharsets.UTF_8))));
        assertTrue(refused.getMessage().contains("host_from"), refused.getMessage());
    }

    // ---- The host a Forge or NeoForge mod runs on -----------------------------------------------

    @Test
    @DisplayName("Answers for a NeoForge or Forge host only from that loader's patched game jar")
    void needsTheLoadersPatchedJar(@TempDir Path dir) throws IOException {
        FuzzyMethodResolver vanilla = index(dir.resolve("vanilla.jar"), Map.of(ITEM, item(null), GAME, gameShape(null, false)));
        FuzzyMethodResolver neoforge = index(dir.resolve("neoforge.jar"), Map.of(ITEM, item(NEOFORGE_ITEM), GAME, gameShape(null, false)));
        FuzzyMethodResolver forge = index(dir.resolve("forge.jar"), Map.of(ITEM, item(FORGE_ITEM), GAME, gameShape(null, false)));
        Map<String, byte[]> classes = Map.of(CALLER, caller(GAME));

        assertNull(OldShapeRelink.HostIndex.of(vanilla, classes::get, "neoforge"), "a vanilla jar cannot show what NeoForge patches in");
        assertNull(OldShapeRelink.HostIndex.of(vanilla, classes::get, "forge"));
        assertNull(OldShapeRelink.HostIndex.of(forge, classes::get, "neoforge"), "Forge's patches say nothing about NeoForge's");
        assertNotNull(OldShapeRelink.HostIndex.of(vanilla, classes::get, "fabric"), "Fabric runs the vanilla jar");
        assertNotNull(OldShapeRelink.HostIndex.of(forge, classes::get, "forge"));
        OldShapeRelink.HostIndex patched = OldShapeRelink.HostIndex.of(neoforge, classes::get, "neoforge");
        assertNotNull(patched);
        assertEquals(1, OldShapeRelink.relink(classes, patched, new OldShapeRows(List.of(methodRow(GAME)))).sites(),
                "a member the patched host lacks too is relinked");
    }

    @Test
    @DisplayName("Never relinks a member the loader patched into the game class, though vanilla lacks it")
    void leavesAMemberTheLoaderPatchedInAlone(@TempDir Path dir) throws IOException {
        FuzzyMethodResolver neoforge = index(dir.resolve("neoforge.jar"),
                Map.of(ITEM, item(NEOFORGE_ITEM), GAME, gameShape(null, true)));
        Map<String, byte[]> classes = Map.of(CALLER, caller(GAME));

        OldShapeRelink.HostIndex patched = OldShapeRelink.HostIndex.of(neoforge, classes::get, "neoforge");
        assertTrue(OldShapeRelink.relink(classes, patched, new OldShapeRows(List.of(methodRow(GAME)))).changed().isEmpty(),
                "NeoForge's game class still has the old member, so the mod's call must reach it");
    }

    @Test
    @DisplayName("Never relinks a member the loader adds through its extension interface, nor one behind an interface it cannot read")
    void leavesAMemberOfALoaderInterfaceAlone(@TempDir Path dir) throws IOException {
        String extension = "net/neoforged/neoforge/oldshape/test/IGameExtension";
        FuzzyMethodResolver neoforge = index(dir.resolve("neoforge.jar"),
                Map.of(ITEM, item(NEOFORGE_ITEM), GAME, gameShape(extension, false)));
        Map<String, byte[]> classes = Map.of(CALLER, caller(GAME));
        OldShapeRows rows = new OldShapeRows(List.of(methodRow(GAME)));

        assertTrue(OldShapeRelink.relink(classes, OldShapeRelink.HostIndex.of(neoforge, classes::get, "neoforge"), rows)
                .changed().isEmpty(), "an extension interface the index cannot read might hold the member");
        ClassLoader previous = ClassResourceInspector.offlineHost();
        ClassResourceInspector.setOfflineHost(hostJars(Map.of(extension, extensionWithDefault(extension))));
        try {
            assertTrue(OldShapeRelink.relink(classes, OldShapeRelink.HostIndex.of(neoforge, classes::get, "neoforge"), rows)
                    .changed().isEmpty(), "NeoForge's default method answers the call");
        } finally {
            ClassResourceInspector.setOfflineHost(previous);
        }
    }

    // ---- Relinking ----------------------------------------------------------------------------

    @Test
    @DisplayName("Sends a missing old instance call through the dispatch guard when the receiver can be overridden")
    void guardsAnOverridableReceiver() {
        Map<String, byte[]> classes = Map.of(CALLER, caller(GAME));
        OldShapeRelink.Result result = relink(classes, methodRow(GAME));

        assertEquals(1, result.sites());
        InvokeDynamicInsnNode site = only(InvokeDynamicInsnNode.class, result.changed().get(CALLER));
        assertEquals("describe", site.name);
        assertEquals("(L" + GAME + ";)Ljava/lang/String;", site.desc);
        assertEquals(OldShapeRelink.DISPATCH, site.bsm.getOwner());
        assertEquals(new Handle(Opcodes.H_INVOKESTATIC, BUILTINS, "describe", "(Ljava/lang/Object;)Ljava/lang/String;", false),
                site.bsmArgs[0]);
        assertTrue(result.builtins().contains(BUILTINS) && result.builtins().contains(OldShapeRelink.DISPATCH),
                "both the rebuilt class and the guard must be embedded: " + result.builtins());
    }

    @Test
    @DisplayName("Calls the rebuilt member directly when the receiver type is final")
    void callsDirectlyOnAFinalReceiver() {
        Map<String, byte[]> classes = Map.of(CALLER, caller(FINAL_GAME));
        OldShapeRelink.Result result = relink(classes, methodRow(FINAL_GAME));

        MethodInsnNode call = only(MethodInsnNode.class, result.changed().get(CALLER), Opcodes.INVOKESTATIC);
        assertEquals(BUILTINS, call.owner);
        assertFalse(result.builtins().contains(OldShapeRelink.DISPATCH));
    }

    @Test
    @DisplayName("Leaves a reference the host still has alone")
    void leavesALinkingReferenceAlone() {
        var hostHasIt = Map.of(GAME, game(false, Set.of("describe()Ljava/lang/String;", "<init>()V")));
        OldShapeRelink.Result result = relink(Map.of(CALLER, caller(GAME)), hostHasIt, methodRow(GAME));
        assertTrue(result.changed().isEmpty(), "a member the host has must never be replaced");
    }

    @Test
    @DisplayName("Leaves a reference alone when a class on its way up cannot be read")
    void leavesAnUnknownHierarchyAlone() {
        var unknownParent = Map.of(GAME, new OldShapeRelink.HostIndex.Shape(false, false, List.of("unknown/Parent"),
                Set.of("<init>()V"), Set.of()));
        OldShapeRelink.Result result = relink(Map.of(CALLER, caller(GAME)), unknownParent, methodRow(GAME));
        assertTrue(result.changed().isEmpty(), "an unreadable parent might still have the member");
    }

    @Test
    @DisplayName("Finds the row through a mod subclass named as the call's owner")
    void looksUpThroughAModSubclass() {
        Map<String, byte[]> classes = Map.of(CALLER, caller(MOD_OVERRIDE), MOD_OVERRIDE, modSubclass(false));
        OldShapeRelink.Result result = relink(classes, methodRow(GAME));
        assertEquals(1, result.sites());
        assertEquals("(L" + MOD_OVERRIDE + ";)Ljava/lang/String;",
                only(InvokeDynamicInsnNode.class, result.changed().get(CALLER)).desc);
    }

    @Test
    @DisplayName("Leaves a call alone when the mod's own class declares the old member")
    void leavesAModsOwnMemberAlone() {
        Map<String, byte[]> classes = Map.of(CALLER, caller(MOD_OVERRIDE), MOD_OVERRIDE, modSubclass(true));
        OldShapeRelink.Result result = relink(classes, methodRow(GAME));
        assertFalse(result.changed().containsKey(CALLER), "the call links to the mod's own method");
    }

    @Test
    @DisplayName("Turns a static field read into a call to the rebuilt getter")
    void replacesAStaticFieldRead() {
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        writer.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, CALLER, null, "java/lang/Object", null);
        MethodVisitor read = writer.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "read", "()I", null, null);
        read.visitCode();
        read.visitFieldInsn(Opcodes.GETSTATIC, GAME, "LEVEL", "I");
        read.visitInsn(Opcodes.IRETURN);
        read.visitMaxs(0, 0);
        read.visitEnd();
        writer.visitEnd();
        OldShapeRows.Row row = new OldShapeRows.Row(OldShapeRows.Kind.GETSTATIC, GAME, "LEVEL", "I", BUILTINS, "level", "()I",
                true, "26.4", "-");

        OldShapeRelink.Result result = relink(Map.of(CALLER, writer.toByteArray()), row);
        MethodInsnNode call = only(MethodInsnNode.class, result.changed().get(CALLER), Opcodes.INVOKESTATIC);
        assertEquals("level", call.name);
    }

    @Test
    @DisplayName("Turns new/dup/invokespecial of a missing constructor into the rebuilt factory")
    void replacesAStraightLineConstructor() throws Throwable {
        byte[] bytes = constructing(false);
        OldShapeRows.Row row = new OldShapeRows.Row(OldShapeRows.Kind.NEW, GAME, "<init>", "(I)V", BUILTINS, "create",
                "(I)Ljava/lang/Object;", true, "26.4", "-");
        OldShapeRelink.Result result = relink(Map.of(CALLER, bytes), row);

        byte[] relinked = result.changed().get(CALLER);
        assertNotNull(relinked);
        for (AbstractInsnNode insn : method(relinked, "make").instructions) {
            assertNotEquals(Opcodes.NEW, insn.getOpcode(), "the object is no longer created at the call site");
        }
        // The rebuilt class runs the factory; the generated class loads and runs without a VerifyError.
        Class<?> caller = new TestLoader(Map.of(CALLER, relinked)).loadClass(CALLER.replace('/', '.'));
        assertEquals("made 4", caller.getMethod("make").invoke(null));
    }

    @Test
    @DisplayName("Replaces every missing constructor in one method, not only the first")
    void replacesEachConstructorInAMethod() throws Throwable {
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        writer.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, CALLER, null, "java/lang/Object", null);
        MethodVisitor make = writer.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "make", "()Ljava/lang/String;", null, null);
        make.visitCode();
        for (int value : new int[]{1, 2}) {
            make.visitTypeInsn(Opcodes.NEW, GAME);
            make.visitInsn(Opcodes.DUP);
            make.visitLdcInsn(value);
            make.visitMethodInsn(Opcodes.INVOKESPECIAL, GAME, "<init>", "(I)V", false);
        }
        make.visitMethodInsn(Opcodes.INVOKESTATIC, "java/lang/String", "valueOf", "(Ljava/lang/Object;)Ljava/lang/String;", false);
        make.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/Object", "toString", "()Ljava/lang/String;", false);
        make.visitInsn(Opcodes.SWAP);
        make.visitInsn(Opcodes.POP);
        make.visitInsn(Opcodes.ARETURN);
        make.visitMaxs(0, 0);
        make.visitEnd();
        writer.visitEnd();
        OldShapeRows.Row row = new OldShapeRows.Row(OldShapeRows.Kind.NEW, GAME, "<init>", "(I)V", BUILTINS, "create",
                "(I)Ljava/lang/Object;", true, "26.4", "-");

        OldShapeRelink.Result result = relink(Map.of(CALLER, writer.toByteArray()), row);
        assertEquals(2, result.sites(), "both sites must move; the second must not read the first site's stale frame");
        Class<?> caller = new TestLoader(Map.of(CALLER, result.changed().get(CALLER))).loadClass(CALLER.replace('/', '.'));
        assertEquals("made 2", caller.getMethod("make").invoke(null));
    }

    @Test
    @DisplayName("Leaves a constructor alone when its arguments branch, since a frame there names the new object")
    void leavesABranchingConstructorAlone() {
        OldShapeRows.Row row = new OldShapeRows.Row(OldShapeRows.Kind.NEW, GAME, "<init>", "(I)V", BUILTINS, "create",
                "(I)Ljava/lang/Object;", true, "26.4", "-");
        OldShapeRelink.Result result = relink(Map.of(CALLER, constructing(true)), row);
        assertTrue(result.changed().isEmpty());
    }

    @Test
    @DisplayName("Never touches Retromod's own classes")
    void skipsRetromodClasses() {
        String own = "com/retromod/shim/common/Example";
        OldShapeRelink.Result result = relink(Map.of(own, caller(GAME, own)), methodRow(GAME));
        assertTrue(result.changed().isEmpty());
    }

    // ---- Dispatch guard -----------------------------------------------------------------------

    @Test
    @DisplayName("The guard runs a mod's own override of the old member, and the rebuilt member for the game's class")
    void guardKeepsModOverrides() throws Throwable {
        OldShapeRelink.Result result = relink(Map.of(CALLER, caller(GAME)), methodRow(GAME));
        Map<String, byte[]> loaded = new HashMap<>();
        loaded.put(GAME, gameClass(GAME, false));
        loaded.put(MOD_OVERRIDE, modSubclass(true));
        loaded.put(CALLER, result.changed().get(CALLER));
        TestLoader loader = new TestLoader(loaded);
        Class<?> caller = loader.loadClass(CALLER.replace('/', '.'));
        Class<?> game = loader.loadClass(GAME.replace('/', '.'));
        Object plain = game.getConstructor().newInstance();
        Object overriding = loader.loadClass(MOD_OVERRIDE.replace('/', '.')).getConstructor().newInstance();

        assertEquals("rebuilt", caller.getMethod("call", game).invoke(null, plain));
        assertEquals("mod", caller.getMethod("call", game).invoke(null, overriding),
                "a mod class that overrides the old member must still be called, as the old game dispatched");
    }

    // ---- The bundled table --------------------------------------------------------------------

    @Test
    @DisplayName("Every bundled row names a public static rebuilt member that exists with its descriptor")
    void bundledRowsPointAtRealMembers() throws IOException {
        List<String> problems = new ArrayList<>();
        for (OldShapeRows.Row row : OldShapeRows.bundled().rows()) {
            assertTrue(row.builtinOwner().startsWith(OldShapeRows.BUILTIN_PACKAGE), row.builtinOwner());
            MethodNode found = null;
            ClassNode builtin = classNode(row.builtinOwner());
            for (MethodNode method : builtin.methods) {
                if (method.name.equals(row.builtinName()) && method.desc.equals(row.builtinDesc())) found = method;
            }
            if (found == null) {
                problems.add("missing " + row.builtinOwner() + "." + row.builtinName() + row.builtinDesc());
            } else if ((found.access & (Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC)) != (Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC)) {
                problems.add("not public static: " + row.builtinName());
            }
            if (!row.exact() && "-".equals(row.note())) problems.add("a lossy row must say what it loses: " + row.key());
        }
        assertTrue(problems.isEmpty(), String.join("\n", problems));
        assertTrue(OldShapeRows.bundled().rows().size() >= 70, "the table lost rows");
    }

    @Test
    @DisplayName("Every transform path runs the pass")
    void everyPathRunsThePass() throws IOException {
        for (String path : List.of("com/retromod/core/FabricModTransformer", "com/retromod/core/ForgeModTransformer",
                "com/retromod/cli/RetromodCli", "com/retromod/aot/AotCompiler", "com/retromod/aot/FullAotCompiler")) {
            assertTrue(constantPool(path).contains("com/retromod/core/OldShapeRelink"), path + " no longer runs OldShapeRelink");
        }
    }

    @Test
    @DisplayName("The registry context carries no Forge or NeoForge class name, so a Fabric jar links cleanly")
    void registryContextNamesNoOtherLoader() throws IOException {
        for (String name : List.of("LegacyRegistryContext", "LegacyRegistryContext$ServerHooks")) {
            ClassNode node = classNode("com/retromod/legacyapi/minecraft/core/" + name);
            for (MethodNode method : node.methods) {
                for (AbstractInsnNode insn : method.instructions) {
                    if (insn instanceof MethodInsnNode call) {
                        assertFalse(call.owner.startsWith("net/minecraftforge/") || call.owner.startsWith("net/neoforged/"),
                                name + " calls " + call.owner);
                    }
                }
            }
        }
    }

    @Test
    @DisplayName("The rebuilt centered icon button takes 26.1's nine-argument constructor too")
    void centeredIconButtonTakesTheOldConstructor() throws IOException {
        ClassNode node = classNode("com/retromod/legacyapi/minecraft/client/gui/components/LegacyCenteredIconButton");
        String old = "(IILnet/minecraft/network/chat/Component;IILnet/minecraft/client/gui/components/WidgetSprites;"
                + "Lnet/minecraft/client/gui/components/Button$OnPress;Lnet/minecraft/network/chat/Component;"
                + "Lnet/minecraft/client/gui/components/Button$CreateNarration;)V";
        assertTrue(node.methods.stream().anyMatch(m -> m.name.equals("<init>") && m.desc.equals(old)));
    }

    // ---- Fixtures -----------------------------------------------------------------------------

    static final String ITEM = "net/minecraft/world/item/Item";
    static final String NEOFORGE_ITEM = "net/neoforged/neoforge/common/extensions/IItemExtension";
    static final String FORGE_ITEM = "net/minecraftforge/common/extensions/IForgeItem";

    /** Indexes a game jar of {@code classes}, as Retromod indexes the installed or {@code --mc-jar} host. */
    private static FuzzyMethodResolver index(Path jar, Map<String, byte[]> classes) throws IOException {
        try (java.util.jar.JarOutputStream out = new java.util.jar.JarOutputStream(java.nio.file.Files.newOutputStream(jar))) {
            for (Map.Entry<String, byte[]> entry : classes.entrySet()) {
                out.putNextEntry(new java.util.jar.JarEntry(entry.getKey() + ".class"));
                out.write(entry.getValue());
                out.closeEntry();
            }
        }
        FuzzyMethodResolver resolver = new FuzzyMethodResolver();
        resolver.indexJar(jar);
        return resolver;
    }

    /** The game's Item, which a loader's patched jar gives its extension interface. */
    private static byte[] item(String extension) {
        ClassWriter writer = new ClassWriter(0);
        writer.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, ITEM, null, "java/lang/Object",
                extension == null ? null : new String[]{extension});
        writer.visitEnd();
        return writer.toByteArray();
    }

    /** The stand-in game class as a host jar has it: maybe with a loader interface, maybe with the old member patched back in. */
    private static byte[] gameShape(String extension, boolean declaresOldMember) {
        ClassWriter writer = new ClassWriter(0);
        writer.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, GAME, null, "java/lang/Object",
                extension == null ? null : new String[]{extension});
        writer.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null).visitEnd();
        if (declaresOldMember) writer.visitMethod(Opcodes.ACC_PUBLIC, "describe", "()Ljava/lang/String;", null, null).visitEnd();
        writer.visitEnd();
        return writer.toByteArray();
    }

    /** Serves {@code classes} as class files, as {@code --host-jar} jars do offline. */
    private static ClassLoader hostJars(Map<String, byte[]> classes) {
        return new ClassLoader(null) {
            @Override
            public InputStream getResourceAsStream(String name) {
                byte[] bytes = name.endsWith(".class") ? classes.get(name.substring(0, name.length() - ".class".length())) : null;
                return bytes == null ? null : new java.io.ByteArrayInputStream(bytes);
            }
        };
    }

    /** A loader extension interface whose default method is the old member. */
    private static byte[] extensionWithDefault(String name) {
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        writer.visit(Opcodes.V21, Opcodes.ACC_PUBLIC | Opcodes.ACC_INTERFACE | Opcodes.ACC_ABSTRACT, name, null,
                "java/lang/Object", null);
        MethodVisitor describe = writer.visitMethod(Opcodes.ACC_PUBLIC, "describe", "()Ljava/lang/String;", null, null);
        describe.visitCode();
        describe.visitLdcInsn("loader");
        describe.visitInsn(Opcodes.ARETURN);
        describe.visitMaxs(0, 0);
        describe.visitEnd();
        writer.visitEnd();
        return writer.toByteArray();
    }

    private static OldShapeRelink.HostIndex.Shape game(boolean isFinal, Set<String> methods) {
        return new OldShapeRelink.HostIndex.Shape(false, isFinal, List.of("java/lang/Object"), methods, Set.of());
    }

    /** The mod's {@code classes} over a host whose game classes lack the old members, unless {@code overrides} says otherwise. */
    private static OldShapeRelink.HostIndex host(Map<String, byte[]> classes, Map<String, OldShapeRelink.HostIndex.Shape> overrides) {
        Map<String, OldShapeRelink.HostIndex.Shape> shapes = new HashMap<>();
        shapes.put(GAME, game(false, Set.of("<init>()V")));
        shapes.put(FINAL_GAME, game(true, Set.of("<init>()V")));
        shapes.put("java/lang/Object", new OldShapeRelink.HostIndex.Shape(false, false, List.of(),
                Set.of("<init>()V", "toString()Ljava/lang/String;"), Set.of()));
        shapes.putAll(overrides);
        return OldShapeRelink.HostIndex.over(classes::get, shapes::get);
    }

    private static OldShapeRelink.Result relink(Map<String, byte[]> classes, OldShapeRows.Row row) {
        return relink(classes, Map.of(), row);
    }

    private static OldShapeRelink.Result relink(Map<String, byte[]> classes, Map<String, OldShapeRelink.HostIndex.Shape> host,
            OldShapeRows.Row row) {
        return OldShapeRelink.relink(classes, host(classes, host), new OldShapeRows(List.of(row)));
    }

    private static OldShapeRows.Row methodRow(String owner) {
        return new OldShapeRows.Row(OldShapeRows.Kind.METHOD, owner, "describe", "()Ljava/lang/String;", BUILTINS, "describe",
                "(Ljava/lang/Object;)Ljava/lang/String;", true, "26.4", "-");
    }

    private static byte[] caller(String receiver) {
        return caller(receiver, CALLER);
    }

    /** {@code static String call(GameBase b) { return b.describe(); }}, with the call's owner set to {@code receiver}. */
    private static byte[] caller(String receiver, String name) {
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        writer.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, name, null, "java/lang/Object", null);
        MethodVisitor call = writer.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "call", "(L" + GAME + ";)Ljava/lang/String;",
                null, null);
        call.visitCode();
        call.visitVarInsn(Opcodes.ALOAD, 0);
        if (!receiver.equals(GAME)) call.visitTypeInsn(Opcodes.CHECKCAST, receiver);
        call.visitMethodInsn(Opcodes.INVOKEVIRTUAL, receiver, "describe", "()Ljava/lang/String;", false);
        call.visitInsn(Opcodes.ARETURN);
        call.visitMaxs(0, 0);
        call.visitEnd();
        writer.visitEnd();
        return writer.toByteArray();
    }

    /** {@code static Object make() { return new GameBase(4); }}, optionally with a branch in its argument. */
    private static byte[] constructing(boolean branch) {
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS) {
            @Override
            protected String getCommonSuperClass(String a, String b) {
                return "java/lang/Object";
            }
        };
        writer.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, CALLER, null, "java/lang/Object", null);
        MethodVisitor make = writer.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "make", "()Ljava/lang/Object;", null, null);
        make.visitCode();
        make.visitTypeInsn(Opcodes.NEW, GAME);
        make.visitInsn(Opcodes.DUP);
        if (branch) {
            Label other = new Label();
            Label done = new Label();
            make.visitMethodInsn(Opcodes.INVOKESTATIC, "java/lang/Boolean", "getBoolean", "(Ljava/lang/String;)Z", false);
            make.visitJumpInsn(Opcodes.IFEQ, other);
            make.visitInsn(Opcodes.ICONST_4);
            make.visitJumpInsn(Opcodes.GOTO, done);
            make.visitLabel(other);
            make.visitInsn(Opcodes.ICONST_5);
            make.visitLabel(done);
        } else {
            make.visitInsn(Opcodes.ICONST_4);
        }
        make.visitMethodInsn(Opcodes.INVOKESPECIAL, GAME, "<init>", "(I)V", false);
        make.visitInsn(Opcodes.ARETURN);
        make.visitMaxs(0, 0);
        make.visitEnd();
        writer.visitEnd();
        return writer.toByteArray();
    }

    /** The stand-in game class: a public class with a no-argument constructor and no old member. */
    private static byte[] gameClass(String name, boolean isFinal) {
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        writer.visit(Opcodes.V21, Opcodes.ACC_PUBLIC | (isFinal ? Opcodes.ACC_FINAL : 0), name, null, "java/lang/Object", null);
        constructor(writer, "java/lang/Object");
        writer.visitEnd();
        return writer.toByteArray();
    }

    /** A mod subclass of the game class that may override the old member. */
    private static byte[] modSubclass(boolean overrides) {
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        writer.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, MOD_OVERRIDE, null, GAME, null);
        constructor(writer, GAME);
        if (overrides) {
            MethodVisitor describe = writer.visitMethod(Opcodes.ACC_PUBLIC, "describe", "()Ljava/lang/String;", null, null);
            describe.visitCode();
            describe.visitLdcInsn("mod");
            describe.visitInsn(Opcodes.ARETURN);
            describe.visitMaxs(0, 0);
            describe.visitEnd();
        }
        writer.visitEnd();
        return writer.toByteArray();
    }

    private static void constructor(ClassWriter writer, String parent) {
        MethodVisitor init = writer.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, parent, "<init>", "()V", false);
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();
    }

    private static MethodNode method(byte[] bytes, String name) {
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        return node.methods.stream().filter(m -> m.name.equals(name)).findFirst().orElseThrow();
    }

    private static <T extends AbstractInsnNode> T only(Class<T> type, byte[] bytes) {
        return only(type, bytes, -1);
    }

    /** The one instruction of {@code type}, and of {@code opcode} unless it is negative, in the class's static methods. */
    private static <T extends AbstractInsnNode> T only(Class<T> type, byte[] bytes, int opcode) {
        assertNotNull(bytes, "the class was not relinked");
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        List<T> found = new ArrayList<>();
        for (MethodNode method : node.methods) {
            if ((method.access & Opcodes.ACC_STATIC) == 0) continue;
            for (AbstractInsnNode insn : method.instructions) {
                if (type.isInstance(insn) && (opcode < 0 || insn.getOpcode() == opcode)) found.add(type.cast(insn));
            }
        }
        assertEquals(1, found.size(), "expected one " + type.getSimpleName());
        return found.get(0);
    }

    private static ClassNode classNode(String internalName) throws IOException {
        try (InputStream in = OldShapeRelinkTest.class.getResourceAsStream("/" + internalName + ".class")) {
            assertNotNull(in, "class not found on the test classpath: " + internalName);
            ClassNode node = new ClassNode();
            new ClassReader(in).accept(node, 0);
            return node;
        }
    }

    private static String constantPool(String internalName) throws IOException {
        try (InputStream in = OldShapeRelinkTest.class.getResourceAsStream("/" + internalName + ".class")) {
            assertNotNull(in, "class not found on the test classpath: " + internalName);
            return new String(in.readAllBytes(), StandardCharsets.ISO_8859_1);
        }
    }

    /** Defines the generated classes; everything else, Retromod's guard included, comes from the test class path. */
    private static final class TestLoader extends ClassLoader {
        private final Map<String, byte[]> classes;

        TestLoader(Map<String, byte[]> classes) {
            super(OldShapeRelinkTest.class.getClassLoader());
            this.classes = classes;
        }

        @Override
        protected Class<?> findClass(String name) throws ClassNotFoundException {
            byte[] bytes = classes.get(name.replace('.', '/'));
            if (bytes == null) throw new ClassNotFoundException(name);
            return defineClass(name, bytes, 0, bytes.length);
        }
    }
}
