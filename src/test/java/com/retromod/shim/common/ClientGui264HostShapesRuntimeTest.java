/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/** The rebuilt merchant and option value set helpers run against 26.4-shaped stand-ins of the game classes they reach. */
class ClientGui264HostShapesRuntimeTest {

    private static final String LOG = "com/retromod/shim/common/embedded/LegacyLog";

    // 26.4's layouts: a scroll area shows one scrolling widget and keeps the laid out trade buttons inside it.
    private static final Map<String, String> MERCHANT = Map.of(
            "net/minecraft/client/gui/layouts/LayoutElement.java", """
                    package net.minecraft.client.gui.layouts;
                    public interface LayoutElement {
                        void visitWidgets(java.util.function.Consumer<net.minecraft.client.gui.components.AbstractWidget> visitor);
                    }""",
            "net/minecraft/client/gui/layouts/Layout.java", """
                    package net.minecraft.client.gui.layouts;
                    public interface Layout extends LayoutElement {
                        void visitChildren(java.util.function.Consumer<LayoutElement> visitor);
                        default void visitWidgets(java.util.function.Consumer<net.minecraft.client.gui.components.AbstractWidget> visitor) {
                            visitChildren(child -> child.visitWidgets(visitor));
                        }
                    }""",
            "net/minecraft/client/gui/layouts/LinearLayout.java", """
                    package net.minecraft.client.gui.layouts;
                    public class LinearLayout implements Layout {
                        private final java.util.List<LayoutElement> children = new java.util.ArrayList<>();
                        public void addChild(LayoutElement child) { children.add(child); }
                        public void visitChildren(java.util.function.Consumer<LayoutElement> visitor) { children.forEach(visitor); }
                    }""",
            "net/minecraft/client/gui/components/AbstractWidget.java", """
                    package net.minecraft.client.gui.components;
                    public abstract class AbstractWidget implements net.minecraft.client.gui.layouts.LayoutElement {
                        public void visitWidgets(java.util.function.Consumer<AbstractWidget> visitor) { visitor.accept(this); }
                    }""",
            "net/minecraft/client/gui/components/ScrollableLayout.java", """
                    package net.minecraft.client.gui.components;
                    import net.minecraft.client.gui.layouts.Layout;
                    import net.minecraft.client.gui.layouts.LayoutElement;
                    public class ScrollableLayout implements Layout {
                        private final Layout content;
                        private final Container container = new Container();
                        private double scroll;
                        public ScrollableLayout(Layout content) { this.content = content; }
                        public void visitChildren(java.util.function.Consumer<LayoutElement> visitor) { visitor.accept(container); }
                        public double getScrollAmount() { return scroll; }
                        public void setScrollAmount(double amount) { scroll = amount; }
                        static class Container extends AbstractWidget {}
                    }""",
            "net/minecraft/client/gui/GuiGraphicsExtractor.java", """
                    package net.minecraft.client.gui;
                    public class GuiGraphicsExtractor {}""",
            "net/minecraft/client/gui/screens/inventory/MerchantScreen.java", """
                    package net.minecraft.client.gui.screens.inventory;
                    import net.minecraft.client.gui.components.AbstractWidget;
                    import net.minecraft.client.gui.components.ScrollableLayout;
                    import net.minecraft.client.gui.layouts.LinearLayout;
                    public class MerchantScreen {
                        private final ScrollableLayout tradeArea;
                        public MerchantScreen(int offers) {
                            LinearLayout content = new LinearLayout();
                            for (int i = 0; i < offers; i++) content.addChild(new TradeOfferButton(i));
                            tradeArea = new ScrollableLayout(content);
                        }
                        public class TradeOfferButton extends AbstractWidget {
                            private final int offer;
                            TradeOfferButton(int offer) { this.offer = offer; }
                            @Override public String toString() { return "offer " + offer; }
                        }
                    }""");

    // 26.4's option classes: a cycle button stores a value with option.set, and an old set keeps its own 26.3 setter.
    private static final Map<String, String> OPTIONS = Map.ofEntries(
            Map.entry("net/minecraft/network/chat/Component.java", """
                    package net.minecraft.network.chat;
                    public final class Component {
                        private final String text;
                        public Component(String text) { this.text = text; }
                        @Override public String toString() { return text; }
                    }"""),
            Map.entry("net/minecraft/client/Options.java", """
                    package net.minecraft.client;
                    public class Options {
                        public int saves;
                        public void save() { saves++; }
                    }"""),
            Map.entry("net/minecraft/client/gui/components/AbstractWidget.java", """
                    package net.minecraft.client.gui.components;
                    public abstract class AbstractWidget {}"""),
            Map.entry("net/minecraft/client/gui/components/AbstractCycleButton.java", """
                    package net.minecraft.client.gui.components;
                    import net.minecraft.client.OptionInstance;
                    public abstract class AbstractCycleButton<V> extends AbstractWidget {
                        @SuppressWarnings("unchecked")
                        public abstract static class Builder<V, B extends Builder<V, B>> {
                            protected ValueListSupplier<V> values;
                            public B withValues(ValueListSupplier<V> values) { this.values = values; return (B) this; }
                            public B withTooltip(OptionInstance.TooltipSupplier<V> tooltip) { return (B) this; }
                        }
                        public interface ValueListSupplier<V> { java.util.List<V> getDefaultList(); }
                        public interface OnValueChange<V> { void onValueChange(AbstractCycleButton<V> button, V value); }
                    }"""),
            Map.entry("net/minecraft/client/gui/components/CycleButton.java", """
                    package net.minecraft.client.gui.components;
                    import java.util.List;
                    import java.util.function.Function;
                    import java.util.function.Supplier;
                    import net.minecraft.network.chat.Component;
                    public class CycleButton<T> extends AbstractCycleButton<T> {
                        public final Component name;
                        private final List<T> values;
                        private final OnValueChange<T> onChange;
                        private int index;
                        CycleButton(Component name, List<T> values, T initial, OnValueChange<T> onChange) {
                            this.name = name;
                            this.values = values;
                            this.index = values.indexOf(initial);
                            this.onChange = onChange;
                        }
                        public static <T> Builder<T> builder(Function<T, Component> label, Supplier<T> initial) { return new Builder<>(initial); }
                        // A click moves to the next value and reports it, as the real button does.
                        public void click() {
                            index = (index + 1) % values.size();
                            onChange.onValueChange(this, values.get(index));
                        }
                        public static class Builder<T> extends AbstractCycleButton.Builder<T, Builder<T>> {
                            private final Supplier<T> initial;
                            Builder(Supplier<T> initial) { this.initial = initial; }
                            public CycleButton<T> create(int x, int y, int width, int height, Component name, OnValueChange<T> onChange) {
                                return new CycleButton<>(name, values.getDefaultList(), initial.get(), onChange);
                            }
                        }
                    }"""),
            Map.entry("net/minecraft/client/OptionInstance.java", """
                    package net.minecraft.client;
                    import java.util.function.Function;
                    import net.minecraft.client.gui.components.AbstractCycleButton;
                    import net.minecraft.client.gui.components.AbstractWidget;
                    import net.minecraft.client.gui.components.CycleButton;
                    import net.minecraft.network.chat.Component;
                    public final class OptionInstance<T> {
                        private final Function<T, Component> toString;
                        private final Component caption;
                        private T value;
                        public OptionInstance(Component caption, Function<T, Component> toString, T value) {
                            this.caption = caption;
                            this.toString = toString;
                            this.value = value;
                        }
                        public T get() { return value; }
                        public void set(T value) { this.value = value; }
                        public interface TooltipSupplier<T> {}
                        public interface ValueUpdateListener<T> { void valueChanged(T value); }
                        public interface ValueSet<T> { ButtonFactory<T> buttonFactory(); }
                        public interface SliderableValueSet<T> extends ValueSet<T> { boolean applyValueImmediately(); }
                        public interface CycleableValueSet<T> extends ValueSet<T> { AbstractCycleButton.ValueListSupplier<T> valueListSupplier(); }
                        public interface ButtonFactory<T> {
                            AbstractWidget createButton(OptionInstance<T> option, TooltipSupplier<T> tooltip, Options options, int x, int y,
                                    int width, ValueUpdateListener<? super T> listener);
                            static <T> ButtonFactory<T> slider(SliderableValueSet<T> values, boolean now) { throw new UnsupportedOperationException(); }
                            static <T> ButtonFactory<T> textCycleButton(CycleableValueSet<T> values) {
                                return (option, tooltip, options, x, y, width, listener) -> CycleButton.builder(option.toString, option::get)
                                        .withValues(values.valueListSupplier())
                                        .create(x, y, width, 20, new Component("26.4 button"), (button, value) -> {
                                            option.set(value);
                                            options.save();
                                            listener.valueChanged(value);
                                        });
                            }
                        }
                    }"""),
            Map.entry("mod/OwnSetter.java", """
                    package mod;
                    import com.retromod.legacyapi.minecraft.client.LegacyOptionValueSetter;
                    import com.retromod.legacyapi.minecraft.client.LegacyOptionValueSets;
                    import java.util.ArrayList;
                    import java.util.List;
                    import net.minecraft.client.OptionInstance;
                    import net.minecraft.client.gui.components.AbstractCycleButton;
                    public final class OwnSetter implements OptionInstance.CycleableValueSet<String> {
                        public final List<String> stored = new ArrayList<>();
                        public AbstractCycleButton.ValueListSupplier<String> valueListSupplier() { return () -> List.of("a", "b", "c"); }
                        // 26.3's own setter as the transform leaves it, returning Retromod's rebuilt setter type.
                        public LegacyOptionValueSetter<String> valueSetter() {
                            return (option, value) -> {
                                stored.add(value);
                                option.set(value.toUpperCase());
                            };
                        }
                        public OptionInstance.ButtonFactory<String> buttonFactory() { return LegacyOptionValueSets.buttonFactory(this); }
                    }"""),
            Map.entry("mod/NoSetter.java", """
                    package mod;
                    import com.retromod.legacyapi.minecraft.client.LegacyOptionValueSets;
                    import java.util.List;
                    import net.minecraft.client.OptionInstance;
                    import net.minecraft.client.gui.components.AbstractCycleButton;
                    public final class NoSetter implements OptionInstance.CycleableValueSet<String> {
                        public AbstractCycleButton.ValueListSupplier<String> valueListSupplier() { return () -> List.of("a", "b", "c"); }
                        public OptionInstance.ButtonFactory<String> buttonFactory() { return LegacyOptionValueSets.buttonFactory(this); }
                    }"""),
            Map.entry("mod/OptionsScreen.java", """
                    package mod;
                    import java.util.ArrayList;
                    import java.util.List;
                    import net.minecraft.client.OptionInstance;
                    import net.minecraft.client.Options;
                    import net.minecraft.client.gui.components.CycleButton;
                    import net.minecraft.network.chat.Component;
                    public final class OptionsScreen {
                        // Builds the set's button the way 26.4's options screen does, clicks it once, and reports what each side saw.
                        @SuppressWarnings("unchecked")
                        public static String clickOnce(OptionInstance.CycleableValueSet<String> set) {
                            OptionInstance<String> option = new OptionInstance<>(new Component("Mode"), Component::new, "a");
                            Options options = new Options();
                            List<String> heard = new ArrayList<>();
                            CycleButton<String> button = (CycleButton<String>) set.buttonFactory()
                                    .createButton(option, new OptionInstance.TooltipSupplier<>() {}, options, 0, 0, 150, heard::add);
                            button.click();
                            return button.name + ", value " + option.get() + ", saves " + options.saves + ", heard " + heard;
                        }
                    }"""));

    @Test
    void tradeOfferButtonsReachTheButtonsInsideTheScrollArea(@TempDir Path dir) throws Exception {
        try (URLClassLoader loader = load(dir, MERCHANT, LegacyClientGui264.MERCHANTS, LOG)) {
            Class<?> merchants = loader.loadClass(LegacyClientGui264.MERCHANTS.replace('/', '.'));
            Class<?> screenType = loader.loadClass("net.minecraft.client.gui.screens.inventory.MerchantScreen");
            Object screen = screenType.getConstructor(int.class).newInstance(4);
            Method buttons = merchants.getMethod("tradeOfferButtons", screenType);

            assertEquals("[offer 0, offer 1, offer 2, offer 3]", List.of((Object[]) buttons.invoke(null, screen)).toString(),
                    "every trade button, in offer order, though visiting the scroll area reaches only its scrolling widget");
            merchants.getMethod("setScrollOff", screenType, int.class).invoke(null, screen, 2);
            assertEquals("[offer 2, offer 3]", List.of((Object[]) buttons.invoke(null, screen)).toString(),
                    "the array starts at the first trade in view, so index + scrollOff is still the offer");
        }
    }

    @Test
    void aCycleSetWithItsOwnSetterStoresThroughIt(@TempDir Path dir) throws Exception {
        try (URLClassLoader loader = load(dir, OPTIONS, LegacyClientGui264.VALUE_SETS, LegacyClientGui264.VALUE_SETTER)) {
            Object set = loader.loadClass("mod.OwnSetter").getConstructor().newInstance();

            assertEquals("Mode, value B, saves 1, heard [b]", clickOnce(loader, set),
                    "26.3's change handling: the set's setter stores the value, then the options save and the listener hears it");
            assertEquals("[b]", String.valueOf(set.getClass().getField("stored").get(set)));
        }
    }

    @Test
    void aCycleSetWithoutItsOwnSetterGets264sButton(@TempDir Path dir) throws Exception {
        try (URLClassLoader loader = load(dir, OPTIONS, LegacyClientGui264.VALUE_SETS, LegacyClientGui264.VALUE_SETTER)) {
            Object set = loader.loadClass("mod.NoSetter").getConstructor().newInstance();

            assertEquals("26.4 button, value b, saves 1, heard [b]", clickOnce(loader, set),
                    "a set that keeps 26.3's default setter gets the host's own cycle button");
        }
    }

    private static String clickOnce(URLClassLoader loader, Object set) throws Exception {
        Class<?> cycle = loader.loadClass("net.minecraft.client.OptionInstance$CycleableValueSet");
        return String.valueOf(loader.loadClass("mod.OptionsScreen").getMethod("clickOnce", cycle).invoke(null, set));
    }

    // Compiles the stand-ins against copies of the rebuilt classes and loads both in one loader, as a translated mod holds them.
    private static URLClassLoader load(Path dir, Map<String, String> sources, String... retromodClasses) throws Exception {
        Path src = dir.resolve("src");
        Path out = dir.resolve("out");
        for (String name : retromodClasses) {
            try (InputStream in = ClientGui264HostShapesRuntimeTest.class.getClassLoader().getResourceAsStream(name + ".class")) {
                assertNotNull(in, name + " is on the test classpath");
                Path copy = out.resolve(name + ".class");
                Files.createDirectories(copy.getParent());
                Files.write(copy, in.readAllBytes());
            }
        }
        List<String> args = new ArrayList<>(List.of("-d", out.toString(), "-cp", out.toString()));
        for (Map.Entry<String, String> source : sources.entrySet()) {
            Path file = src.resolve(source.getKey());
            Files.createDirectories(file.getParent());
            Files.writeString(file, source.getValue());
            args.add(file.toString());
        }
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        assertNotNull(compiler, "a JDK compiler");
        assertEquals(0, compiler.run(null, null, null, args.toArray(new String[0])), "stand-ins compile");
        return new URLClassLoader(new URL[] {out.toUri().toURL()}, ClassLoader.getPlatformClassLoader());
    }
}
