/*
 * Retromod Test Mod
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testmod.tests;

import com.retromod.testmod.Test;
import com.retromod.testmod.TestResult;
import net.fabricmc.fabric.api.networking.v1.PacketSender;
import net.fabricmc.fabric.api.networking.v1.ServerLoginConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.packet.Packet;
import net.minecraft.network.packet.s2c.play.CustomPayloadS2CPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.Identifier;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Proxy;

/**
 * #443: old raw channel packets cross the host's own packet codec whole, on Fabric 1.20.5 to 1.21.11 and on 26.x.
 * Cardinal Components 5 builds them with createS2CPacket and casts the result, AppleSkin and Trinkets build the vanilla
 * packet from a channel and a buffer, and an old login start listener takes the sender 1.20.5 changed.
 */
public final class Test107LegacyChannelWire implements Test {

    static final Identifier CHANNEL = new Identifier("retromod_test", "n1_wire");

    private final MinecraftServer server;

    public Test107LegacyChannelWire(MinecraftServer server) {
        this.server = server;
    }

    @Override
    public String description() {
        return "old channel packets cross the host's packet codec whole, and an old login start listener runs";
    }

    @Override
    public TestResult run() {
        Packet<?> built = ServerPlayNetworking.createS2CPacket(CHANNEL, N1Loopback.buf(61));
        if (!(built instanceof CustomPayloadS2CPacket)) {
            return TestResult.fail("createS2CPacket built " + (built == null ? "null" : built.getClass().getName()));
        }
        CustomPayloadS2CPacket own = new CustomPayloadS2CPacket(CHANNEL, N1Loopback.buf(62));
        try {
            for (Object[] packet : new Object[][]{{built, 61}, {own, 62}}) {
                byte[] bytes = N1Loopback.wire(server, packet[0]);
                // The payload is the mod's own bytes after the channel id, as the wire carried it before 1.20.5.
                byte[] tail = java.util.Arrays.copyOfRange(bytes, bytes.length - 4, bytes.length);
                if (N1Loopback.readInt(tail) != (Integer) packet[1]) {
                    return TestResult.fail("the packet for " + packet[1] + " ended in " + N1Loopback.readInt(tail));
                }
            }
        } catch (Exception e) {
            return TestResult.fail("the host codec failed: " + e);
        }

        int[] started = {0};
        ServerLoginConnectionEvents.QueryStart start = (handler, srv, sender, synchronizer) -> started[0]++;
        try {
            callLoginStart(start);
        } catch (Throwable e) {
            return TestResult.fail("the old login start listener could not run: " + e);
        }
        return started[0] == 1 ? TestResult.success() : TestResult.fail("the login start listener ran " + started[0] + " times");
    }

    /** Calls the listener through the host's own interface method, with a sender of the type the host hands it. */
    private void callLoginStart(Object listener) throws Throwable {
        Method onLoginStart = null;
        for (Method method : ServerLoginConnectionEvents.QueryStart.class.getMethods()) {
            if (Modifier.isAbstract(method.getModifiers())) onLoginStart = method;
        }
        if (onLoginStart == null) throw new IllegalStateException("QueryStart has no abstract method");
        Class<?> senderType = onLoginStart.getParameterTypes()[2];
        Object sender = Proxy.newProxyInstance(PacketSender.class.getClassLoader(), new Class<?>[]{senderType},
                (proxy, method, args) -> method.getName().equals("hashCode") ? System.identityHashCode(proxy) : null);
        try {
            onLoginStart.invoke(listener, null, server, sender, null);
        } catch (java.lang.reflect.InvocationTargetException e) {
            throw e.getCause();
        }
    }
}
