/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.loaderapi.fabric.v26;

import com.retromod.shim.common.RebuiltApiClasses;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.commons.ClassRemapper;
import org.objectweb.asm.commons.Remapper;

import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

/** Every mod's copy of the rebuilt pick events shares the old callbacks, and only one copy listens to the host. */
class LegacyPickEventsTest {

    // The compiled host stubs; the few classes the events run through are replaced by working stand-ins.
    private static final Path STUBS = Path.of("target", "legacyapi-classes");
    private static final String PICK = RebuiltApiClasses.ROOT + "fabric/pick/";
    private static final String FIRST = "com/retromod/embedded/first/";
    private static final String SECOND = "com/retromod/embedded/second/";
    private static final String SHARED_KEYS = "retromod.shared.fabric.pick.";
    private static final String GATHER = "LegacyClientPickBlockGatherCallback";
    private static final String APPLY = "LegacyClientPickBlockApplyCallback";
    private static final String OLD_PICK = "LegacyClientPickBlockCallback";

    @TempDir
    Path work;

    @BeforeEach
    @AfterEach
    void forgetSharedState() {
        // The copies meet in system properties, which outlive each test's class loader.
        System.getProperties().keySet().removeIf(key -> key.toString().startsWith(SHARED_KEYS));
    }

    @Test
    @DisplayName("A gather callback one mod registers answers another mod's old invoker, as Jade calls it")
    void gatherCallbacksReachEveryCopy() throws Exception {
        Game game = game();
        Object stack = game.stack(3);
        game.register(FIRST, GATHER, args -> stack);
        game.register(SECOND, GATHER, args -> null);
        assertSame(stack, game.invoke(SECOND, GATHER, null, null), "the second mod's invoker reaches the first mod's callback");
        assertSame(stack, game.invoke(FIRST, GATHER, null, null), "and the first mod's own invoker still does");
    }

    @Test
    @DisplayName("Apply callbacks from two mods run in turn, each on the stack the one before returned")
    void applyCallbacksChainAcrossCopies() throws Exception {
        Game game = game();
        game.register(FIRST, APPLY, args -> game.stack(game.count(args[2]) * 10));
        game.register(SECOND, APPLY, args -> game.stack(game.count(args[2]) + 1));
        assertEquals(11, game.count(game.invoke(SECOND, APPLY, null, null, game.stack(1))));
        assertEquals(11, game.count(game.invoke(FIRST, APPLY, null, null, game.stack(1))));
    }

    @Test
    @DisplayName("A 1.16 callback in one mod changes the stack another mod's container holds, or cancels the pick for all")
    void oldPickCallbacksShareTheContainer() throws Exception {
        Game game = game();
        game.register(FIRST, OLD_PICK, args -> {
            game.setStack(args[2], game.stack(7));
            return true;
        });
        Object container = game.container(SECOND, game.stack(1));
        assertEquals(true, game.invoke(SECOND, OLD_PICK, null, null, container));
        assertEquals(7, game.count(game.containerStack(container)), "the first mod's change reaches the second mod's container");

        game.register(SECOND, OLD_PICK, args -> false);
        assertEquals(false, game.invoke(FIRST, OLD_PICK, null, null, game.container(FIRST, game.stack(1))),
                "the second mod's refusal cancels the first mod's pick");
    }

    @Test
    @DisplayName("Only the first copy to start listens to the host's pick events")
    void oneHostListenerPerProcess() throws Exception {
        Game game = game();
        game.register(FIRST, GATHER, args -> null);
        game.register(SECOND, APPLY, args -> args[2]);
        assertEquals(1, game.hostListeners("BLOCK"), "one block pick listener for both mods");
        assertEquals(1, game.hostListeners("ENTITY"), "one entity pick listener for both mods");
    }

    @Test
    @DisplayName("An apply callback that edits the stack in place keeps its change, and no change leaves the pick to the host")
    void inPlaceEditsCount() throws Exception {
        Game game = game();
        game.register(SECOND, APPLY, args -> args[2]);
        assertNull(game.pick(FIRST, game.stack(1)), "callbacks that change nothing leave the pick to the host");

        game.register(FIRST, APPLY, args -> {
            game.setCount(args[2], 5);
            return args[2];
        });
        Object picked = game.pick(FIRST, game.stack(1));
        assertNotNull(picked, "a change made in place is a change");
        assertEquals(5, game.count(picked));
    }

    // ---- One game with two mods' copies of the rebuilt classes ----

    private Game game() throws Exception {
        Map<String, byte[]> classes = new HashMap<>(compileStandIns());
        // Two jars' copies, relocated under their own packages as the embedder does.
        Set<String> rebuilt = new LinkedHashSet<>(RebuiltApiClasses.tree(PICK + "LegacyPickEvents"));
        rebuilt.addAll(RebuiltApiClasses.tree(PICK + "LegacyEntityPickInteractionAware"));
        for (String copy : List.of(FIRST, SECOND)) {
            for (String name : rebuilt) classes.put(copy + name, relocate(rebuiltBytes(name), copy));
        }
        return new Game(loader(classes));
    }

    /** A loader over {@code classes}, then the compiled stubs, with only the platform loader above it. */
    private static ClassLoader loader(Map<String, byte[]> classes) {
        return new ClassLoader(ClassLoader.getPlatformClassLoader()) {
            @Override
            protected Class<?> findClass(String name) throws ClassNotFoundException {
                String internal = name.replace('.', '/');
                byte[] bytes = classes.get(internal);
                Path stub = STUBS.resolve(internal + ".class");
                try {
                    if (bytes == null && !internal.startsWith(RebuiltApiClasses.ROOT) && Files.isRegularFile(stub)) {
                        bytes = Files.readAllBytes(stub);
                    }
                } catch (IOException e) {
                    throw new ClassNotFoundException(name, e);
                }
                if (bytes == null) throw new ClassNotFoundException(name);
                return defineClass(name, bytes, 0, bytes.length);
            }
        };
    }

    /** The events, ItemStack and the host's pick events, working where the stubs only throw. */
    private Map<String, byte[]> compileStandIns() throws Exception {
        Map<String, String> sources = Map.of(
                "net/fabricmc/fabric/api/event/Event.java", """
                        package net.fabricmc.fabric.api.event;
                        import java.lang.reflect.Array;
                        import java.util.Arrays;
                        import java.util.function.Function;
                        // Array backed, as Fabric API's: each registration rebuilds the invoker from every listener.
                        public class Event<T> {
                            private final Function<T[], T> factory;
                            private T[] listeners;
                            private volatile T invoker;
                            @SuppressWarnings("unchecked")
                            Event(Class<? super T> type, Function<T[], T> factory) {
                                this.factory = factory;
                                this.listeners = (T[]) Array.newInstance(type, 0);
                                this.invoker = factory.apply(listeners);
                            }
                            public final T invoker() { return invoker; }
                            public void register(T listener) {
                                listeners = Arrays.copyOf(listeners, listeners.length + 1);
                                listeners[listeners.length - 1] = listener;
                                invoker = factory.apply(listeners);
                            }
                            public int size() { return listeners.length; }
                        }
                        """,
                "net/fabricmc/fabric/api/event/EventFactory.java", """
                        package net.fabricmc.fabric.api.event;
                        import java.util.function.Function;
                        public final class EventFactory {
                            public static <T> Event<T> createArrayBacked(Class<? super T> type, Function<T[], T> factory) {
                                return new Event<>(type, factory);
                            }
                        }
                        """,
                "net/fabricmc/fabric/api/event/player/PlayerPickItemEvents.java", """
                        package net.fabricmc.fabric.api.event.player;
                        import net.fabricmc.fabric.api.event.Event;
                        import net.fabricmc.fabric.api.event.EventFactory;
                        import net.minecraft.core.BlockPos;
                        import net.minecraft.server.level.ServerPlayer;
                        import net.minecraft.world.entity.Entity;
                        import net.minecraft.world.item.ItemStack;
                        import net.minecraft.world.level.block.state.BlockState;
                        public final class PlayerPickItemEvents {
                            public static final Event<PickItemFromBlock> BLOCK = EventFactory.createArrayBacked(
                                    PickItemFromBlock.class, listeners -> (player, pos, state, data) -> null);
                            public static final Event<PickItemFromEntity> ENTITY = EventFactory.createArrayBacked(
                                    PickItemFromEntity.class, listeners -> (player, entity, data) -> null);
                            public interface PickItemFromBlock {
                                ItemStack onPickItemFromBlock(ServerPlayer player, BlockPos pos, BlockState state, boolean data);
                            }
                            public interface PickItemFromEntity {
                                ItemStack onPickItemFromEntity(ServerPlayer player, Entity entity, boolean data);
                            }
                        }
                        """,
                "net/minecraft/world/item/ItemStack.java", """
                        package net.minecraft.world.item;
                        // Only a count, which is all the pick events compare.
                        public final class ItemStack {
                            public static final ItemStack EMPTY = new ItemStack(0);
                            private int count;
                            public ItemStack(int count) { this.count = count; }
                            public boolean isEmpty() { return count <= 0; }
                            public int getCount() { return count; }
                            public void setCount(int count) { this.count = count; }
                            public ItemStack copy() { return isEmpty() ? EMPTY : new ItemStack(count); }
                            public static boolean matches(ItemStack first, ItemStack second) { return first.count == second.count; }
                        }
                        """);
        Path src = work.resolve("src");
        Path out = work.resolve("out");
        List<String> args = new ArrayList<>(List.of("-d", out.toString(), "--release", "17", "-proc:none",
                "-classpath", STUBS.toString()));
        for (Map.Entry<String, String> source : sources.entrySet()) {
            Path file = src.resolve(source.getKey());
            Files.createDirectories(file.getParent());
            Files.writeString(file, source.getValue());
            args.add(file.toString());
        }
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        assertNotNull(compiler, "the test needs a JDK to compile the host stand-ins");
        assertEquals(0, compiler.run(null, null, null, args.toArray(new String[0])), "the host stand-ins must compile");
        Map<String, byte[]> classes = new HashMap<>();
        try (Stream<Path> files = Files.walk(out)) {
            for (Path file : files.filter(f -> f.toString().endsWith(".class")).toList()) {
                String name = out.relativize(file).toString().replace('\\', '/');
                classes.put(name.substring(0, name.length() - ".class".length()), Files.readAllBytes(file));
            }
        }
        return classes;
    }

    private static byte[] rebuiltBytes(String name) throws IOException {
        try (InputStream in = LegacyPickEventsTest.class.getClassLoader().getResourceAsStream(name + ".class")) {
            assertNotNull(in, "the rebuilt class " + name + " is on the test class path");
            return in.readAllBytes();
        }
    }

    private static byte[] relocate(byte[] bytes, String copy) {
        Remapper relocation = new Remapper() {
            @Override
            public String map(String internalName) {
                return internalName.startsWith(RebuiltApiClasses.ROOT) ? copy + internalName : internalName;
            }
        };
        ClassWriter writer = new ClassWriter(0);
        new ClassReader(bytes).accept(new ClassRemapper(writer, relocation), 0);
        return writer.toByteArray();
    }

    /** A callback's answer, from the arguments it was called with. */
    @FunctionalInterface
    private interface Answer {
        Object apply(Object[] args) throws Exception;
    }

    /** Reflection over one test game's classes. */
    private record Game(ClassLoader loader) {

        // Loaded without initializing: a stub's static fields may call members that only throw.
        Class<?> type(String name) throws ClassNotFoundException {
            return Class.forName(name.replace('/', '.'), false, loader);
        }

        Class<?> callback(String copy, String name) throws ClassNotFoundException {
            return type(copy + PICK + name);
        }

        /** Registers a callback on one copy's old event, answering with {@code answer} from the call's arguments. */
        void register(String copy, String name, Answer answer) throws Exception {
            Class<?> type = callback(copy, name);
            InvocationHandler handler = (proxy, method, args) -> switch (method.getName()) {
                case "hashCode" -> System.identityHashCode(proxy);
                case "equals" -> proxy == args[0];
                case "toString" -> name + " callback";
                default -> answer.apply(args);
            };
            Object event = type.getField("EVENT").get(null);
            Object callback = Proxy.newProxyInstance(loader, new Class<?>[]{type}, handler);
            event.getClass().getMethod("register", Object.class).invoke(event, callback);
        }

        /** Calls one copy's old invoker. */
        Object invoke(String copy, String name, Object... args) throws Exception {
            Class<?> type = callback(copy, name);
            Object event = type.getField("EVENT").get(null);
            Object invoker = event.getClass().getMethod("invoker").invoke(event);
            for (Method method : type.getMethods()) {
                if (method.getName().equals("pick")) return method.invoke(invoker, args);
            }
            throw new NoSuchMethodException(name + ".pick");
        }

        /** What one copy's events settle on for a pick whose vanilla stack is {@code vanilla}. */
        Object pick(String copy, Object vanilla) throws Exception {
            Class<?> events = type(copy + PICK + "LegacyPickEvents");
            Method pick = events.getDeclaredMethod("pick", type("net/minecraft/world/entity/player/Player"),
                    type("net/minecraft/world/phys/HitResult"), stackType(), Supplier.class);
            pick.setAccessible(true);
            Supplier<Object> supplier = () -> vanilla;
            return pick.invoke(null, null, null, field(stackType(), "EMPTY"), supplier);
        }

        int hostListeners(String event) throws Exception {
            Object holder = field(type("net/fabricmc/fabric/api/event/player/PlayerPickItemEvents"), event);
            return (int) holder.getClass().getMethod("size").invoke(holder);
        }

        Object stack(int count) throws Exception {
            return stackType().getConstructor(int.class).newInstance(count);
        }

        int count(Object stack) throws Exception {
            return (int) stackType().getMethod("getCount").invoke(stack);
        }

        void setCount(Object stack, int count) throws Exception {
            stackType().getMethod("setCount", int.class).invoke(stack, count);
        }

        Object container(String copy, Object stack) throws Exception {
            return callback(copy, OLD_PICK + "$Container").getConstructor(stackType()).newInstance(stack);
        }

        Object containerStack(Object container) throws Exception {
            return container.getClass().getMethod("getStack").invoke(container);
        }

        void setStack(Object container, Object stack) throws Exception {
            container.getClass().getMethod("setStack", stackType()).invoke(container, stack);
        }

        private Class<?> stackType() throws ClassNotFoundException {
            return type("net/minecraft/world/item/ItemStack");
        }

        private static Object field(Class<?> owner, String name) throws ReflectiveOperationException {
            return owner.getField(name).get(null);
        }
    }
}
