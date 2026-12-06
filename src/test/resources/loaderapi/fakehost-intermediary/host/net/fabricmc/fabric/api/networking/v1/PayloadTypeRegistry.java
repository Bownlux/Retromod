package net.fabricmc.fabric.api.networking.v1;

import net.fabricmc.fabric.impl.networking.PayloadTypeRegistryImpl;
import net.minecraft.class_2540;
import net.minecraft.class_8710;
import net.minecraft.class_9129;
import net.minecraft.class_9139;

/** The 1.20.5 to 1.21.11 registries, named playS2C and the like. */
public interface PayloadTypeRegistry<B extends class_2540> {
    <T extends class_8710> class_8710.class_9155<? super B, T> register(class_8710.class_9154<T> id, class_9139<? super B, T> codec);

    static PayloadTypeRegistry<class_2540> configurationC2S() { return PayloadTypeRegistryImpl.CONFIGURATION_C2S; }
    static PayloadTypeRegistry<class_2540> configurationS2C() { return PayloadTypeRegistryImpl.CONFIGURATION_S2C; }
    static PayloadTypeRegistry<class_9129> playC2S() { return PayloadTypeRegistryImpl.PLAY_C2S; }
    static PayloadTypeRegistry<class_9129> playS2C() { return PayloadTypeRegistryImpl.PLAY_S2C; }
}
