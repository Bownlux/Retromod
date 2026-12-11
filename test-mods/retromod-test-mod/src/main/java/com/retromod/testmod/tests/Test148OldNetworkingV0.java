/*
 * Retromod Test Mod
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testmod.tests;

import com.retromod.testmod.Test;
import com.retromod.testmod.TestResult;
import net.fabricmc.fabric.api.entity.FakePlayer;
import net.fabricmc.fabric.api.network.ServerSidePacketRegistry;
import net.fabricmc.fabric.api.server.PlayerStream;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.Identifier;

/** The 1.16 networking v0 server registry and PlayerStream, which nine and four old mods use, on the host's channels and player lookup. */
public final class Test148OldNetworkingV0 implements Test {

    private static final Identifier CHANNEL = new Identifier("retromod_test", "v0_channel");

    private final MinecraftServer server;

    public Test148OldNetworkingV0(MinecraftServer server) {
        this.server = server;
    }

    @Override
    public String description() {
        return "networking v0 consumers receive through the host's channels, and PlayerStream lists the server's players";
    }

    @Override
    public TestResult run() {
        int[] got = {-1};
        boolean[] hadPlayer = {false};
        ServerSidePacketRegistry.INSTANCE.register(CHANNEL, (context, buf) -> {
            got[0] = buf.readInt();
            hadPlayer[0] = context.getPlayer() != null && context.getTaskQueue() == server;
        });
        if (ServerSidePacketRegistry.INSTANCE.toPacket(CHANNEL, N1Loopback.buf(1)) == null) {
            return TestResult.fail("toPacket returned null");
        }

        // A fake player has a real connection but claims no client channel.
        FakePlayer player = FakePlayer.get(server.getOverworld());
        if (ServerSidePacketRegistry.INSTANCE.canPlayerReceive(player, CHANNEL)) {
            return TestResult.fail("a fake player claims a client channel");
        }
        try {
            N1Loopback.receive(server, player, CHANNEL, N1Loopback.intBytes(7));
        } catch (Exception e) {
            return TestResult.fail("loopback failed: " + e);
        }
        if (got[0] != 7) return TestResult.fail("the consumer read " + got[0] + ", not 7");
        if (!hadPlayer[0]) return TestResult.fail("the context lacked the player or the server as its task queue");

        long listed = PlayerStream.all(server).count();
        if (listed != server.getPlayerManager().getPlayerList().size()) {
            return TestResult.fail("PlayerStream.all listed " + listed + " players");
        }
        try {
            PlayerStream.world(server.getOverworld()).count();
            PlayerStream.watching(player).count();
            PlayerStream.around(server.getOverworld(), player.getBlockPos(), 16).count();
        } catch (RuntimeException e) {
            return TestResult.fail("a PlayerStream query threw " + e);
        }
        ServerSidePacketRegistry.INSTANCE.unregister(CHANNEL);
        return TestResult.success();
    }
}
