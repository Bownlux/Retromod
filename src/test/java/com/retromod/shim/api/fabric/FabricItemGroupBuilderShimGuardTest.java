/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.api.fabric;

import com.retromod.shim.api.fabric.embedded.FabricItemGroupBuilderShim;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.commons.ClassRemapper;
import org.objectweb.asm.commons.SimpleRemapper;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

/** The old item group builder keeps a tab working when the mod's own callbacks fail, as vanilla does not catch them. */
@Timeout(60)
class FabricItemGroupBuilderShimGuardTest {

    private static final String SHIM = "com/retromod/shim/api/fabric/embedded/FabricItemGroupBuilderShim";
    private static final String SELF = "com/retromod/shim/api/fabric/FabricItemGroupBuilderShimGuardTest";
    // The stand-ins below take the 26.x names the shim looks up; the others keep their own names.
    private static final Map<String, String> HOST_NAMES = Map.of(
            SELF + "$CreativeTabApi", "net/fabricmc/fabric/api/creativetab/v1/FabricCreativeModeTab",
            SELF + "$Component", "net/minecraft/network/chat/Component",
            SELF + "$Generator", "net/minecraft/world/item/CreativeModeTab$DisplayItemsGenerator",
            SELF + "$Registries", "net/minecraft/core/registries/BuiltInRegistries",
            SELF + "$Registry", "net/minecraft/core/Registry",
            SELF + "$Stack", "net/minecraft/world/item/ItemStack");
    private static final List<String> OTHER_STAND_INS = List.of("$Builder", "$Tab", "$Output");

    @Test
    @DisplayName("a tab whose appendItems callback and icon throw still builds, keeps the stacks added first, and warns once each")
    void failingCallbacksKeepTheTab() throws Exception {
        StandInTestLoader loader = standIns();
        Class<?> shim = loader.load(SHIM);
        Class<?> stackType = loader.load(HOST_NAMES.get(SELF + "$Stack"));
        Object kept = stackType.getConstructor(String.class).newInstance("kept");
        Object empty = stackType.getField("EMPTY").get(null);

        Object builder = shim.getMethod("create", Object.class).invoke(null, new Id("guardtest:tools"));
        Supplier<Object> icon = () -> {
            throw new IllegalStateException("icon item missing");
        };
        Consumer<List<Object>> appendItems = stacks -> {
            stacks.add(kept);
            throw new NoSuchMethodError("removed potion helper");
        };
        shim.getMethod("icon", Supplier.class).invoke(builder, icon);
        shim.getMethod("appendItems", Consumer.class).invoke(builder, appendItems);

        Object[] tab = new Object[1];
        List<Object> filled = new ArrayList<>();
        String log = StandInTestLoader.captureErr(() -> {
            tab[0] = shim.getMethod("build").invoke(builder);
            // Vanilla fills the tab and asks for its icon again on every world join.
            for (int join = 0; join < 2; join++) {
                filled.add(tab[0].getClass().getMethod("fill").invoke(tab[0]));
                filled.add(tab[0].getClass().getMethod("icon").invoke(tab[0]));
            }
        });

        assertNotNull(tab[0], "the tab still builds");
        assertEquals(List.of(List.of(kept), empty, List.of(kept), empty), filled,
                "each fill keeps the stack added before the throw, and the icon falls back to the empty stack");
        String owner = FabricItemGroupBuilderShimGuardTest.class.getName();
        assertEquals(1, count(log, "the appendItems callback of " + owner + " for item group guardtest:tools failed"), log);
        assertEquals(1, count(log, "the icon callback of " + owner + " for item group guardtest:tools failed"), log);
        assertTrue(log.contains("java.lang.NoSuchMethodError: removed potion helper"), log);
        assertTrue(log.contains("java.lang.IllegalStateException: icon item missing"), log);
    }

    /** The shim and the stand-ins in one loader, so the shim's lookups by name find the stand-ins. */
    private static StandInTestLoader standIns() throws Exception {
        StandInTestLoader loader = new StandInTestLoader();
        loader.add(SHIM, bytes(SHIM));
        // The shim's own nested classes have to share its loader to stay its nestmates.
        for (Class<?> nested : FabricItemGroupBuilderShim.class.getNestMembers()) {
            String name = nested.getName().replace('.', '/');
            if (!name.equals(SHIM)) loader.add(name, bytes(name));
        }
        List<String> standIns = new ArrayList<>(HOST_NAMES.keySet());
        for (String suffix : OTHER_STAND_INS) standIns.add(SELF + suffix);
        for (String standIn : standIns) {
            ClassWriter writer = new ClassWriter(0);
            new ClassReader(bytes(standIn)).accept(withoutNestAttributes(new ClassRemapper(writer,
                    new SimpleRemapper(HOST_NAMES))), 0);
            loader.add(HOST_NAMES.getOrDefault(standIn, standIn), writer.toByteArray());
        }
        return loader;
    }

    // A renamed stand-in is no longer a nestmate of this test, so its nest and inner class entries go.
    private static ClassVisitor withoutNestAttributes(ClassVisitor next) {
        return new ClassVisitor(Opcodes.ASM9, next) {
            @Override public void visitNestHost(String nestHost) {}
            @Override public void visitNestMember(String nestMember) {}
            @Override public void visitInnerClass(String name, String outerName, String innerName, int access) {}
        };
    }

    private static byte[] bytes(String internalName) throws Exception {
        try (InputStream in = FabricItemGroupBuilderShimGuardTest.class.getResourceAsStream("/" + internalName + ".class")) {
            assertNotNull(in, internalName);
            return in.readAllBytes();
        }
    }

    private static int count(String text, String part) {
        return text.split(Pattern.quote(part), -1).length - 1;
    }

    /** An id that prints as namespace:path, as the host's does. */
    record Id(String text) {
        @Override public String toString() {
            return text;
        }
    }

    // --- stand-ins for Fabric API's creative tab API and the game classes it uses -----------------------------

    public static final class CreativeTabApi {
        public static Builder builder() {
            return new Builder();
        }
    }

    public static final class Builder {
        public Supplier<?> icon;
        public Generator generator;

        public Builder title(Component title) {
            return this;
        }

        public Builder icon(Supplier<?> icon) {
            this.icon = icon;
            return this;
        }

        public Builder displayItems(Generator generator) {
            this.generator = generator;
            return this;
        }

        public Tab build() {
            return new Tab(icon, generator);
        }
    }

    /** A built tab: vanilla fills it through its generator and draws the icon its supplier gives. */
    public static final class Tab extends net.minecraft.class_1761 {
        public final Supplier<?> icon;
        public final Generator generator;

        public Tab(Supplier<?> icon, Generator generator) {
            this.icon = icon;
            this.generator = generator;
        }

        public List<Object> fill() {
            Output output = new Output();
            generator.accept(null, output);
            return output.accepted;
        }

        public Object icon() {
            return icon.get();
        }
    }

    public interface Generator {
        void accept(Object parameters, Object output);
    }

    public static final class Output {
        public final List<Object> accepted = new ArrayList<>();

        public void accept(Stack stack) {
            accepted.add(stack);
        }
    }

    public static final class Component {
        public static Component translatable(String key) {
            return new Component();
        }
    }

    public static final class Registries {
        public static final Object CREATIVE_MODE_TAB = new Object();
    }

    public static final class Registry {
        public static Object register(Object registry, Object id, Object value) {
            return value;
        }
    }

    public static final class Stack {
        public static final Stack EMPTY = new Stack("empty");
        private final String name;

        public Stack(String name) {
            this.name = name;
        }

        @Override public String toString() {
            return name;
        }
    }
}
