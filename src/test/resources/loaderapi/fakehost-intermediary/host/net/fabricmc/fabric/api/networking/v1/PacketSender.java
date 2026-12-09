package net.fabricmc.fabric.api.networking.v1;

import net.minecraft.class_2596;
import net.minecraft.class_7648;
import net.minecraft.class_8710;

/** The 1.21.1 sender: payloads and packets, no channel members. */
public interface PacketSender {
    class_2596<?> createPacket(class_8710 payload);

    default void sendPacket(class_2596<?> packet) { sendPacket(packet, (class_7648) null); }

    default void sendPacket(class_8710 payload) { sendPacket(createPacket(payload)); }

    void sendPacket(class_2596<?> packet, class_7648 callback);

    default void sendPacket(class_8710 payload, class_7648 callback) { sendPacket(createPacket(payload), callback); }
}
