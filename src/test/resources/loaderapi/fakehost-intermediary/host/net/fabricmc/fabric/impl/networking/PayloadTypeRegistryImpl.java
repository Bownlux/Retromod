package net.fabricmc.fabric.impl.networking;

import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.class_2540;
import net.minecraft.class_2960;
import net.minecraft.class_8710;
import net.minecraft.class_9139;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

/** A plain map that refuses a second registration of one id, as Fabric API 0.116 does. */
@SuppressWarnings({"unchecked", "rawtypes"})
public final class PayloadTypeRegistryImpl<B extends class_2540> implements PayloadTypeRegistry<B> {
    public static final PayloadTypeRegistryImpl CONFIGURATION_C2S = new PayloadTypeRegistryImpl();
    public static final PayloadTypeRegistryImpl CONFIGURATION_S2C = new PayloadTypeRegistryImpl();
    public static final PayloadTypeRegistryImpl PLAY_C2S = new PayloadTypeRegistryImpl();
    public static final PayloadTypeRegistryImpl PLAY_S2C = new PayloadTypeRegistryImpl();

    private final Map<class_2960, class_8710.class_9155> packetTypes = new HashMap<>();

    @Override
    public <T extends class_8710> class_8710.class_9155<? super B, T> register(class_8710.class_9154<T> id, class_9139<? super B, T> codec) {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(codec, "codec");
        class_8710.class_9155 entry = new class_8710.class_9155(id, codec.method_56430());
        if (packetTypes.containsKey(id.comp_2242())) throw new IllegalArgumentException("Packet type " + id + " is already registered!");
        packetTypes.put(id.comp_2242(), entry);
        return entry;
    }

    public class_8710.class_9155 get(class_2960 id) { return packetTypes.get(id); }
}
