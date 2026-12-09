/*
 * Retromod Test Mod (Forge)
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testmod.forge;

import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.IntSupplier;
import java.util.function.Supplier;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.network.HandshakeHandler;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.simple.SimpleChannel;
import org.apache.commons.lang3.tuple.Pair;

/** A channel's login message with a HandshakeHandler login handler, as Zeta and TACZ send data to a joining client. */
final class LoginMessageCase {

    private static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            new ResourceLocation("retromod_test_mod_forge", "login"), () -> "1", version -> true, version -> true);

    // The value the login handler last read.
    private static int handled;

    private LoginMessageCase() {}

    /** A login message with its login index, as Zeta's flag sync is. */
    static final class Hello implements IntSupplier {
        final int value;
        int loginIndex;

        Hello(int value) {
            this.value = value;
        }

        @Override
        public int getAsInt() {
            return loginIndex;
        }
    }

    /** Registers the message with its login list and handshake handler, then runs the handler with a message. */
    static boolean registersAndHandles() {
        BiConsumer<Hello, Supplier<NetworkEvent.Context>> handler =
                HandshakeHandler.indexFirst((handshake, hello, context) -> handled = hello.value);
        CHANNEL.messageBuilder(Hello.class, 0, NetworkDirection.LOGIN_TO_CLIENT)
                .loginIndex(hello -> hello.loginIndex, (hello, index) -> hello.loginIndex = index)
                .encoder((hello, buffer) -> buffer.writeVarInt(hello.value))
                .decoder(buffer -> new Hello(buffer.readVarInt()))
                .buildLoginPacketList(local -> List.of(Pair.of("hello", new Hello(7))))
                .consumerNetworkThread(handler)
                .add();
        // A client runs this handler; Retromod's HandshakeHandler ignores the context, and the old lambda must still link.
        handler.accept(new Hello(7), () -> null);
        return handled == 7;
    }
}
