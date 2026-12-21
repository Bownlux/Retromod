/*
 * Retromod Test Mod
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testmod.tests;

import com.retromod.testmod.Test;
import com.retromod.testmod.TestResult;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.network.packet.Packet;
import net.minecraft.network.packet.s2c.play.CustomPayloadS2CPacket;
import net.minecraft.util.Identifier;

import java.util.function.BiFunction;

/** PuzzlesLib's form of an old raw channel packet: ServerPlayNetworking::createS2CPacket passed on as a BiFunction. */
public final class Test144OldPacketFactoryReference implements Test {

    @Override
    public String description() {
        return "ServerPlayNetworking::createS2CPacket as a method reference builds a channel packet";
    }

    @Override
    public TestResult run() {
        // The old method sits in the reference's handle, not in a call, so this checks the handle was retargeted.
        BiFunction<Identifier, PacketByteBuf, Packet<?>> factory = ServerPlayNetworking::createS2CPacket;
        Packet<?> built = factory.apply(new Identifier("retromod_test", "e1_reference"), N1Loopback.buf(144));
        if (built instanceof CustomPayloadS2CPacket) return TestResult.success();
        return TestResult.fail("the reference built " + (built == null ? "null" : built.getClass().getName()));
    }
}
