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
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.commons.ClassRemapper;
import org.objectweb.asm.commons.SimpleRemapper;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.util.CheckClassAdapter;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.InvocationTargetException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.*;

/** Old tabs, sprite sets, enum arguments and advancement listeners get the methods 26.2 to 26.4 made abstract. */
class LegacyAddedAbstractGapsTest {

    private static final String SELF = LegacyAddedAbstractGapsTest.class.getName().replace('.', '/');
    private static final String SPRITE_SET = LegacyAddedAbstractMethods.SPRITE_SET;
    private static final String TAB = LegacyAddedAbstractMethods.TAB;
    private static final String LISTENER = LegacyAddedAbstractMethods.ADVANCEMENT_LISTENER;

    // The stand-ins below are compiled as nested types and renamed into the host names they stand for.
    private static final Map<String, String> HOST_NAMES = hostNames();

    private final RetromodTransformer transformer = RetromodTransformer.getInstance();

    @BeforeEach
    @AfterEach
    void reset() {
        transformer.clearRedirectsForTesting();
        transformer.setModSourceVersion(null);
    }

    @Test
    @DisplayName("a sprite set counts the one list its lookups read, or what its own getSprites() lists")
    void spriteSetsCountTheirSprites() throws Exception {
        Map<String, byte[]> classes = hostClasses(NewSpriteSet.class, Sprite.class);
        Function<String, ClassNode> jar = shapes(ExtendedSprites.class);
        String listSprites = SELF + "$ListSprites";
        String extended = SELF + "$ExtendedSprites";
        String delegating = SELF + "$DelegatingSprites";

        // Untranslated, an old sprite set has no size() on 26.4.
        classes.put(listSprites, renamed(ListSprites.class));
        Object old = load(childFirst(classes), listSprites).getConstructors()[0].newInstance(List.of(), List.of());
        InvocationTargetException missing = assertThrows(InvocationTargetException.class, () -> size(old));
        assertInstanceOf(AbstractMethodError.class, missing.getCause());

        classes.put(listSprites, apply(renamed(ListSprites.class), "26.1", jar));
        classes.put(extended, apply(renamed(ExtendedSprites.class), "26.1", jar));
        byte[] delegatingBytes = renamed(DelegatingSprites.class);
        assertSame(delegatingBytes, apply(delegatingBytes, "26.1", jar), "it inherits the default its interface gets");
        classes.put(delegating, delegatingBytes);
        ClassLoader loader = childFirst(classes);
        Object sprite = load(loader, HOST_NAMES.get(SELF + "$Sprite")).getConstructor().newInstance();

        Object three = load(loader, listSprites).getConstructors()[0].newInstance(List.of(sprite, sprite, sprite), List.of("a"));
        assertEquals(3, size(three), "the list first() reads, not the other list field");
        Object two = load(loader, delegating).getConstructors()[0].newInstance(List.of(sprite, sprite));
        assertEquals(2, size(two), "architectury's sprite sets count their getSprites()");

        byte[] noList = renamed(NoSprites.class);
        assertSame(noList, apply(noList, "26.1", jar), "a set with no list it reads is left alone");
        byte[] built264 = renamed(ListSprites.class);
        assertSame(built264, apply(built264, "26.4", jar), "a mod built for 26.4 wrote size() itself");
    }

    @Test
    @DisplayName("an old subclass of StringRepresentableArgument answers type() through the rebuilt singleton type")
    void enumArgumentsAnswerTheirType() {
        String argument = LegacyAddedAbstractMethods.ENUM_ARGUMENT;
        String typeDesc = "()Lnet/minecraft/commands/arguments/SerializableArgument$Type;";
        byte[] enumArgument = subclass("mod/EnumArgument", argument);
        MethodNode type = added(apply(enumArgument, "26.1", name -> null), "type");
        MethodInsnNode call = (MethodInsnNode) type.instructions.get(1);
        assertEquals(LegacyAddedAbstractMethods.ENUM_ARGUMENT_TYPES + ".type(L" + argument + ";" + typeDesc.substring(1),
                call.owner + "." + call.name + call.desc);

        byte[] child = subclass("mod/ChildArgument", "mod/EnumArgument");
        assertSame(child, apply(child, "26.1", name -> null), "a subclass of the mod's argument inherits its type()");
        assertSame(enumArgument, apply(enumArgument, "26.4", name -> null), "a mod built for 26.4 wrote type() itself");

        LegacyAddedAbstractMethods.Gap gap = gap(argument, "type");
        ClassNode host264 = new ClassNode();
        host264.name = argument;
        host264.methods.add(new MethodNode(Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, "type", typeDesc, null, null));
        assertTrue(LegacyAddedAbstractMethods.hostRequires(gap, name -> host264, "26.3"), "the abstract base class decides");
        host264.methods.clear();
        assertFalse(LegacyAddedAbstractMethods.hostRequires(gap, name -> host264, "26.4.1"), "26.3's class has no type()");
    }

    @Test
    @DisplayName("an old tab's layout is its widgets where the tab put them, and moving it moves them")
    void oldTabsLayOutTheirWidgets() throws Exception {
        Map<String, byte[]> classes = hostClasses(LayoutElementStandIn.class, LayoutStandIn.class, Widget.class, Area.class,
                NewTab.class);
        String tab = SELF + "$TwoWidgetTab";
        classes.put(tab, apply(renamed(TwoWidgetTab.class), "26.1", name -> null));
        classes.put(LegacyAddedAbstractMethods.TAB_LAYOUT, RebuiltApiClasses.read(LegacyAddedAbstractMethods.TAB_LAYOUT));
        ClassLoader loader = childFirst(classes);

        Object oldTab = load(loader, tab).getConstructor().newInstance();
        Object layout = load(loader, TAB).getMethod("getLayout").invoke(oldTab);
        Class<?> element = load(loader, HOST_NAMES.get(SELF + "$LayoutElementStandIn"));
        assertEquals(List.of(10, 5, 50, 55), bounds(element, layout), "left, top, width and height of both widgets");

        element.getMethod("setX", int.class).invoke(layout, 0);
        element.getMethod("setY", int.class).invoke(layout, 100);
        assertEquals(List.of(0, 100, 50, 55), bounds(element, layout));
        Object first = oldTab.getClass().getField("first").get(oldTab);
        assertEquals(List.of(0, 115), List.of(first.getClass().getField("x").get(first), first.getClass().getField("y").get(first)),
                "each widget moved by the same step");

        Class<?> layoutType = load(loader, HOST_NAMES.get(SELF + "$LayoutStandIn"));
        layoutType.getMethod("removeChildren").invoke(layout);
        List<Object> listed = new ArrayList<>();
        layoutType.getMethod("visitChildren", Consumer.class).invoke(layout, (Consumer<Object>) listed::add);
        assertEquals(List.of(), listed, "an emptied layout lists nothing");
    }

    @Test
    @DisplayName("an interface over Tab gets a default getLayout, which its classes inherit")
    void tabInterfacesGetTheDefault() {
        String helperCall = LegacyAddedAbstractMethods.TAB_LAYOUT + ".getLayout(L" + TAB + ";)Lnet/minecraft/client/gui/layouts/Layout;";
        MethodNode layout = added(apply(implementing("mod/TabExt", Opcodes.ACC_PUBLIC | Opcodes.ACC_INTERFACE | Opcodes.ACC_ABSTRACT,
                TAB), "26.1", name -> null), "getLayout");
        assertEquals(0, layout.access & Opcodes.ACC_ABSTRACT, "an interface gets a default method");
        MethodInsnNode call = (MethodInsnNode) layout.instructions.get(1);
        assertEquals(helperCall, call.owner + "." + call.name + call.desc);
        byte[] categoryTab = implementing("mod/CategoryTab", Opcodes.ACC_PUBLIC, "mod/TabExt");
        assertSame(categoryTab, apply(categoryTab, "26.1", name -> null));
    }

    @Test
    @DisplayName("an old advancement listener hears each added, removed and progressed node, and the whole tree when it registers")
    void advancementListenersHearEachChange() throws Exception {
        LegacyAddedAbstractMethods.register(transformer, "26.3", shapes(ListenerStandIn.class), "26.4.1");
        transformer.setModSourceVersion("26.1");
        Map<String, byte[]> classes = hostClasses(Holder.class, Progress.class, Node.class, Tree.class, ListenerStandIn.class,
                Advancements.class);
        String screen = SELF + "$OldScreen";
        byte[] translated = transformer.transformClass(renamed(OldScreen.class), screen);
        classes.put(screen, translated);
        classes.putAll(transformer.getSyntheticClasses());
        ClassLoader loader = childFirst(classes);

        Class<?> holderType = load(loader, HOST_NAMES.get(SELF + "$Holder"));
        Class<?> nodeType = load(loader, HOST_NAMES.get(SELF + "$Node"));
        Class<?> progressType = load(loader, HOST_NAMES.get(SELF + "$Progress"));
        Object advancements = load(loader, LegacyAddedAbstractMethods.CLIENT_ADVANCEMENTS).getConstructor().newInstance();
        Host host = new Host(advancements, holderType, nodeType, progressType);
        Object root = host.add("story", null);
        Object mine = host.add("mine", root);
        host.progress("mine");

        Object oldScreen = load(loader, screen).getConstructor(advancements.getClass()).newInstance(advancements);
        oldScreen.getClass().getMethod("open").invoke(oldScreen);
        assertEquals(List.of("root story", "task mine", "progress mine"), host.heard(oldScreen), "registering sends the whole tree");

        Object smelt = host.add("smelt", mine);
        host.progress("mine");
        host.updated();
        assertEquals(List.of("task smelt", "progress mine"), host.heard(oldScreen), "an update sends only what changed");
        host.updated();
        assertEquals(List.of(), host.heard(oldScreen));

        host.remove(smelt);
        host.updated();
        assertEquals(List.of("removed task smelt"), host.heard(oldScreen));

        oldScreen.getClass().getMethod("open").invoke(oldScreen);
        assertEquals(List.of("root story", "task mine", "progress mine"), host.heard(oldScreen),
                "registering again, as a resize does, sends the whole tree again");

        // A reset builds new nodes that equal the old ones; the host clears the listener and the update re-adds them.
        host.reset();
        Object newRoot = host.add("story", null);
        host.add("mine", newRoot);
        host.progress("mine");
        host.updated();
        assertEquals(List.of("cleared", "root story", "task mine", "progress mine"), host.heard(oldScreen));
    }

    @Test
    @DisplayName("an old advancement screen hears each removal when one update removes every advancement, and only the clear on a reset")
    void removingEveryAdvancementSendsEachRemoval() throws Exception {
        LegacyAddedAbstractMethods.register(transformer, "26.3", shapes(ListenerStandIn.class), "26.4.1");
        transformer.setModSourceVersion("26.1");
        Map<String, byte[]> classes = hostClasses(Holder.class, Progress.class, Node.class, Tree.class, ListenerStandIn.class,
                Advancements.class);
        String screen = SELF + "$OldScreen";
        classes.put(screen, transformer.transformClass(renamed(OldScreen.class), screen));
        classes.putAll(transformer.getSyntheticClasses());
        ClassLoader loader = childFirst(classes);
        Object advancements = load(loader, LegacyAddedAbstractMethods.CLIENT_ADVANCEMENTS).getConstructor().newInstance();
        Host host = new Host(advancements, load(loader, HOST_NAMES.get(SELF + "$Holder")), load(loader, HOST_NAMES.get(SELF + "$Node")),
                load(loader, HOST_NAMES.get(SELF + "$Progress")));
        Object root = host.add("story", null);
        Object mine = host.add("mine", root);
        host.progress("mine");
        Object oldScreen = load(loader, screen).getConstructor(advancements.getClass()).newInstance(advancements);
        oldScreen.getClass().getMethod("open").invoke(oldScreen);
        host.heard(oldScreen);

        // Without a reset the host keeps each removed advancement's progress, which shows nothing was reset.
        host.remove(mine);
        host.remove(root);
        host.updated();
        assertEquals(List.of("removed task mine", "removed root story"), host.heard(oldScreen), "26.1 removed children first");

        host.add("story", null);
        host.updated();
        assertEquals(List.of("root story"), host.heard(oldScreen));
        // A reset to an empty tree empties the progress too; 26.1 sent only the clear.
        host.reset();
        host.updated();
        assertEquals(List.of("cleared"), host.heard(oldScreen));
    }

    @Test
    @DisplayName("a mod built for 26.3 keeps its own setListener call, which only older listeners need rewritten")
    void setListenerIsRewrittenOnlyForModsBefore263() {
        LegacyAddedAbstractMethods.register(transformer, "26.3", shapes(ListenerStandIn.class), "26.4.1");
        String screen = SELF + "$OldScreen";
        String setListener = LegacyAddedAbstractMethods.CLIENT_ADVANCEMENTS + ".setListener";

        transformer.setModSourceVersion("26.3");
        assertEquals(List.of(setListener), calls(transformer.transformClass(renamed(OldScreen.class), screen), "open"));
        transformer.setModSourceVersion("26.1");
        assertEquals(List.of(LegacyAddedAbstractMethods.ADVANCEMENT_UPDATES + ".setListener"),
                calls(transformer.transformClass(renamed(OldScreen.class), screen), "open"));
    }

    @Test
    @DisplayName("a listener missing one of 26.1's callbacks is left alone")
    void incompleteListenersAreLeftAlone() {
        byte[] partial = implementing("mod/PartialListener", Opcodes.ACC_PUBLIC, LISTENER);
        assertSame(partial, apply(partial, "26.1", name -> null));
    }

    // ---- Stand-ins compiled here and renamed into host names ----

    public static final class Sprite {
    }

    /** SpriteSet as a mod built for 26.1 saw it. */
    public interface OldSpriteSet {
        Sprite first();
    }

    /** SpriteSet from 26.4, which added size(). */
    public interface NewSpriteSet {
        Sprite first();

        int size();
    }

    /** A sprite set that keeps its sprites in a list, as Supplementaries' does, beside another list. */
    public record ListSprites(List<Sprite> sprites, List<String> names) implements OldSpriteSet {
        @Override
        public Sprite first() {
            return sprites.get(0);
        }
    }

    /** architectury's sprite set interface, which lists its sprites. */
    public interface ExtendedSprites extends OldSpriteSet {
        List<Sprite> getSprites();
    }

    public record DelegatingSprites(List<Sprite> list) implements ExtendedSprites {
        @Override
        public List<Sprite> getSprites() {
            return list;
        }

        @Override
        public Sprite first() {
            return list.get(0);
        }
    }

    public static final class NoSprites implements OldSpriteSet {
        @Override
        public Sprite first() {
            return null;
        }
    }

    public interface LayoutElementStandIn {
        void setX(int x);

        void setY(int y);

        int getX();

        int getY();

        int getWidth();

        int getHeight();

        void visitWidgets(Consumer<Widget> visitor);
    }

    public interface LayoutStandIn extends LayoutElementStandIn {
        void visitChildren(Consumer<LayoutElementStandIn> visitor);

        void removeChildren();
    }

    public static class Widget implements LayoutElementStandIn {
        public int x;
        public int y;
        private final int width;
        private final int height;

        public Widget(int x, int y, int width, int height) {
            this.x = x;
            this.y = y;
            this.width = width;
            this.height = height;
        }

        @Override
        public void setX(int x) {
            this.x = x;
        }

        @Override
        public void setY(int y) {
            this.y = y;
        }

        @Override
        public int getX() {
            return x;
        }

        @Override
        public int getY() {
            return y;
        }

        @Override
        public int getWidth() {
            return width;
        }

        @Override
        public int getHeight() {
            return height;
        }

        @Override
        public void visitWidgets(Consumer<Widget> visitor) {
            visitor.accept(this);
        }
    }

    public record Area(int left, int top, int width, int height) {
    }

    /** Tab as a mod built for 26.1 saw it. */
    public interface OldTab {
        void visitChildren(Consumer<Widget> visitor);

        void doLayout(Area area);
    }

    /** Tab from 26.2, which added getLayout(). */
    public interface NewTab {
        void visitChildren(Consumer<Widget> visitor);

        void doLayout(Area area);

        LayoutStandIn getLayout();
    }

    /** An old tab with one widget at 10, 20 sized 30 by 40 and one at 50, 5 sized 10 by 10. */
    public static final class TwoWidgetTab implements OldTab {
        public final Widget first = new Widget(10, 20, 30, 40);
        public final Widget second = new Widget(50, 5, 10, 10);

        @Override
        public void visitChildren(Consumer<Widget> visitor) {
            visitor.accept(first);
            visitor.accept(second);
        }

        @Override
        public void doLayout(Area area) {
        }
    }

    /** An advancement's id, equal by id as the host's record is. */
    public static final class Holder {
        private final String id;

        public Holder(String id) {
            this.id = id;
        }

        @Override
        public boolean equals(Object other) {
            return other instanceof Holder holder && holder.id.equals(id);
        }

        @Override
        public int hashCode() {
            return id.hashCode();
        }

        @Override
        public String toString() {
            return id;
        }
    }

    public static final class Progress {
    }

    /** A tree node, equal by its advancement as the host's is. */
    public static final class Node {
        private final Holder holder;
        private final Node parent;
        private final List<Node> children = new ArrayList<>();

        public Node(Holder holder, Node parent) {
            this.holder = holder;
            this.parent = parent;
            if (parent != null) parent.children.add(this);
        }

        public Holder holder() {
            return holder;
        }

        public Node parent() {
            return parent;
        }

        public Iterable<Node> children() {
            return children;
        }

        @Override
        public boolean equals(Object other) {
            return other instanceof Node node && node.holder.equals(holder);
        }

        @Override
        public int hashCode() {
            return holder.hashCode();
        }
    }

    public static final class Tree {
        public final Map<Holder, Node> nodes = new LinkedHashMap<>();

        public Iterable<Node> roots() {
            return nodes.values().stream().filter(node -> node.parent() == null).toList();
        }

        public java.util.Collection<Node> nodes() {
            return nodes.values();
        }

        public Node get(Holder holder) {
            return nodes.get(holder);
        }
    }

    /** ClientAdvancements.Listener from 26.3. */
    public interface ListenerStandIn {
        void onAdvancementsUpdated();

        void onAdvancementsCleared();

        void onSelectedTabChanged(Holder tab);
    }

    /** ClientAdvancements.Listener as a mod built for 26.1 implemented it, without the update call. */
    public interface OldListener {
        void onAdvancementsCleared();

        void onSelectedTabChanged(Holder tab);
    }

    /** ClientAdvancements from 26.3: setListener sends one update, and so does each packet. */
    public static class Advancements {
        public final Tree tree = new Tree();
        public final Map<Holder, Progress> progress = new HashMap<>();
        public OldListener listener;

        public Tree tree() {
            return tree;
        }

        public Map<Holder, Progress> progress() {
            return progress;
        }

        public void setListener(OldListener listener) {
            this.listener = listener;
            if (listener != null) ((ListenerStandIn) listener).onAdvancementsUpdated();
        }

        public void updated() {
            if (listener != null) ((ListenerStandIn) listener).onAdvancementsUpdated();
        }

        public void reset() {
            tree.nodes.clear();
            progress.clear();
            if (listener != null) listener.onAdvancementsCleared();
        }
    }

    /** An advancement screen built for 26.1 that writes down each callback it gets. */
    public static final class OldScreen implements OldListener {
        public final List<String> heard = new ArrayList<>();
        private final Advancements advancements;

        public OldScreen(Advancements advancements) {
            this.advancements = advancements;
        }

        public void open() {
            advancements.setListener(this);
        }

        public void onAddAdvancementRoot(Node root) {
            heard.add("root " + root.holder());
        }

        public void onRemoveAdvancementRoot(Node root) {
            heard.add("removed root " + root.holder());
        }

        public void onAddAdvancementTask(Node task) {
            heard.add("task " + task.holder());
        }

        public void onRemoveAdvancementTask(Node task) {
            heard.add("removed task " + task.holder());
        }

        public void onUpdateAdvancementProgress(Node node, Progress progress) {
            heard.add("progress " + node.holder());
        }

        @Override
        public void onAdvancementsCleared() {
            heard.add("cleared");
        }

        @Override
        public void onSelectedTabChanged(Holder tab) {
        }
    }

    /** Drives the renamed ClientAdvancements stand-in as the host's packets would. */
    private record Host(Object advancements, Class<?> holderType, Class<?> nodeType, Class<?> progressType) {
        Object add(String id, Object parent) throws Exception {
            Object holder = holderType.getConstructor(String.class).newInstance(id);
            Object node = nodeType.getConstructor(holderType, nodeType).newInstance(holder, parent);
            nodes().put(holder, node);
            return node;
        }

        void remove(Object node) throws Exception {
            nodes().remove(nodeType.getMethod("holder").invoke(node));
        }

        // The host stores each update's progress as a new object.
        @SuppressWarnings("unchecked")
        void progress(String id) throws Exception {
            Map<Object, Object> progress = (Map<Object, Object>) advancements.getClass().getField("progress").get(advancements);
            progress.put(holderType.getConstructor(String.class).newInstance(id), progressType.getConstructor().newInstance());
        }

        void updated() throws Exception {
            advancements.getClass().getMethod("updated").invoke(advancements);
        }

        void reset() throws Exception {
            advancements.getClass().getMethod("reset").invoke(advancements);
        }

        @SuppressWarnings("unchecked")
        List<String> heard(Object screen) throws Exception {
            List<String> heard = (List<String>) screen.getClass().getField("heard").get(screen);
            List<String> copy = List.copyOf(heard);
            heard.clear();
            return copy;
        }

        @SuppressWarnings("unchecked")
        private Map<Object, Object> nodes() throws Exception {
            Object tree = advancements.getClass().getField("tree").get(advancements);
            return (Map<Object, Object>) tree.getClass().getField("nodes").get(tree);
        }
    }

    // ---- Helpers ----

    private static Map<String, String> hostNames() {
        Map<String, String> names = new HashMap<>();
        names.put(SELF + "$Sprite", "net/minecraft/client/renderer/texture/TextureAtlasSprite");
        names.put(SELF + "$OldSpriteSet", SPRITE_SET);
        names.put(SELF + "$NewSpriteSet", SPRITE_SET);
        names.put(SELF + "$LayoutElementStandIn", "net/minecraft/client/gui/layouts/LayoutElement");
        names.put(SELF + "$LayoutStandIn", "net/minecraft/client/gui/layouts/Layout");
        names.put(SELF + "$Widget", "net/minecraft/client/gui/components/AbstractWidget");
        names.put(SELF + "$Area", "net/minecraft/client/gui/navigation/ScreenRectangle");
        names.put(SELF + "$OldTab", TAB);
        names.put(SELF + "$NewTab", TAB);
        names.put(SELF + "$Holder", "net/minecraft/advancements/AdvancementHolder");
        names.put(SELF + "$Progress", "net/minecraft/advancements/AdvancementProgress");
        names.put(SELF + "$Node", "net/minecraft/advancements/AdvancementNode");
        names.put(SELF + "$Tree", "net/minecraft/advancements/AdvancementTree");
        names.put(SELF + "$ListenerStandIn", LISTENER);
        names.put(SELF + "$OldListener", LISTENER);
        names.put(SELF + "$Advancements", LegacyAddedAbstractMethods.CLIENT_ADVANCEMENTS);
        return Map.copyOf(names);
    }

    private static int size(Object spriteSet) throws Exception {
        Class<?> set = Class.forName(SPRITE_SET.replace('/', '.'), false, spriteSet.getClass().getClassLoader());
        return (int) set.getMethod("size").invoke(spriteSet);
    }

    private static List<Object> bounds(Class<?> element, Object layout) throws Exception {
        List<Object> bounds = new ArrayList<>();
        for (String getter : List.of("getX", "getY", "getWidth", "getHeight")) bounds.add(element.getMethod(getter).invoke(layout));
        return bounds;
    }

    /** The owner and name of each method the class's method calls, in order. */
    private static List<String> calls(byte[] bytes, String name) {
        List<String> calls = new ArrayList<>();
        for (org.objectweb.asm.tree.AbstractInsnNode insn : added(bytes, name).instructions) {
            if (insn instanceof MethodInsnNode call) calls.add(call.owner + "." + call.name);
        }
        return calls;
    }

    private static LegacyAddedAbstractMethods.Gap gap(String owner, String name) {
        return LegacyAddedAbstractMethods.GAPS.stream().filter(g -> g.owner().equals(owner) && g.name().equals(name))
                .findFirst().orElseThrow();
    }

    private static byte[] apply(byte[] bytes, String modVersion, Function<String, ClassNode> classes) {
        return LegacyAddedAbstractMethods.apply(bytes, flag -> true, modVersion, classes);
    }

    /** The one method the adapter added, after checking the class still reads as valid. */
    private static MethodNode added(byte[] bytes, String name) {
        new ClassReader(bytes).accept(new CheckClassAdapter(new ClassWriter(0), false), 0);
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        return node.methods.stream().filter(m -> m.name.equals(name)).findFirst()
                .orElseThrow(() -> new AssertionError(name + " was not added"));
    }

    private static byte[] implementing(String name, int access, String... interfaces) {
        ClassWriter cw = new ClassWriter(0);
        cw.visit(Opcodes.V21, access, name, null, "java/lang/Object", interfaces);
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static byte[] subclass(String name, String superName) {
        ClassWriter cw = new ClassWriter(0);
        cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, name, null, superName, null);
        cw.visitEnd();
        return cw.toByteArray();
    }

    /** The shapes of the given stand-ins, as the adapter reads them from the jar or the host, under their renamed names. */
    private static Function<String, ClassNode> shapes(Class<?>... standIns) {
        Map<String, ClassNode> shapes = new HashMap<>();
        for (Class<?> standIn : standIns) {
            ClassNode node = new ClassNode();
            new ClassReader(renamed(standIn)).accept(node, ClassReader.SKIP_CODE);
            shapes.put(node.name, node);
        }
        return shapes::get;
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
        try (InputStream in = LegacyAddedAbstractGapsTest.class.getClassLoader().getResourceAsStream(resource)) {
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
        return new ClassLoader(LegacyAddedAbstractGapsTest.class.getClassLoader()) {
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
}
