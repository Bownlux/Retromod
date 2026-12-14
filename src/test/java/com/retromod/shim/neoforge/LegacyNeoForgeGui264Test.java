/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.neoforge;

import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.AnnotationVisitor;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;

import java.io.InputStream;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.objectweb.asm.Opcodes.*;

/** NeoForge 26.3 HUD layer mixins and events, scroll panels and enum arguments keep working on NeoForge 26.4. */
class LegacyNeoForgeGui264Test {

    private static final String G = LegacyNeoForgeGui264.GRAPHICS;
    private static final String TRACKER = LegacyNeoForgeGui264.TRACKER;
    private static final String CALLBACK = "org/spongepowered/asm/mixin/injection/callback/CallbackInfo";
    private static final String MANAGER = LegacyLayerMixinHandlers264.LAYER_MANAGER;
    private static final String MIXIN = "mod/mixins/LayerManagerMixin";
    private static final Path HOST_264 = Path.of(System.getProperty("user.home"),
            "Development/Minecraft/RetroMod/.retromod-work/issuetest/v264/h264neo");

    private final RetromodTransformer transformer = RetromodTransformer.getInstance();
    private final String savedTarget = RetromodVersion.TARGET_MC_VERSION;

    /** What the stand-in handler body saw. */
    public static final class Seen {
        public static Object tracker;
        public static boolean cancelled;

        public static void handled(Object tracker, Object callback) {
            Seen.tracker = tracker;
            Seen.cancelled = callback != null;
        }
    }

    @AfterEach
    void restore() {
        RetromodVersion.TARGET_MC_VERSION = savedTarget;
        transformer.clearRedirectsForTesting();
    }

    @Test
    void aLayerManagerHandlerThatReadsTheTrackerFitsThe264MethodAndReadsTheFramesTracker() throws Exception {
        byte[] repaired = LegacyLayerMixinHandlers264.apply(gnetumShapedMixin("renderInner"));

        ClassNode node = node(repaired);
        MethodNode handler = method(node, "onRenderInner");
        assertEquals("(" + G + "L" + CALLBACK + ";)V", handler.desc, "the handler takes the 26.4 method's graphics alone");
        AnnotationNode inject = handler.visibleAnnotations.get(0);
        assertEquals(List.of("renderInner(" + G + ")V"), inject.values.get(inject.values.indexOf("method") + 1),
                "a selector spelling the 26.3 descriptor names the 26.4 one");

        // Run the handler on stand-ins: it must pass on the frame's tracker and the callback it was given.
        Seen.tracker = null;
        Seen.cancelled = false;
        Loader loader = new Loader(Map.of(MIXIN, repaired, "net/minecraft/client/Minecraft", minecraft(),
                "net/minecraft/client/DeltaTracker", empty("net/minecraft/client/DeltaTracker"),
                "net/minecraft/client/gui/GuiGraphicsExtractor", empty("net/minecraft/client/gui/GuiGraphicsExtractor"),
                CALLBACK, empty(CALLBACK)));
        Class<?> mixin = loader.loadClass(MIXIN.replace('/', '.'));
        Object graphics = loader.loadClass("net.minecraft.client.gui.GuiGraphicsExtractor").getConstructor().newInstance();
        Object callback = loader.loadClass(CALLBACK.replace('/', '.')).getConstructor().newInstance();
        Method run = mixin.getDeclaredMethod("onRenderInner", graphics.getClass(), callback.getClass());
        run.setAccessible(true);
        run.invoke(mixin.getConstructor().newInstance(), graphics, callback);
        Object frameTracker = loader.loadClass("net.minecraft.client.Minecraft").getField("TRACKER").get(null);
        assertSame(frameTracker, Seen.tracker, "the handler reads Minecraft's delta tracker where it read its parameter");
        assertTrue(Seen.cancelled, "the callback still arrives in its new slot");
    }

    @Test
    void handlersOnOtherMethodsOrClassesAreLeftAlone() {
        byte[] other = gnetumShapedMixin("initModdedLayers");
        assertSame(other, LegacyLayerMixinHandlers264.apply(other));
    }

    @Test
    void anOldLayerEventIsBuiltWithoutTheTracker() {
        RetromodVersion.TARGET_MC_VERSION = "26.4";
        LegacyNeoForgeGui264.register(transformer);
        ClassNode out = node(transformer.transformClass(eventPoster(), "mod/Poster.class"));

        List<String> calls = new ArrayList<>();
        for (AbstractInsnNode insn : method(out, "post").instructions) {
            if (insn instanceof MethodInsnNode call) calls.add(call.owner + "." + call.name + call.desc);
            assertFalse(insn instanceof TypeInsnNode type && type.getOpcode() == NEW, "no event is built with the old constructor");
        }
        String pre = LegacyNeoForgeGui264.LAYER_EVENT + "$Pre";
        assertEquals(List.of(LegacyNeoForgeGui264.HELPER + ".pre(" + G + TRACKER + LegacyNeoForgeGui264.LAYER_ARGS + ")L" + pre + ";"),
                calls);
        ClassNode helper = node(transformer.getSyntheticClasses().get(LegacyNeoForgeGui264.HELPER));
        MethodInsnNode built = null;
        for (AbstractInsnNode insn : method(helper, "pre").instructions) {
            if (insn instanceof MethodInsnNode call) built = call;
        }
        assertNotNull(built);
        assertEquals(pre + ".<init>" + LegacyNeoForgeGui264.NEW_LAYER_DESC, built.owner + "." + built.name + built.desc,
                "the helper builds 26.4's event from the graphics, name and layer");
        assertTrue(transformer.isPostProcessEnabled(LegacyScrollPanelAdapter.FLAG));
        assertTrue(transformer.isPostProcessEnabled(LegacyLayerMixinHandlers264.FLAG));
    }

    @Test
    void aSectionRenderersBufferAndAnEnumArgumentGoToTheRebuiltClasses() {
        RetromodVersion.TARGET_MC_VERSION = "26.4";
        LegacyNeoForgeGui264.register(transformer);
        ClassNode out = node(transformer.transformClass(sectionRenderer(), "mod/Overlay.class"));

        List<String> calls = new ArrayList<>();
        for (MethodNode method : out.methods) {
            for (AbstractInsnNode insn : method.instructions) {
                if (insn instanceof MethodInsnNode call) calls.add(call.owner + "." + call.name);
            }
        }
        assertTrue(calls.contains(LegacyNeoForgeGui264.SECTION_BUFFERS + ".getOrCreateChunkBuffer"),
                "the old vertex buffer comes from the rebuilt quad writer: " + calls);
        assertTrue(calls.contains(LegacyNeoForgeGui264.REBUILT_ENUM_ARGUMENT + ".enumArgument"),
                "the removed enum argument is the rebuilt one: " + calls);
        assertTrue(transformer.getSyntheticClasses().containsKey(LegacyNeoForgeGui264.SECTION_BUFFERS));
        assertTrue(transformer.getSyntheticClasses().containsKey(
                com.retromod.shim.common.RebuiltApiClasses.ROOT + "minecraft/client/renderer/block/LegacyFluidOutputs"),
                "the quad writer it builds on travels with it");
    }

    @Test
    void theRebuiltEnumArgumentParsesSuggestsAndRejectsLikeTheOldOne() throws Exception {
        Path brigadier = HOST_264.resolve("brigadier-1.3.11.jar");
        assumeTrue(Files.isRegularFile(brigadier), "no brigadier jar from the 26.4 host");
        String rebuilt = LegacyNeoForgeGui264.REBUILT_ENUM_ARGUMENT;
        byte[] bytes;
        try (InputStream in = LegacyNeoForgeGui264Test.class.getClassLoader().getResourceAsStream(rebuilt + ".class")) {
            assertNotNull(in, rebuilt + " is on the test classpath");
            bytes = in.readAllBytes();
        }
        try (URLClassLoader host = new URLClassLoader(new URL[] {brigadier.toUri().toURL()}, ClassLoader.getPlatformClassLoader())) {
            Loader loader = new Loader(withStandIns(brigadier, rebuilt, bytes), host);
            Class<?> argumentClass = loader.loadClass(rebuilt.replace('/', '.'));
            Object argument = argumentClass.getMethod("enumArgument", Class.class).invoke(null, java.time.DayOfWeek.class);
            Class<?> readerClass = host.loadClass("com.mojang.brigadier.StringReader");
            Method parse = argumentClass.getMethod("parse", readerClass);

            assertEquals(java.time.DayOfWeek.MONDAY, parse.invoke(argument, reader(readerClass, "MONDAY rest")));
            InvocationTargetException wrong = assertThrows(InvocationTargetException.class,
                    () -> parse.invoke(argument, reader(readerClass, "monday")), "a name in the wrong case is not a constant");
            assertEquals("com.mojang.brigadier.exceptions.CommandSyntaxException", wrong.getCause().getClass().getName());
            assertTrue(wrong.getCause().getMessage().contains("MONDAY"), "the error lists the constants: " + wrong.getCause().getMessage());

            Class<?> builderClass = host.loadClass("com.mojang.brigadier.suggestion.SuggestionsBuilder");
            Object builder = builderClass.getConstructor(String.class, int.class).newInstance("t", 0);
            Class<?> contextClass = host.loadClass("com.mojang.brigadier.context.CommandContext");
            Object future = argumentClass.getMethod("listSuggestions", contextClass, builderClass).invoke(argument, null, builder);
            Object suggestions = ((CompletableFuture<?>) future).get();
            List<String> texts = new ArrayList<>();
            for (Object suggestion : (List<?>) suggestions.getClass().getMethod("getList").invoke(suggestions)) {
                texts.add((String) suggestion.getClass().getMethod("getText").invoke(suggestion));
            }
            assertEquals(List.of("THURSDAY", "TUESDAY"), texts.stream().sorted().toList());
            assertEquals(7, ((Collection<?>) argumentClass.getMethod("getExamples").invoke(argument)).size());
        }
    }

    @Test
    void theRebuiltEnumArgumentReachesClientsAsTheHostsWordArgument() throws Exception {
        Path brigadier = HOST_264.resolve("brigadier-1.3.11.jar");
        assumeTrue(Files.isRegularFile(brigadier), "no brigadier jar from the 26.4 host");
        String rebuilt = LegacyNeoForgeGui264.REBUILT_ENUM_ARGUMENT;
        byte[] bytes;
        try (InputStream in = LegacyNeoForgeGui264Test.class.getClassLoader().getResourceAsStream(rebuilt + ".class")) {
            assertNotNull(in, rebuilt + " is on the test classpath");
            bytes = in.readAllBytes();
        }
        try (URLClassLoader host = new URLClassLoader(new URL[] {brigadier.toUri().toURL()}, ClassLoader.getPlatformClassLoader())) {
            Loader loader = new Loader(withStandIns(brigadier, rebuilt, bytes), host);
            Class<?> argumentClass = loader.loadClass(rebuilt.replace('/', '.'));
            Object argument = argumentClass.getMethod("enumArgument", Class.class).invoke(null, java.time.DayOfWeek.class);
            Class<?> wrapper = loader.loadClass("net.minecraft.commands.arguments.SerializableArgument$BrigadierWrapper");
            assertTrue(wrapper.isInstance(argument), "26.4's command tree accepts only serializable arguments");

            // Every client reads the host's word argument; a type of Retromod's own would stop clients without it.
            Object word = loader.loadClass(CommandArgumentStandIns264.STRING_ARGUMENT).getField("WORD").get(null);
            assertSame(word, wrapper.getMethod("argument").invoke(argument));

            // The server still parses the constant, and the word ends where the client's word ends.
            Class<?> readerClass = host.loadClass("com.mojang.brigadier.StringReader");
            Object reader = reader(readerClass, "FRIDAY now");
            assertEquals(java.time.DayOfWeek.FRIDAY, argumentClass.getMethod("parse", readerClass).invoke(argument, reader));
            assertEquals(6, readerClass.getMethod("getCursor").invoke(reader));
        }
    }

    // The rebuilt argument and the 26.4 argument types it implements and names, defined together over brigadier.
    private static Map<String, byte[]> withStandIns(Path brigadier, String rebuilt, byte[] bytes) throws Exception {
        Path work = Files.createTempDirectory("retromod-argument-standins");
        try {
            Map<String, byte[]> classes = new java.util.HashMap<>(CommandArgumentStandIns264.compile(brigadier, work));
            classes.put(rebuilt, bytes);
            return classes;
        } finally {
            try (var files = Files.walk(work)) {
                files.sorted(java.util.Comparator.reverseOrder()).forEach(path -> path.toFile().delete());
            }
        }
    }

    @Test
    void anAccessorOfTheScreensPageListGivesWayToTheRebuiltPages() {
        Map<String, byte[]> jar = Map.of(ACCESSOR, pagesAccessor(), HELPER_CLASS, pageHelper());

        ClassNode accessor = node(LegacyCreativePagesAdapter.apply(pagesAccessor(), jar::get));
        assertTrue(accessor.methods.stream().noneMatch(m -> m.name.equals("getPages")),
                "Mixin could not fit the list getter to 26.4's page manager field, so it goes");
        assertTrue(accessor.methods.stream().anyMatch(m -> m.name.equals("invokeSelectTab")), "the other members stay");

        ClassNode helper = node(LegacyCreativePagesAdapter.apply(pageHelper(), jar::get));
        List<String> calls = new ArrayList<>();
        for (AbstractInsnNode insn : method(helper, "pages").instructions) {
            if (insn instanceof MethodInsnNode call) calls.add(call.owner + "." + call.name + call.desc);
        }
        assertEquals(List.of(LegacyNeoForgeGui264.CREATIVE_PAGES + ".pages(Ljava/lang/Object;)Ljava/util/List;"), calls);
    }

    @Test
    void theRebuiltPagesReadAndTurnThe264PageManager() throws Exception {
        Map<String, byte[]> classes = new java.util.HashMap<>();
        for (String rebuilt : List.of(LegacyNeoForgeGui264.CREATIVE_PAGES, LegacyNeoForgeGui264.PAGE)) {
            classes.put(rebuilt, rebuiltClass(rebuilt));
        }
        classes.put(TAB, empty(TAB));
        classes.put(MANAGER_264, pageManager());
        classes.put("mod/Screen", screenWithManager());
        Loader loader = new Loader(classes);
        Class<?> pagesClass = loader.loadClass(LegacyNeoForgeGui264.CREATIVE_PAGES.replace('/', '.'));
        Class<?> pageClass = loader.loadClass(LegacyNeoForgeGui264.PAGE.replace('/', '.'));
        Object screen = loader.loadClass("mod.Screen").getConstructor().newInstance();

        List<?> pages = (List<?>) pagesClass.getMethod("pages", Object.class).invoke(null, screen);
        assertEquals(3, pages.size(), "one page per tab list of the manager");
        Method current = pagesClass.getMethod("getCurrentPage", Object.class);
        assertEquals(0, pages.indexOf(current.invoke(null, screen)), "the current page is found in the list");
        pagesClass.getMethod("setCurrentPage", Object.class, pageClass).invoke(null, screen, pages.get(2));
        assertEquals(2, pages.indexOf(current.invoke(null, screen)), "turning a page goes through the manager");
        Object manager = screen.getClass().getField("tabPages").get(screen);
        assertEquals(List.of(2, true), manager.getClass().getField("turns").get(manager), "the manager turned like its own buttons");
    }

    @Test
    void aPageShowsTheTabsEveryPageShowsAfterItsOwn() throws Exception {
        Map<String, byte[]> classes = new java.util.HashMap<>();
        classes.put(LegacyNeoForgeGui264.PAGE, rebuiltClass(LegacyNeoForgeGui264.PAGE));
        classes.put(TAB, tabStandIn());
        classes.put(ROW, rowStandIn());
        classes.put(TAB_REGISTRY, tabRegistryStandIn());
        Loader loader = new Loader(classes);
        Class<?> tabClass = loader.loadClass(TAB.replace('/', '.'));
        Class<?> rowClass = loader.loadClass(ROW.replace('/', '.'));
        Object top = rowClass.getField("TOP").get(null);
        Object bottom = rowClass.getField("BOTTOM").get(null);
        java.lang.reflect.Constructor<?> tab = tabClass.getConstructor(rowClass, int.class, boolean.class);

        // Six page tabs whose own row and column say nothing, so only their place on the page can place them.
        List<Object> pageTabs = new ArrayList<>();
        for (int i = 0; i < 6; i++) pageTabs.add(tab.newInstance(bottom, 9, true));
        // NeoForge's four default tabs where vanilla puts them; operator blocks hide from a player who is not one.
        Object hotbar = tab.newInstance(top, 5, true);
        Object search = tab.newInstance(top, 6, true);
        Object opBlocks = tab.newInstance(bottom, 5, false);
        Object inventory = tab.newInstance(bottom, 6, true);
        loader.loadClass(TAB_REGISTRY.replace('/', '.')).getField("defaults").set(null, List.of(hotbar, search, opBlocks, inventory));
        Class<?> pageClass = loader.loadClass(LegacyNeoForgeGui264.PAGE.replace('/', '.'));
        Object page = pageClass.getConstructor(List.class).newInstance(pageTabs);

        List<?> visible = (List<?>) pageClass.getMethod("getVisibleTabs").invoke(page);
        List<Object> expected = new ArrayList<>(pageTabs);
        expected.addAll(List.of(hotbar, search, inventory));
        assertEquals(expected, visible, "the page's tabs, then the default tabs that show, as NeoForge 26.3's page listed them");
        assertSame(hotbar, visible.get(visible.indexOf(pageTabs.get(5)) + 1),
                "a controller's next tab from the page's last tab reaches the saved hotbars");
        assertEquals(pageTabs, pageClass.getMethod("pageTabs").invoke(page), "the page alone is what the manager holds");

        Method isTop = pageClass.getMethod("isTop", tabClass);
        Method column = pageClass.getMethod("getColumn", tabClass);
        assertEquals(List.of(true, 4), List.of(isTop.invoke(page, pageTabs.get(4)), column.invoke(page, pageTabs.get(4))),
                "the fifth page tab ends the top row");
        assertEquals(List.of(false, 0), List.of(isTop.invoke(page, pageTabs.get(5)), column.invoke(page, pageTabs.get(5))),
                "the sixth page tab starts the bottom row");
        assertEquals(List.of(true, 6), List.of(isTop.invoke(page, search), column.invoke(page, search)),
                "search sits where its own row and column put it");
        assertEquals(List.of(false, 6), List.of(isTop.invoke(page, inventory), column.invoke(page, inventory)),
                "the inventory tab sits where its own row and column put it");
    }

    // ---- stand-ins ----

    private static final String TAB = "net/minecraft/world/item/CreativeModeTab";
    private static final String ROW = TAB + "$Row";
    private static final String TAB_REGISTRY = "net/neoforged/neoforge/common/CreativeModeTabRegistry";

    private static byte[] rebuiltClass(String name) throws Exception {
        try (InputStream in = LegacyNeoForgeGui264Test.class.getClassLoader().getResourceAsStream(name + ".class")) {
            assertNotNull(in, name + " is on the test classpath");
            return in.readAllBytes();
        }
    }

    // A creative tab with the row, column and visibility it was built with.
    private static byte[] tabStandIn() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V17, ACC_PUBLIC | ACC_SUPER, TAB, null, "java/lang/Object", null);
        String[][] parts = {{"row", "L" + ROW + ";"}, {"column", "I"}, {"shouldDisplay", "Z"}};
        for (String[] part : parts) cw.visitField(ACC_PRIVATE | ACC_FINAL, part[0], part[1], null, null).visitEnd();
        MethodVisitor init = cw.visitMethod(ACC_PUBLIC, "<init>", "(L" + ROW + ";IZ)V", null, null);
        init.visitCode();
        init.visitVarInsn(ALOAD, 0);
        init.visitMethodInsn(INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        int[] loads = {ALOAD, ILOAD, ILOAD};
        for (int i = 0; i < parts.length; i++) {
            init.visitVarInsn(ALOAD, 0);
            init.visitVarInsn(loads[i], i + 1);
            init.visitFieldInsn(PUTFIELD, TAB, parts[i][0], parts[i][1]);
        }
        init.visitInsn(RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();
        int[] returns = {ARETURN, IRETURN, IRETURN};
        for (int i = 0; i < parts.length; i++) {
            MethodVisitor getter = cw.visitMethod(ACC_PUBLIC, parts[i][0], "()" + parts[i][1], null, null);
            getter.visitCode();
            getter.visitVarInsn(ALOAD, 0);
            getter.visitFieldInsn(GETFIELD, TAB, parts[i][0], parts[i][1]);
            getter.visitInsn(returns[i]);
            getter.visitMaxs(0, 0);
            getter.visitEnd();
        }
        cw.visitEnd();
        return cw.toByteArray();
    }

    // The tab row with its two constants.
    private static byte[] rowStandIn() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V17, ACC_PUBLIC | ACC_FINAL | ACC_SUPER, ROW, null, "java/lang/Object", null);
        MethodVisitor init = cw.visitMethod(ACC_PRIVATE, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(ALOAD, 0);
        init.visitMethodInsn(INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        init.visitInsn(RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();
        MethodVisitor clinit = cw.visitMethod(ACC_STATIC, "<clinit>", "()V", null, null);
        clinit.visitCode();
        for (String row : List.of("TOP", "BOTTOM")) {
            cw.visitField(ACC_PUBLIC | ACC_STATIC | ACC_FINAL, row, "L" + ROW + ";", null, null).visitEnd();
            clinit.visitTypeInsn(NEW, ROW);
            clinit.visitInsn(DUP);
            clinit.visitMethodInsn(INVOKESPECIAL, ROW, "<init>", "()V", false);
            clinit.visitFieldInsn(PUTSTATIC, ROW, row, "L" + ROW + ";");
        }
        clinit.visitInsn(RETURN);
        clinit.visitMaxs(0, 0);
        clinit.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    // NeoForge's tab registry, answering getDefaultTabs() with the list the test puts in its field.
    private static byte[] tabRegistryStandIn() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V17, ACC_PUBLIC | ACC_FINAL | ACC_SUPER, TAB_REGISTRY, null, "java/lang/Object", null);
        cw.visitField(ACC_PUBLIC | ACC_STATIC, "defaults", "Ljava/util/List;", null, null).visitEnd();
        MethodVisitor defaults = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "getDefaultTabs", "()Ljava/util/List;", null, null);
        defaults.visitCode();
        defaults.visitFieldInsn(GETSTATIC, TAB_REGISTRY, "defaults", "Ljava/util/List;");
        defaults.visitInsn(ARETURN);
        defaults.visitMaxs(0, 0);
        defaults.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static Object reader(Class<?> readerClass, String text) throws Exception {
        return readerClass.getConstructor(String.class).newInstance(text);
    }

    // Gnetum's shape: @Inject(method = "<target>(graphics, tracker)V", at = HEAD) handler(graphics, tracker, callback).
    private static byte[] gnetumShapedMixin(String target) {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V17, ACC_PUBLIC | ACC_SUPER, MIXIN, null, "java/lang/Object", null);
        AnnotationVisitor mixin = cw.visitAnnotation("Lorg/spongepowered/asm/mixin/Mixin;", false);
        AnnotationVisitor targets = mixin.visitArray("value");
        targets.visit(null, Type.getObjectType(MANAGER));
        targets.visitEnd();
        mixin.visitEnd();
        MethodVisitor init = cw.visitMethod(ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(ALOAD, 0);
        init.visitMethodInsn(INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        init.visitInsn(RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();
        MethodVisitor handler = cw.visitMethod(ACC_PRIVATE, "onRenderInner", "(" + G + TRACKER + "L" + CALLBACK + ";)V", null, null);
        AnnotationVisitor inject = handler.visitAnnotation("Lorg/spongepowered/asm/mixin/injection/Inject;", true);
        AnnotationVisitor methods = inject.visitArray("method");
        methods.visit(null, target + "(" + G + TRACKER + ")V");
        methods.visitEnd();
        inject.visitEnd();
        handler.visitCode();
        // A local after the parameters, as a real handler's loop variables are.
        handler.visitVarInsn(ALOAD, 3);
        handler.visitVarInsn(ASTORE, 4);
        handler.visitVarInsn(ALOAD, 2);
        handler.visitVarInsn(ALOAD, 4);
        handler.visitMethodInsn(INVOKESTATIC, Seen.class.getName().replace('.', '/'), "handled",
                "(Ljava/lang/Object;Ljava/lang/Object;)V", false);
        handler.visitInsn(RETURN);
        handler.visitMaxs(0, 0);
        handler.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    // Minecraft.getInstance().getDeltaTracker() answers one tracker, kept in TRACKER for the check.
    private static byte[] minecraft() {
        String mc = "net/minecraft/client/Minecraft";
        String tracker = "net/minecraft/client/DeltaTracker";
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V17, ACC_PUBLIC | ACC_SUPER, mc, null, "java/lang/Object", null);
        cw.visitField(ACC_PUBLIC | ACC_STATIC | ACC_FINAL, "TRACKER", "L" + tracker + ";", null, null).visitEnd();
        MethodVisitor clinit = cw.visitMethod(ACC_STATIC, "<clinit>", "()V", null, null);
        clinit.visitCode();
        clinit.visitTypeInsn(NEW, tracker);
        clinit.visitInsn(DUP);
        clinit.visitMethodInsn(INVOKESPECIAL, tracker, "<init>", "()V", false);
        clinit.visitFieldInsn(PUTSTATIC, mc, "TRACKER", "L" + tracker + ";");
        clinit.visitInsn(RETURN);
        clinit.visitMaxs(0, 0);
        clinit.visitEnd();
        MethodVisitor init = cw.visitMethod(ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(ALOAD, 0);
        init.visitMethodInsn(INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        init.visitInsn(RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();
        MethodVisitor instance = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "getInstance", "()L" + mc + ";", null, null);
        instance.visitCode();
        instance.visitTypeInsn(NEW, mc);
        instance.visitInsn(DUP);
        instance.visitMethodInsn(INVOKESPECIAL, mc, "<init>", "()V", false);
        instance.visitInsn(ARETURN);
        instance.visitMaxs(0, 0);
        instance.visitEnd();
        MethodVisitor get = cw.visitMethod(ACC_PUBLIC, "getDeltaTracker", "()L" + tracker + ";", null, null);
        get.visitCode();
        get.visitFieldInsn(GETSTATIC, mc, "TRACKER", "L" + tracker + ";");
        get.visitInsn(ARETURN);
        get.visitMaxs(0, 0);
        get.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static byte[] empty(String name) {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V17, ACC_PUBLIC | ACC_SUPER, name, null, "java/lang/Object", null);
        MethodVisitor init = cw.visitMethod(ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(ALOAD, 0);
        init.visitMethodInsn(INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        init.visitInsn(RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    // Lighty's shape: a section renderer that asks the context for a layer's vertex buffer, and a client command enum argument.
    private static byte[] sectionRenderer() {
        String layer = "Lnet/minecraft/client/renderer/chunk/ChunkSectionLayer;";
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V17, ACC_PUBLIC | ACC_SUPER, "mod/Overlay", null, "java/lang/Object", null);
        MethodVisitor buffer = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "buffer",
                "(L" + LegacyNeoForgeGui264.SECTION_CONTEXT + ";" + layer + ")Ljava/lang/Object;", null, null);
        buffer.visitCode();
        buffer.visitVarInsn(ALOAD, 0);
        buffer.visitVarInsn(ALOAD, 1);
        buffer.visitMethodInsn(INVOKEVIRTUAL, LegacyNeoForgeGui264.SECTION_CONTEXT, "getOrCreateChunkBuffer",
                "(" + layer + ")Lcom/mojang/blaze3d/vertex/VertexConsumer;", false);
        buffer.visitInsn(ARETURN);
        buffer.visitMaxs(0, 0);
        buffer.visitEnd();
        String argument = LegacyNeoForgeGui264.ENUM_ARGUMENT;
        MethodVisitor enums = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "argument", "()Ljava/lang/Object;", null, null);
        enums.visitCode();
        enums.visitLdcInsn(Type.getType("Ljava/time/DayOfWeek;"));
        enums.visitMethodInsn(INVOKESTATIC, argument, "enumArgument", "(Ljava/lang/Class;)L" + argument + ";", false);
        enums.visitInsn(ARETURN);
        enums.visitMaxs(0, 0);
        enums.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    // A 26.3 HUD cache that posts a layer event it builds itself, with the frame's tracker.
    private static byte[] eventPoster() {
        String pre = LegacyNeoForgeGui264.LAYER_EVENT + "$Pre";
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V17, ACC_PUBLIC | ACC_SUPER, "mod/Poster", null, "java/lang/Object", null);
        String args = G + TRACKER + LegacyNeoForgeGui264.LAYER_ARGS;
        MethodVisitor post = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "post", "(" + args + ")Ljava/lang/Object;", null, null);
        post.visitCode();
        post.visitTypeInsn(NEW, pre);
        post.visitInsn(DUP);
        for (int slot = 0; slot < 4; slot++) post.visitVarInsn(ALOAD, slot);
        post.visitMethodInsn(INVOKESPECIAL, pre, "<init>", "(" + args + ")V", false);
        post.visitInsn(ARETURN);
        post.visitMaxs(0, 0);
        post.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static final String ACCESSOR = "mod/mixins/ScreenAccessor";
    private static final String HELPER_CLASS = "mod/TabHelper";
    private static final String MANAGER_264 = "net/neoforged/neoforge/client/gui/CreativeModeTabPageManager";

    // Controlify's shape: an accessor interface on the creative screen with the page list getter and a tab invoker.
    private static byte[] pagesAccessor() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V17, ACC_PUBLIC | ACC_INTERFACE | ACC_ABSTRACT, ACCESSOR, null, "java/lang/Object", null);
        AnnotationVisitor mixin = cw.visitAnnotation("Lorg/spongepowered/asm/mixin/Mixin;", false);
        AnnotationVisitor targets = mixin.visitArray("value");
        targets.visit(null, Type.getObjectType(LegacyCreativePagesAdapter.SCREEN));
        targets.visitEnd();
        mixin.visitEnd();
        MethodVisitor pages = cw.visitMethod(ACC_PUBLIC | ACC_ABSTRACT, "getPages", "()Ljava/util/List;", null, null);
        pages.visitAnnotation("Lorg/spongepowered/asm/mixin/gen/Accessor;", true).visitEnd();
        pages.visitEnd();
        MethodVisitor select = cw.visitMethod(ACC_PUBLIC | ACC_ABSTRACT, "invokeSelectTab", "(Ljava/lang/Object;)V", null, null);
        select.visitAnnotation("Lorg/spongepowered/asm/mixin/gen/Invoker;", true).visitEnd();
        select.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    // A helper that reads the page list through the accessor, as Controlify's creative tab helper does.
    private static byte[] pageHelper() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V17, ACC_PUBLIC | ACC_SUPER, HELPER_CLASS, null, "java/lang/Object", null);
        MethodVisitor pages = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "pages", "(Ljava/lang/Object;)Ljava/util/List;", null, null);
        pages.visitCode();
        pages.visitVarInsn(ALOAD, 0);
        pages.visitTypeInsn(CHECKCAST, ACCESSOR);
        pages.visitMethodInsn(INVOKEINTERFACE, ACCESSOR, "getPages", "()Ljava/util/List;", true);
        pages.visitInsn(ARETURN);
        pages.visitMaxs(0, 0);
        pages.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    // 26.4's page manager in miniature: three pages of tabs, the current index, and setPage recording each turn.
    private static byte[] pageManager() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS | ClassWriter.COMPUTE_FRAMES);
        cw.visit(V17, ACC_PUBLIC | ACC_SUPER, MANAGER_264, null, "java/lang/Object", null);
        cw.visitField(ACC_PRIVATE | ACC_FINAL, "pages", "Ljava/util/List;", null, null).visitEnd();
        cw.visitField(ACC_PRIVATE, "currentPageIdx", "I", null, null).visitEnd();
        cw.visitField(ACC_PUBLIC | ACC_FINAL, "turns", "Ljava/util/List;", null, null).visitEnd();
        MethodVisitor init = cw.visitMethod(ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(ALOAD, 0);
        init.visitMethodInsn(INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        init.visitVarInsn(ALOAD, 0);
        // Three distinct one-tab pages.
        for (int i = 0; i < 3; i++) {
            init.visitTypeInsn(NEW, "net/minecraft/world/item/CreativeModeTab");
            init.visitInsn(DUP);
            init.visitMethodInsn(INVOKESPECIAL, "net/minecraft/world/item/CreativeModeTab", "<init>", "()V", false);
            init.visitMethodInsn(INVOKESTATIC, "java/util/List", "of", "(Ljava/lang/Object;)Ljava/util/List;", true);
        }
        init.visitMethodInsn(INVOKESTATIC, "java/util/List", "of",
                "(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;)Ljava/util/List;", true);
        init.visitFieldInsn(PUTFIELD, MANAGER_264, "pages", "Ljava/util/List;");
        init.visitVarInsn(ALOAD, 0);
        init.visitTypeInsn(NEW, "java/util/ArrayList");
        init.visitInsn(DUP);
        init.visitMethodInsn(INVOKESPECIAL, "java/util/ArrayList", "<init>", "()V", false);
        init.visitFieldInsn(PUTFIELD, MANAGER_264, "turns", "Ljava/util/List;");
        init.visitInsn(RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();
        MethodVisitor setPage = cw.visitMethod(ACC_PRIVATE, "setPage", "(IZ)V", null, null);
        setPage.visitCode();
        setPage.visitVarInsn(ALOAD, 0);
        setPage.visitVarInsn(ILOAD, 1);
        setPage.visitFieldInsn(PUTFIELD, MANAGER_264, "currentPageIdx", "I");
        for (int slot = 1; slot <= 2; slot++) {
            setPage.visitVarInsn(ALOAD, 0);
            setPage.visitFieldInsn(GETFIELD, MANAGER_264, "turns", "Ljava/util/List;");
            setPage.visitVarInsn(ILOAD, slot);
            if (slot == 1) setPage.visitMethodInsn(INVOKESTATIC, "java/lang/Integer", "valueOf", "(I)Ljava/lang/Integer;", false);
            else setPage.visitMethodInsn(INVOKESTATIC, "java/lang/Boolean", "valueOf", "(Z)Ljava/lang/Boolean;", false);
            setPage.visitMethodInsn(INVOKEINTERFACE, "java/util/List", "add", "(Ljava/lang/Object;)Z", true);
            setPage.visitInsn(POP);
        }
        setPage.visitInsn(RETURN);
        setPage.visitMaxs(0, 0);
        setPage.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    // A screen holding the manager in a field of its own name, as NeoForge's patch adds one.
    private static byte[] screenWithManager() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V17, ACC_PUBLIC | ACC_SUPER, "mod/Screen", null, "java/lang/Object", null);
        cw.visitField(ACC_PUBLIC | ACC_FINAL, "tabPages", "L" + MANAGER_264 + ";", null, null).visitEnd();
        MethodVisitor init = cw.visitMethod(ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(ALOAD, 0);
        init.visitMethodInsn(INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        init.visitVarInsn(ALOAD, 0);
        init.visitTypeInsn(NEW, MANAGER_264);
        init.visitInsn(DUP);
        init.visitMethodInsn(INVOKESPECIAL, MANAGER_264, "<init>", "()V", false);
        init.visitFieldInsn(PUTFIELD, "mod/Screen", "tabPages", "L" + MANAGER_264 + ";");
        init.visitInsn(RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static ClassNode node(byte[] bytes) {
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        return node;
    }

    private static MethodNode method(ClassNode node, String name) {
        return node.methods.stream().filter(m -> m.name.equals(name)).findFirst().orElseThrow();
    }

    /** Defines the given classes first, then asks its parent. */
    private static final class Loader extends ClassLoader {
        private final Map<String, byte[]> classes;

        Loader(Map<String, byte[]> classes) {
            this(classes, LegacyNeoForgeGui264Test.class.getClassLoader());
        }

        Loader(Map<String, byte[]> classes, ClassLoader parent) {
            super(parent);
            this.classes = classes;
        }

        @Override
        protected synchronized Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
            byte[] bytes = classes.get(name.replace('.', '/'));
            if (bytes == null) return super.loadClass(name, resolve);
            Class<?> loaded = findLoadedClass(name);
            return loaded != null ? loaded : defineClass(name, bytes, 0, bytes.length);
        }
    }
}
