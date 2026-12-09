/*
 * Retromod Test Mod (NeoForge)
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testmod.neoforge;

import java.util.List;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.vehicle.Boat;
import net.minecraft.world.item.BoatItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.SmithingTemplateItem;
import net.minecraft.world.item.alchemy.Potion;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

/** Deeper and Darker's 1.21.1 constructors that 1.21.2 reshaped: a potion, a block entity builder, a smithing template, a boat item. */
final class Legacy1212ItemsCase {

    private static final String MOD_ID = "retromod_test_mod_neoforge";
    private static final DeferredRegister<Potion> POTIONS = DeferredRegister.create(Registries.POTION, MOD_ID);
    private static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES =
            DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, MOD_ID);
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(MOD_ID);

    static final DeferredHolder<Potion, Potion> LUCK =
            POTIONS.register("legacy_luck", () -> new Potion(new MobEffectInstance(MobEffects.LUCK, 200)));
    static final DeferredHolder<BlockEntityType<?>, BlockEntityType<ChestBlockEntity>> CHEST = BLOCK_ENTITIES.register(
            "legacy_chest", () -> BlockEntityType.Builder.of(ChestBlockEntity::new, Blocks.CHEST).build(null));
    static final DeferredItem<Item> TEMPLATE = ITEMS.register("legacy_template", () -> new SmithingTemplateItem(
            Component.literal("applies"), Component.literal("ingredients"), Component.literal("upgrade"),
            Component.literal("base"), Component.literal("additions"), List.of(), List.of()));
    static final DeferredItem<Item> BOAT = ITEMS.register("legacy_boat", () -> new MangroveBoatItem(new Item.Properties()));

    private Legacy1212ItemsCase() {}

    /** A boat item that passes the chest flag and a boat type to its super constructor, as Deeper and Darker's does. */
    static final class MangroveBoatItem extends BoatItem {
        MangroveBoatItem(Item.Properties properties) {
            super(false, Boat.Type.MANGROVE, properties);
        }
    }

    static void register(IEventBus modBus) {
        POTIONS.register(modBus);
        BLOCK_ENTITIES.register(modBus);
        ITEMS.register(modBus);
    }

    /** Once a server runs: each entry registered under its id. */
    static String registered() {
        if (!LUCK.isBound() || LUCK.get() == null) return "fail: the potion is not bound";
        if (!CHEST.isBound() || CHEST.get() == null) return "fail: the block entity type is not bound";
        if (!(TEMPLATE.get() instanceof SmithingTemplateItem)) return "fail: the smithing template is not bound";
        if (!(BOAT.get() instanceof BoatItem)) return "fail: the boat item is not bound";
        return "pass";
    }
}
