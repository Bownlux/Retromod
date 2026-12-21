/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.loaderapi.fabric.v26.content;

import com.retromod.loaderapi.fabric.v26.HostLink;
import com.retromod.loaderapi.fabric.v26.HostLink.Member;
import com.retromod.loaderapi.fabric.v26.content.shared.LegacyBlockPickInteractionAware;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.invoke.MethodHandle;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;

/** Asks blocks that implement the old {@code BlockPickInteractionAware} for their picked stack through 26.x's pick event. */
public final class LegacyPickBlocks {

    private static final Logger LOGGER = LoggerFactory.getLogger("Retromod-LoaderApi");

    private static final String EVENTS = "net/fabricmc/fabric/api/event/player/PlayerPickItemEvents";
    static final String PICK_FROM_BLOCK = EVENTS + "$PickItemFromBlock";
    static final Member BLOCK_EVENT = new Member(EVENTS, "BLOCK", "Lnet/fabricmc/fabric/api/event/Event;", true);
    static final Member REGISTER = Member.virtual("net/fabricmc/fabric/api/event/Event", "register", "(Ljava/lang/Object;)V");
    static final Member GET_BLOCK = Member.virtual("net/minecraft/world/level/block/state/BlockBehaviour$BlockStateBase",
            "getBlock", "()Lnet/minecraft/world/level/block/Block;");
    static final Member LEVEL = Member.virtual("net/minecraft/world/entity/Entity", "level",
            "()Lnet/minecraft/world/level/Level;");
    // The old event got the client's crosshair hit; the server has only the position, so the hit is its center.
    static final Member CENTER = Member.staticMethod("net/minecraft/world/phys/Vec3", "atCenterOf",
            "(Lnet/minecraft/core/Vec3i;)Lnet/minecraft/world/phys/Vec3;");
    static final Member UP = new Member("net/minecraft/core/Direction", "UP", "Lnet/minecraft/core/Direction;", true);
    static final Member NEW_HIT = Member.constructor("net/minecraft/world/phys/BlockHitResult",
            "(Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/core/Direction;Lnet/minecraft/core/BlockPos;Z)V");

    private static volatile boolean installed;

    private LegacyPickBlocks() {}

    /** Registers one pick listener for every old block; returns a marker, or null where the host has no pick event. */
    public static synchronized Object install() {
        if (installed) return Boolean.TRUE;
        try {
            Object event = call(HostLink.require(BLOCK_EVENT));
            Class<?> callback = HostLink.type(PICK_FROM_BLOCK).orElseThrow(() -> new IllegalStateException(
                    "this host has no " + PICK_FROM_BLOCK));
            Object listener = Proxy.newProxyInstance(callback.getClassLoader(), new Class<?>[]{callback}, new Listener());
            call(HostLink.require(REGISTER), event, listener);
            installed = true;
            return Boolean.TRUE;
        } catch (RuntimeException | LinkageError e) {
            // A server or client without Fabric API's pick event keeps vanilla's pick result for these blocks.
            LOGGER.warn("Old blocks that choose their own picked item use vanilla's instead: {}", e.toString());
            return null;
        }
    }

    /** The old block's picked stack, or null so the host and other listeners decide. */
    static Object pickedStack(Object player, Object pos, Object state) {
        Object block = call(HostLink.require(GET_BLOCK), state);
        if (!(block instanceof LegacyBlockPickInteractionAware aware)) return null;
        Object hit = call(HostLink.require(NEW_HIT), call(HostLink.require(CENTER), pos), call(HostLink.require(UP)), pos, false);
        return aware.legacyPickedStack(state, call(HostLink.require(LEVEL), player), pos, player, hit);
    }

    // onPickItemFromBlock(ServerPlayer, BlockPos, BlockState, boolean includeData) on every 26.x host.
    private static final class Listener implements InvocationHandler {
        @Override
        public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
            if (method.getName().equals("onPickItemFromBlock") && args != null && args.length == 4) {
                return pickedStack(args[0], args[1], args[2]);
            }
            boolean noArgs = method.getParameterCount() == 0;
            if (method.getName().equals("equals") && method.getParameterCount() == 1) return proxy == args[0];
            if (method.getName().equals("hashCode") && noArgs) return System.identityHashCode(proxy);
            if (method.getName().equals("toString") && noArgs) return "legacy block pick listener";
            if (method.isDefault()) return InvocationHandler.invokeDefault(proxy, method, args);
            return null;
        }
    }

    private static Object call(MethodHandle handle, Object... args) {
        return LegacyContentRegistries.call(handle, args);
    }
}
