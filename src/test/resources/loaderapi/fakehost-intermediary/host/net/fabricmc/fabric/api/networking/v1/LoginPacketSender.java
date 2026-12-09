package net.fabricmc.fabric.api.networking.v1;

import net.minecraft.class_2540;
import net.minecraft.class_2596;
import net.minecraft.class_2960;
import net.minecraft.class_7648;

/** Login still sends raw channels, through these members. */
public interface LoginPacketSender extends PacketSender {
    class_2596<?> createPacket(class_2960 channel, class_2540 buf);

    default void sendPacket(class_2960 channel, class_2540 buf) { sendPacket(createPacket(channel, buf)); }

    default void sendPacket(class_2960 channel, class_2540 buf, class_7648 callback) { sendPacket(createPacket(channel, buf), callback); }
}
