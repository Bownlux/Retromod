/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.loaderapi.fabric.v26.content;

import com.retromod.loaderapi.fabric.v26.HostEvents;
import com.retromod.loaderapi.fabric.v26.HostLink.Member;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;

/** The old networking-blockentity v0 calls on 26.x, which sends block entity data through block updates. */
public final class LegacyBlockEntitySync {

    private static final String BLOCK_ENTITY = "net/minecraft/world/level/block/entity/BlockEntity";
    private static final String LEVEL = "net/minecraft/world/level/Level";
    private static final String POS = "Lnet/minecraft/core/BlockPos;";
    private static final String STATE = "Lnet/minecraft/world/level/block/state/BlockState;";
    static final Member GET_LEVEL = Member.virtual(BLOCK_ENTITY, "getLevel", "()L" + LEVEL + ";");
    static final Member GET_POS = Member.virtual(BLOCK_ENTITY, "getBlockPos", "()" + POS);
    static final Member GET_STATE = Member.virtual(BLOCK_ENTITY, "getBlockState", "()" + STATE);
    static final Member CLIENT_SIDE = Member.virtual(LEVEL, "isClientSide", "()Z");
    static final Member SEND_UPDATE = Member.virtual(LEVEL, "sendBlockUpdated", "(" + POS + STATE + STATE + "I)V");

    // The signature needs flags, but a server level does not read them; old v0 marked the position
    // for an update and passed none.
    private static final int UPDATE_ALL = 3;

    private LegacyBlockEntitySync() {}

    /** Old {@code sync()}: a block update from the server, so the watching clients hear of the change. */
    public static void sync(Object blockEntity) {
        // Old v0 refused a call on the client, and so does this.
        Object level = HostEvents.call(GET_LEVEL, blockEntity);
        if (level == null) {
            throw new IllegalStateException("Cannot sync " + blockEntity + ", which is not in a level yet.");
        }
        if ((Boolean) HostEvents.call(CLIENT_SIDE, level)) {
            throw new IllegalStateException("Cannot call sync() on the logical client. Check the level is "
                    + "not client side first.");
        }
        Object state = HostEvents.call(GET_STATE, blockEntity);
        HostEvents.call(SEND_UPDATE, level, HostEvents.call(GET_POS, blockEntity), state, state, UPDATE_ALL);
    }

    /** Old {@code toClientTag(CompoundTag)} called through the interface: the block entity's own method. */
    public static Object toClientTag(Object blockEntity, Object tag) {
        return invokeOwn(blockEntity, "toClientTag", tag);
    }

    /** Old {@code fromClientTag(CompoundTag)} called through the interface: the block entity's own method. */
    public static void fromClientTag(Object blockEntity, Object tag) {
        invokeOwn(blockEntity, "fromClientTag", tag);
    }

    /** Calls the one-argument method {@code name} the block entity's class declares or inherits. */
    private static Object invokeOwn(Object blockEntity, String name, Object tag) {
        for (Class<?> type = blockEntity.getClass(); type != null; type = type.getSuperclass()) {
            for (Method method : type.getDeclaredMethods()) {
                if (!method.getName().equals(name) || method.getParameterCount() != 1 || method.isSynthetic()) continue;
                try {
                    method.setAccessible(true);
                    return method.invoke(blockEntity, tag);
                } catch (InvocationTargetException e) {
                    if (e.getCause() instanceof RuntimeException runtime) throw runtime;
                    if (e.getCause() instanceof Error error) throw error;
                    throw new IllegalStateException(e.getCause());
                } catch (ReflectiveOperationException | RuntimeException e) {
                    throw new IllegalStateException("Could not call " + name + " on " + blockEntity, e);
                }
            }
        }
        throw new IllegalStateException(blockEntity.getClass().getName() + " has no " + name
                + " method, which BlockEntityClientSerializable required");
    }
}
