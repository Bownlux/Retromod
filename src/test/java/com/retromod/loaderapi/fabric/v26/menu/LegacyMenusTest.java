/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.loaderapi.fabric.v26.menu;

import com.retromod.loaderapi.fabric.v26.net.FakeHost;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

/** The old screen handler and screen registries, served by LegacyMenus on the fake 26.x host. */
class LegacyMenusTest {

    private static final String MENUS = "com.retromod.loaderapi.fabric.v26.menu.LegacyMenus";

    @Test
    @DisplayName("registerSimple builds a menu type with the vanilla flags and registers it under the id")
    void simpleMenuTypeIsRegistered() throws Exception {
        try (FakeHost fake = FakeHost.start()) {
            List<String> created = new ArrayList<>();
            Object supplier = proxy(fake, "net.minecraft.world.inventory.MenuType$MenuSupplier", args -> {
                created.add("menu " + args[0]);
                return null;
            });
            Object id = id(fake, "oldmod", "crate");
            Object type = menus(fake, "registerSimple").invoke(null, id, supplier);

            Object registry = fake.type("net.minecraft.core.registries.BuiltInRegistries").getField("MENU").get(null);
            assertSame(type, registry.getClass().getMethod("getValue", id.getClass()).invoke(registry, id),
                    "the menu type must be registered under the old id");
            assertSame(fake.type("net.minecraft.world.flag.FeatureFlags").getField("VANILLA_SET").get(null),
                    type.getClass().getField("flags").get(type), "Fabric API built old menu types with the vanilla flags");
            Object inventory = fake.type("net.minecraft.world.entity.player.Inventory").getConstructor().newInstance();
            type.getClass().getMethod("create", int.class, inventory.getClass()).invoke(type, 4, inventory);
            assertEquals(List.of("menu 4"), created, "the menu type must build menus with the old factory");
        }
    }

    @ParameterizedTest(name = "on {0}")
    @ValueSource(strings = {"26.3", "26.4"})
    @DisplayName("registerExtended builds a menu type whose codec carries the old buffer's bytes to a registry buffer")
    void extendedMenuTypeCarriesTheBuffer(String host) throws Exception {
        try (FakeHost fake = FakeHost.start(host)) {
            Object factory = proxy(fake, "net.fabricmc.fabric.api.menu.v1.ExtendedMenuType$ExtendedFactory", args -> null);
            Object type = menus(fake, "registerExtended").invoke(null, id(fake, "oldmod", "bag"), factory);
            assertEquals("net.fabricmc.fabric.api.menu.v1.ExtendedMenuType", type.getClass().getName());
            Object codec = type.getClass().getMethod("getStreamCodec").invoke(type);

            // The server writes the provider's buffer; the client reads it back through the same codec.
            Object data = fake.type("fixture.Recorder").getMethod("buf", int.class).invoke(null, 42);
            Class<?> byteBuf = fake.type("io.netty.buffer.ByteBuf");
            Class<?> access = fake.type("net.minecraft.core.RegistryAccess");
            Object registries = access.getField("EMPTY").get(null);
            Object wire = fake.type("net.minecraft.network.RegistryFriendlyByteBuf").getConstructor(byteBuf, access)
                    .newInstance(fake.type("io.netty.buffer.Unpooled").getMethod("buffer").invoke(null), registries);
            Class<?> encoder = fake.type("net.minecraft.network.codec.StreamEncoder");
            Class<?> decoder = fake.type("net.minecraft.network.codec.StreamDecoder");
            encoder.getMethod("encode", Object.class, Object.class).invoke(codec, wire, data);
            Object read = decoder.getMethod("decode", Object.class).invoke(codec, wire);

            assertEquals("net.minecraft.network.RegistryFriendlyByteBuf", read.getClass().getName());
            assertEquals(42, byteBuf.getMethod("readInt").invoke(read), "the opening data must arrive unchanged");
            // The client reads through the packet's registries: a registry access up to 26.3, holder lookups and id maps on 26.4.
            List<String> getters = host.equals("26.4") ? List.of("registries", "ids") : List.of("registryAccess");
            for (String getter : getters) {
                assertSame(registries, read.getClass().getMethod(getter).invoke(read),
                        "the client must read through the registries the packet came with: " + getter);
            }
        }
    }

    @ParameterizedTest(name = "on {0}")
    @ValueSource(strings = {"26.3", "26.4"})
    @DisplayName("ScreenRegistry.register sends the screen to MenuScreens, which files it in the client registry on 26.4")
    void screenReachesMenuScreens(String host) throws Exception {
        try (FakeHost fake = FakeHost.start(host)) {
            Object supplier = proxy(fake, "net.minecraft.world.inventory.MenuType$MenuSupplier", args -> null);
            Object id = id(fake, "oldmod", "screen");
            Object type = menus(fake, "registerSimple").invoke(null, id, supplier);
            Object constructor = proxy(fake, "net.minecraft.client.gui.screens.MenuScreens$ScreenConstructor", args -> null);
            menus(fake, "registerScreen").invoke(null, type, constructor);
            assertSame(constructor, screenFor(fake, host, id, type), "the old screen factory must open the old menu type");
        }
    }

    /** The screen the fake host holds for a menu type: in MenuScreens up to 26.3, in the client registry on 26.4. */
    private static Object screenFor(FakeHost fake, String host, Object id, Object type) throws Exception {
        if (host.equals("26.4")) {
            Object registry = fake.type("net.minecraft.client.core.registries.BuiltInClientRegistries")
                    .getField("MENU_SCREEN").get(null);
            return registry.getClass().getMethod("getValue", id.getClass()).invoke(registry, id);
        }
        Map<?, ?> screens = (Map<?, ?>) fake.type("net.minecraft.client.gui.screens.MenuScreens").getField("SCREENS").get(null);
        return screens.get(type);
    }

    private static java.lang.reflect.Method menus(FakeHost fake, String name) throws Exception {
        return fake.type(MENUS).getMethod(name, Object.class, Object.class);
    }

    private static Object id(FakeHost fake, String namespace, String path) throws Exception {
        return fake.type("net.minecraft.resources.Identifier").getMethod("fromNamespaceAndPath", String.class,
                String.class).invoke(null, namespace, path);
    }

    /** A proxy of a fake host interface whose single method runs {@code body}. */
    private static Object proxy(FakeHost fake, String type, java.util.function.Function<Object[], Object> body)
            throws Exception {
        Class<?> iface = fake.type(type);
        return Proxy.newProxyInstance(iface.getClassLoader(), new Class<?>[]{iface}, (proxy, method, args) ->
                method.getDeclaringClass() == Object.class ? method.invoke(body, args) : body.apply(args));
    }
}
