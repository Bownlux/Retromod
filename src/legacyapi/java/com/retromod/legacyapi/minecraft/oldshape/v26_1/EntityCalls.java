/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.oldshape.v26_1;

import java.util.Optional;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.PostSpawnProcessor;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.level.Level;

/** 26.1 entity calls on 26.4, where spawn callbacks became post-spawn processors and swing state became a description. */
public final class EntityCalls {

    private EntityCalls() {}

    /** {@code EntityType.byString(String)}: the type registered under that id. */
    public static Optional<EntityType<?>> byString(String id) {
        Identifier key = Identifier.tryParse(id);
        if (key == null) return Optional.empty();
        return BuiltInRegistries.ENTITY_TYPE.getOptional(key).map(type -> (EntityType<?>) type);
    }

    /** {@code EntityType.create(ServerLevel, Consumer, BlockPos, EntitySpawnReason, boolean, boolean)}. */
    public static <T extends Entity> T create(EntityType<T> type, ServerLevel level, Consumer<T> postSpawn, BlockPos pos,
            EntitySpawnReason reason, boolean alignPosition, boolean invertY) {
        return type.create(level, processor(postSpawn), pos, reason, alignPosition, invertY);
    }

    /** {@code EntityType.spawn(ServerLevel, Consumer, BlockPos, EntitySpawnReason, boolean, boolean)}. */
    public static <T extends Entity> T spawn(EntityType<T> type, ServerLevel level, Consumer<T> postSpawn, BlockPos pos,
            EntitySpawnReason reason, boolean alignPosition, boolean invertY) {
        return type.spawn(level, processor(postSpawn), pos, reason, alignPosition, invertY);
    }

    /** {@code EntityType.createDefaultStackConfig(Level, ItemStack, LivingEntity)}. */
    public static <T extends Entity> Consumer<T> createDefaultStackConfig(Level level, ItemStack stack, LivingEntity user) {
        PostSpawnProcessor<T> processor = EntityType.createDefaultStackConfig(level, stack, user);
        return processor::apply;
    }

    /** {@code EntityType.appendDefaultStackConfig(Consumer, Level, ItemStack, LivingEntity)}. */
    public static <T extends Entity> Consumer<T> appendDefaultStackConfig(Consumer<T> before, Level level, ItemStack stack,
            LivingEntity user) {
        PostSpawnProcessor<T> processor = EntityType.appendDefaultStackConfig(processor(before), level, stack, user);
        return processor::apply;
    }

    // A null callback did nothing, so the processor skips it instead of failing on the first spawn.
    private static <T extends Entity> PostSpawnProcessor<T> processor(Consumer<T> postSpawn) {
        return entity -> {
            if (postSpawn != null) postSpawn.accept(entity);
        };
    }

    /** {@code Entity.setInvulnerable(boolean)}, renamed. */
    public static void setInvulnerable(Entity entity, boolean invulnerable) {
        entity.setPermanentlyInvulnerable(invulnerable);
    }

    /** {@code LivingEntity.onEquippedItemBroken(Item, EquipmentSlot)}. */
    public static void onEquippedItemBroken(LivingEntity entity, Item item, EquipmentSlot slot) {
        // 26.4 takes the broken stack, so the break particles and sound use the item's default stack.
        entity.onEquippedItemBroken(item.getDefaultInstance(), slot);
    }

    /** {@code setBodyArmorItem(ItemStack)} on a horse or wolf: the body equipment slot. */
    public static void setBodyArmorItem(LivingEntity entity, ItemStack stack) {
        entity.setItemSlot(EquipmentSlot.BODY, stack);
    }

    /** The {@code swingingArm} field: the hand of the current swing. */
    public static InteractionHand getSwingingArm(LivingEntity entity) {
        // Empty between swings, where 26.1 kept the last hand; 26.1 was also null before the first swing.
        LivingEntity.SwingDescription swing = entity.getCurrentSwing();
        return swing == null ? null : swing.hand();
    }

    /** {@code ItemContainerContents.allItemsCopyStream()}, renamed. */
    public static java.util.stream.Stream<ItemStack> allItemsCopyStream(ItemContainerContents contents) {
        return contents.itemCopies();
    }
}
