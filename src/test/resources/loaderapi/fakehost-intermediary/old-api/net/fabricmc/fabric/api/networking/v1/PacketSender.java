package net.fabricmc.fabric.api.networking.v1;

import net.minecraft.class_2540;
import net.minecraft.class_2596;
import net.minecraft.class_2960;

/** The 1.20.1 sender, with its channel members; compile only. */
public interface PacketSender {
    class_2596<?> createPacket(class_2960 channel, class_2540 buf);

    void sendPacket(class_2596<?> packet);

    default void sendPacket(class_2960 channel, class_2540 buf) { sendPacket(createPacket(channel, buf)); }
}
