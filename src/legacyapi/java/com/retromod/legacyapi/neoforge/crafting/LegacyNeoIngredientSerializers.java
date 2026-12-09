/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.neoforge.crafting;

import com.retromod.shim.common.embedded.LegacyLog;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.Identifier;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.ModLoadingContext;
import net.neoforged.neoforge.common.crafting.ICustomIngredient;
import net.neoforged.neoforge.common.crafting.IngredientType;
import net.neoforged.neoforge.registries.NeoForgeRegistries;
import net.neoforged.neoforge.registries.RegisterEvent;

/** Forge 1.20.1's {@code CraftingHelper.register} and {@code getID} for ingredient serializers, as NeoForge ingredient types. */
public final class LegacyNeoIngredientSerializers {

    // This copy's serializers, their ids and the ingredient types made for them, in registration order.
    private static final Map<LegacyNeoIngredientSerializer<?>, Identifier> IDS = new LinkedHashMap<>();
    private static final Map<LegacyNeoIngredientSerializer<?>, IngredientType<ICustomIngredient>> TYPES = new LinkedHashMap<>();
    private static final Set<IEventBus> LISTENING = Collections.newSetFromMap(new IdentityHashMap<>());
    private static boolean registered;

    private LegacyNeoIngredientSerializers() {}

    /** Called from each old {@code @Mod} constructor of the jar, so this copy listens before NeoForge registers anything. */
    public static synchronized void watch() {
        listen();
    }

    /** {@code CraftingHelper.register(id, serializer)}: an ingredient type for NeoForge's registry under the same id. */
    public static synchronized LegacyNeoIngredientSerializer<?> register(Identifier id, LegacyNeoIngredientSerializer<?> serializer) {
        // Forge 1.20.1 refused a second registration of an id or of a serializer.
        if (IDS.containsValue(id)) throw new IllegalStateException("Duplicate recipe ingredient serializer: " + id);
        if (IDS.containsKey(serializer)) {
            throw new IllegalStateException("Duplicate recipe ingredient serializer: " + id + " " + serializer);
        }
        IDS.put(serializer, id);
        // NeoForge takes ingredient types only while it registers them, before any mod's setup.
        if (registered) {
            LegacyLog.warnOnce("late neoforge ingredient serializer " + id, "Retromod did not register the old ingredient"
                    + " serializer " + id + ", because NeoForge had already registered ingredient types.");
            return serializer;
        }
        TYPES.put(serializer, newType(serializer));
        listen();
        return serializer;
    }

    /** {@code CraftingHelper.getID(serializer)}: the id it was registered under, or null. */
    public static synchronized Identifier getID(LegacyNeoIngredientSerializer<?> serializer) {
        return IDS.get(serializer);
    }

    /** The ingredient type NeoForge knows an old serializer's ingredients by, or null. */
    static synchronized IngredientType<?> type(LegacyNeoIngredientSerializer<?> serializer) {
        return TYPES.get(serializer);
    }

    @SuppressWarnings("unchecked")
    private static IngredientType<ICustomIngredient> newType(LegacyNeoIngredientSerializer<?> serializer) {
        LegacyNeoIngredientSerializer<Object> old = (LegacyNeoIngredientSerializer<Object>) serializer;
        // The network form is the old buffer read and write, which a client of the same mod reads back.
        StreamCodec<RegistryFriendlyByteBuf, ICustomIngredient> stream = StreamCodec.of(
                (buffer, ingredient) -> old.write((FriendlyByteBuf) buffer, ingredient),
                buffer -> (ICustomIngredient) old.parse((FriendlyByteBuf) buffer));
        return new IngredientType<>(new LegacyNeoIngredientCodec(old), stream);
    }

    // One listener per mod bus this copy is used from; FML names the active mod during construction and registration.
    private static void listen() {
        ModContainer container = ModLoadingContext.get().getActiveContainer();
        IEventBus bus = container == null ? null : container.getEventBus();
        if (bus == null || !LISTENING.add(bus)) return;
        bus.addListener(RegisterEvent.class, LegacyNeoIngredientSerializers::onRegister);
    }

    /** Registers this copy's ingredient types, in registration order, when NeoForge registers ingredient types. */
    static synchronized void onRegister(RegisterEvent event) {
        if (registered || !NeoForgeRegistries.Keys.INGREDIENT_TYPES.equals(event.getRegistryKey())) return;
        registered = true;
        TYPES.forEach((serializer, type) -> event.register(NeoForgeRegistries.Keys.INGREDIENT_TYPES, IDS.get(serializer), () -> type));
    }
}
