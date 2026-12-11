/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.loaderapi.fabric.v26.menu;

import com.retromod.loaderapi.fabric.v26.HostLink;
import com.retromod.loaderapi.fabric.v26.HostLink.Member;

import java.lang.invoke.MethodHandle;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.util.Optional;

/** Serves the old {@code ScreenHandlerRegistry} and client {@code ScreenRegistry}, which 26.x Fabric API removed. */
public final class LegacyMenus {

    static final String MENU_TYPE = "net/minecraft/world/inventory/MenuType";
    static final String MENU_SUPPLIER = MENU_TYPE + "$MenuSupplier";
    static final String EXTENDED_MENU_TYPE = "net/fabricmc/fabric/api/menu/v1/ExtendedMenuType";
    static final String EXTENDED_FACTORY = EXTENDED_MENU_TYPE + "$ExtendedFactory";
    static final String STREAM_CODEC = "net/minecraft/network/codec/StreamCodec";
    static final String REGISTRY = "net/minecraft/core/Registry";
    static final String WRITABLE_REGISTRY = "net/minecraft/core/WritableRegistry";
    static final String IDENTIFIER = "net/minecraft/resources/Identifier";
    static final String MENU_SCREENS = "net/minecraft/client/gui/screens/MenuScreens";
    static final String SCREEN_CONSTRUCTOR = MENU_SCREENS + "$ScreenConstructor";
    static final String REGISTRY_BUF = "net/minecraft/network/RegistryFriendlyByteBuf";
    static final String BYTE_BUF = "io/netty/buffer/ByteBuf";

    private static final String REGISTRY_ACCESS = "Lnet/minecraft/core/RegistryAccess;";
    private static final String HOLDERS = "Lnet/minecraft/core/HolderGetter$Provider;";
    private static final String IDS = "Lnet/minecraft/core/registries/IdMapProvider;";

    // Every host member these helpers call; MenuHostMembersTest checks each on the 26.x hosts.
    // Fabric API's transitive access wideners open the menu type constructor and screen registration.
    static final Member NEW_MENU_TYPE = Member.constructor(MENU_TYPE,
            "(L" + MENU_SUPPLIER + ";Lnet/minecraft/world/flag/FeatureFlagSet;)V");
    static final Member VANILLA_FLAGS = new Member("net/minecraft/world/flag/FeatureFlags", "VANILLA_SET",
            "Lnet/minecraft/world/flag/FeatureFlagSet;", true);
    static final Member MENU_REGISTRY = new Member("net/minecraft/core/registries/BuiltInRegistries", "MENU",
            "L" + REGISTRY + ";", true);
    static final Member REGISTER = Member.staticMethod(REGISTRY, "register",
            "(L" + REGISTRY + ";L" + IDENTIFIER + ";Ljava/lang/Object;)Ljava/lang/Object;");
    static final Member NEW_EXTENDED_MENU_TYPE = Member.constructor(EXTENDED_MENU_TYPE,
            "(L" + EXTENDED_FACTORY + ";L" + STREAM_CODEC + ";)V");
    static final Member REGISTER_SCREEN = Member.staticMethod(MENU_SCREENS, "register",
            "(L" + MENU_TYPE + ";L" + SCREEN_CONSTRUCTOR + ";)V");
    // 26.4 keeps menu screens in a client registry and registers them into it.
    static final Member REGISTER_SCREEN_264 = Member.staticMethod(MENU_SCREENS, "register",
            "(L" + WRITABLE_REGISTRY + ";L" + MENU_TYPE + ";L" + SCREEN_CONSTRUCTOR + ";)V");
    static final Member MENU_SCREEN_REGISTRY = new Member("net/minecraft/client/core/registries/BuiltInClientRegistries",
            "MENU_SCREEN", "L" + REGISTRY + ";", true);
    static final Member READABLE = Member.virtual(BYTE_BUF, "readableBytes", "()I");
    static final Member READER_INDEX = Member.virtual(BYTE_BUF, "readerIndex", "()I");
    static final Member WRITE_INT = Member.virtual(BYTE_BUF, "writeInt", "(I)L" + BYTE_BUF + ";");
    static final Member WRITE_BYTES = Member.virtual(BYTE_BUF, "writeBytes", "(L" + BYTE_BUF + ";II)L" + BYTE_BUF + ";");
    static final Member READ_INT = Member.virtual(BYTE_BUF, "readInt", "()I");
    static final Member READ_BYTES = Member.virtual(BYTE_BUF, "readBytes", "([B)L" + BYTE_BUF + ";");
    static final Member WRAP = Member.staticMethod("io/netty/buffer/Unpooled", "wrappedBuffer", "([B)L" + BYTE_BUF + ";");
    static final Member BUF_REGISTRY_ACCESS = Member.virtual(REGISTRY_BUF, "registryAccess", "()" + REGISTRY_ACCESS);
    static final Member NEW_REGISTRY_BUF = Member.constructor(REGISTRY_BUF, "(L" + BYTE_BUF + ";" + REGISTRY_ACCESS + ")V");
    // 26.4 buffers keep holder lookups and id maps where older ones kept a registry access.
    static final Member BUF_HOLDERS = Member.virtual(REGISTRY_BUF, "registries", "()" + HOLDERS);
    static final Member BUF_IDS = Member.virtual(REGISTRY_BUF, "ids", "()" + IDS);
    static final Member NEW_REGISTRY_BUF_264 = Member.constructor(REGISTRY_BUF, "(L" + BYTE_BUF + ";" + HOLDERS + IDS + ")V");

    private LegacyMenus() {}

    /** {@code ScreenHandlerRegistry.registerSimple(id, factory)}: a plain menu type, registered under {@code id}. */
    public static Object registerSimple(Object id, Object supplier) {
        Object flags = call(HostLink.require(VANILLA_FLAGS));
        Object type = call(HostLink.require(NEW_MENU_TYPE), supplier, flags);
        return call(HostLink.require(REGISTER), call(HostLink.require(MENU_REGISTRY)), id, type);
    }

    /** {@code ScreenHandlerRegistry.registerExtended(id, factory)}: a menu type that carries the old opening data. */
    public static Object registerExtended(Object id, Object factory) {
        // The opening data is the buffer the old server-side factory wrote, carried as bytes.
        Object type = call(HostLink.require(NEW_EXTENDED_MENU_TYPE), factory, bufferCodec());
        return call(HostLink.require(REGISTER), call(HostLink.require(MENU_REGISTRY)), id, type);
    }

    /** {@code ScreenRegistry.register(type, factory)}: the screen the client opens for a menu type. */
    public static void registerScreen(Object type, Object constructor) {
        Optional<MethodHandle> beforeRegistry = HostLink.handle(REGISTER_SCREEN);
        if (beforeRegistry.isPresent()) {
            call(beforeRegistry.get(), type, constructor);
            return;
        }
        Object screens = call(HostLink.require(MENU_SCREEN_REGISTRY));
        call(HostLink.require(REGISTER_SCREEN_264), screens, type, constructor);
    }

    // ---- The opening data codec ------------------------------------------------------------------

    /** A host {@code StreamCodec} that carries the old buffer's readable bytes, length first. */
    static Object bufferCodec() {
        Class<?> codecType = HostLink.type(STREAM_CODEC).orElseThrow(() -> new IllegalStateException(
                "This Minecraft host has no " + STREAM_CODEC + ", so old extended menu types cannot be built here."));
        InvocationHandler handler = (proxy, method, args) -> {
            int count = method.getParameterCount();
            if (method.getName().equals("encode") && count == 2) {
                encode(args[0], args[1]);
                return null;
            }
            if (method.getName().equals("decode") && count == 1) return decode(args[0]);
            if (method.getName().equals("equals") && count == 1) return proxy == args[0];
            if (method.getName().equals("hashCode") && count == 0) return System.identityHashCode(proxy);
            if (method.getName().equals("toString") && count == 0) return "legacy menu opening data codec";
            if (method.isDefault()) return InvocationHandler.invokeDefault(proxy, method, args);
            throw new UnsupportedOperationException("The legacy menu opening data codec has no " + method.getName());
        };
        return Proxy.newProxyInstance(codecType.getClassLoader(), new Class<?>[]{codecType}, handler);
    }

    static void encode(Object out, Object data) {
        int length = (Integer) call(HostLink.require(READABLE), data);
        int start = (Integer) call(HostLink.require(READER_INDEX), data);
        call(HostLink.require(WRITE_INT), out, length);
        call(HostLink.require(WRITE_BYTES), out, data, start, length);
    }

    static Object decode(Object in) {
        byte[] bytes = new byte[(Integer) call(HostLink.require(READ_INT), in)];
        call(HostLink.require(READ_BYTES), in, bytes);
        Object wrapped = call(HostLink.require(WRAP), (Object) bytes);
        // A registry buffer, so registry-backed reads such as item stacks still work, with the packet's own registries.
        Optional<MethodHandle> access = HostLink.handle(BUF_REGISTRY_ACCESS);
        if (access.isPresent()) return call(HostLink.require(NEW_REGISTRY_BUF), wrapped, call(access.get(), in));
        return call(HostLink.require(NEW_REGISTRY_BUF_264), wrapped, call(HostLink.require(BUF_HOLDERS), in),
                call(HostLink.require(BUF_IDS), in));
    }

    private static Object call(MethodHandle handle, Object... args) {
        try {
            // Fixed arity, so an array passed to a varargs member is not wrapped in another array.
            return handle.asFixedArity().invokeWithArguments(args);
        } catch (RuntimeException | Error e) {
            throw e;
        } catch (Throwable t) {
            throw new IllegalStateException(t);
        }
    }
}
