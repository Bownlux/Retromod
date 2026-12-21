/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.fabric.transfer;

import com.mojang.serialization.Codec;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.function.Supplier;
import net.fabricmc.fabric.api.transfer.v1.context.ContainerItemContext;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidVariant;
import net.fabricmc.fabric.api.transfer.v1.item.ItemVariant;
import net.fabricmc.fabric.api.transfer.v1.item.PlayerInventoryStorage;
import net.fabricmc.fabric.api.transfer.v1.storage.Storage;
import net.fabricmc.fabric.api.transfer.v1.storage.StorageUtil;
import net.fabricmc.fabric.api.transfer.v1.storage.TransferVariant;
import net.fabricmc.fabric.api.transfer.v1.storage.base.SingleSlotStorage;
import net.fabricmc.fabric.api.transfer.v1.storage.base.SingleVariantStorage;
import net.fabricmc.fabric.api.transfer.v1.transaction.TransactionContext;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponentPatch;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.RegistryOps;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.ItemLike;
import net.minecraft.world.level.material.Fluid;

/** Fabric transfer API calls from 1.16.5 to 1.21.4 mods, answered through what 26.x Fabric API kept. */
public final class LegacyTransferCalls {

    private LegacyTransferCalls() {}

    /** {@code variant.getNbt()} and {@code copyNbt()}: a copy of the variant's custom data, or null when it has none. */
    public static CompoundTag nbt(TransferVariant<?> variant) {
        // The variant's own patch: its full components make an item variant build a stack, which 26.x refuses before a
        // world loads, and the old NBT never held the item's defaults anyway.
        CustomData data = variant.getComponentsPatch().split().added().get(DataComponents.CUSTOM_DATA);
        return data == null || data.isEmpty() ? null : data.copyTag();
    }

    /** {@code variant.hasNbt()}. */
    public static boolean hasNbt(TransferVariant<?> variant) {
        return nbt(variant) != null;
    }

    /** {@code variant.copyOrCreateNbt()}. */
    public static CompoundTag copyOrCreateNbt(TransferVariant<?> variant) {
        CompoundTag tag = nbt(variant);
        return tag != null ? tag : new CompoundTag();
    }

    /** {@code variant.nbtMatches(other)}: an empty tag and no tag differ, as they did. */
    public static boolean nbtMatches(TransferVariant<?> variant, CompoundTag other) {
        return Objects.equals(nbt(variant), other);
    }

    /** {@code variant.toNbt()}: the 1.20.1 form, the id under {@code fluid} or {@code item} and the tag under {@code tag}. */
    public static CompoundTag toNbt(TransferVariant<?> variant) {
        CompoundTag out = new CompoundTag();
        out.putString(idKey(variant), id(variant));
        CompoundTag tag = nbt(variant);
        if (tag != null) out.put("tag", tag);
        return out;
    }

    /** {@code variant.toPacket(buf)}: a blank flag, the id and the tag, which only {@code fromPacket} here reads back. */
    public static void toPacket(TransferVariant<?> variant, FriendlyByteBuf buf) {
        if (variant.isBlank()) {
            buf.writeBoolean(false);
            return;
        }
        buf.writeBoolean(true);
        buf.writeUtf(id(variant));
        CompoundTag tag = nbt(variant);
        buf.writeNbt(tag != null ? tag : new CompoundTag());
    }

    /** {@code FluidVariant.fromNbt(tag)}: an unknown fluid reads as blank, as it did. */
    public static FluidVariant fluidFromNbt(CompoundTag tag) {
        Identifier id = Identifier.tryParse(tag.getStringOr("fluid", ""));
        if (id == null || !BuiltInRegistries.FLUID.containsKey(id)) return FluidVariant.blank();
        return fluidOf(BuiltInRegistries.FLUID.getValue(id), tag.getCompound("tag").orElse(null));
    }

    /** {@code FluidVariant.fromPacket(buf)}, for a variant written by {@code toPacket} here. */
    public static FluidVariant fluidFromPacket(FriendlyByteBuf buf) {
        if (!buf.readBoolean()) return FluidVariant.blank();
        Identifier id = Identifier.tryParse(buf.readUtf());
        CompoundTag tag = buf.readNbt();
        if (id == null || !BuiltInRegistries.FLUID.containsKey(id)) return FluidVariant.blank();
        return fluidOf(BuiltInRegistries.FLUID.getValue(id), tag);
    }

    /** {@code ItemVariant.fromNbt(tag)}: an unknown item reads as blank, as it did. */
    public static ItemVariant itemFromNbt(CompoundTag tag) {
        Identifier id = Identifier.tryParse(tag.getStringOr("item", ""));
        if (id == null || !BuiltInRegistries.ITEM.containsKey(id)) return ItemVariant.blank();
        return itemOf(BuiltInRegistries.ITEM.getValue(id), tag.getCompound("tag").orElse(null));
    }

    /** {@code ItemVariant.fromPacket(buf)}, for a variant written by {@code toPacket} here. */
    public static ItemVariant itemFromPacket(FriendlyByteBuf buf) {
        if (!buf.readBoolean()) return ItemVariant.blank();
        Identifier id = Identifier.tryParse(buf.readUtf());
        CompoundTag tag = buf.readNbt();
        if (id == null || !BuiltInRegistries.ITEM.containsKey(id)) return ItemVariant.blank();
        return itemOf(BuiltInRegistries.ITEM.getValue(id), tag);
    }

    /** {@code ItemVariant.of(item, tag)}: the tag becomes the variant's custom data. */
    public static ItemVariant itemOf(ItemLike item, CompoundTag tag) {
        if (tag == null || tag.isEmpty()) return ItemVariant.of(item);
        return ItemVariant.of(item, customData(tag));
    }

    /** {@code ContainerItemContext.ofPlayerCursor(player)}: the cursor of the menu the player has open. */
    public static ContainerItemContext ofPlayerCursor(Player player) {
        return ContainerItemContext.ofPlayerCursor(player, player.containerMenu);
    }

    /** {@code PlayerInventoryStorage.getCursorStorage(player)}. */
    public static SingleSlotStorage<ItemVariant> cursorStorage(Player player) {
        return PlayerInventoryStorage.getCursorStorage(player.containerMenu);
    }

    /** {@code PlayerInventoryStorage.getCursorStorage(inventory)}. */
    public static SingleSlotStorage<ItemVariant> cursorStorage(Inventory inventory) {
        return cursorStorage(inventory.player);
    }

    /** {@code StorageUtil.findStoredResource(storage, filter, transaction)}: reading opens no transaction since 1.20.2. */
    public static <T> T findStoredResource(Storage<T> storage, Predicate<T> filter, TransactionContext transaction) {
        return StorageUtil.findStoredResource(storage, filter);
    }

    /** {@code StorageUtil.findStoredResource(storage, transaction)}. */
    public static <T> T findStoredResource(Storage<T> storage, TransactionContext transaction) {
        return StorageUtil.findStoredResource(storage);
    }

    /** {@code StorageUtil.calculateComparatorOutput(storage, transaction)}. */
    public static int comparatorOutput(Storage<?> storage, TransactionContext transaction) {
        return StorageUtil.getRedstoneSignal(storage);
    }

    /** {@code SingleVariantStorage.readNbt}: the variant under {@code variant} and the amount under {@code amount}. */
    public static <T extends TransferVariant<?>> void readNbt(SingleVariantStorage<T> storage, Codec<T> codec,
            Supplier<T> fallback, CompoundTag tag, HolderLookup.Provider registries) {
        RegistryOps<Tag> ops = registries.createSerializationContext(NbtOps.INSTANCE);
        Tag variant = tag.get("variant");
        Optional<T> read = variant == null ? Optional.empty() : codec.parse(ops, variant).result();
        storage.variant = read.orElseGet(fallback);
        storage.amount = tag.getLongOr("amount", 0L);
    }

    /** {@code SingleVariantStorage.writeNbt}, the form {@code readNbt} reads. */
    public static <T extends TransferVariant<?>> void writeNbt(SingleVariantStorage<T> storage, Codec<T> codec,
            CompoundTag tag, HolderLookup.Provider registries) {
        RegistryOps<Tag> ops = registries.createSerializationContext(NbtOps.INSTANCE);
        codec.encodeStart(ops, storage.variant).result().ifPresent(variant -> tag.put("variant", variant));
        tag.putLong("amount", storage.amount);
    }

    private static FluidVariant fluidOf(Fluid fluid, CompoundTag tag) {
        if (tag == null || tag.isEmpty()) return FluidVariant.of(fluid);
        return FluidVariant.of(fluid, customData(tag));
    }

    private static DataComponentPatch customData(CompoundTag tag) {
        return DataComponentPatch.builder().set(DataComponents.CUSTOM_DATA, CustomData.of(tag)).build();
    }

    // The 1.20.1 key names the variant kind.
    private static String idKey(TransferVariant<?> variant) {
        return variant instanceof ItemVariant ? "item" : "fluid";
    }

    private static String id(TransferVariant<?> variant) {
        if (variant instanceof ItemVariant item) return BuiltInRegistries.ITEM.getKey(item.getItem()).toString();
        Object object = variant.getObject();
        if (object instanceof Item item) return BuiltInRegistries.ITEM.getKey(item).toString();
        return object instanceof Fluid fluid ? BuiltInRegistries.FLUID.getKey(fluid).toString() : "";
    }
}
