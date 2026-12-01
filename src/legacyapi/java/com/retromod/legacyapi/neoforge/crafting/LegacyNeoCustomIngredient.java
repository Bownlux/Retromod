/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.neoforge.crafting;

import com.google.gson.JsonElement;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;
import net.minecraft.core.Holder;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.common.crafting.ICustomIngredient;
import net.neoforged.neoforge.common.crafting.IngredientType;

/** The base an old Forge ingredient extends on NeoForge, where Ingredient is final: one of NeoForge's custom ingredients. */
public abstract class LegacyNeoCustomIngredient implements ICustomIngredient {

    private final List<LegacyNeoIngredientValue> values;
    private ItemStack[] stacks;

    protected LegacyNeoCustomIngredient() {
        this(Stream.empty());
    }

    /** Forge's {@code AbstractIngredient(values)} and the old {@code Ingredient(values)}: the stacks it lists by default. */
    protected LegacyNeoCustomIngredient(Stream<? extends LegacyNeoIngredientValue> values) {
        this.values = List.copyOf(values.toList());
    }

    /** The old ingredient's stacks, from its values; an old subclass that lists its own overrides this. */
    public ItemStack[] getItems() {
        if (stacks == null) {
            stacks = values.stream().flatMap(value -> value.getItems().stream()).toArray(ItemStack[]::new);
        }
        return stacks;
    }

    /** The old ingredient's match: the same item as one of its stacks, or an empty stack when it lists none. */
    @Override
    public boolean test(ItemStack stack) {
        if (stack == null) return false;
        ItemStack[] listed = getItems();
        if (listed.length == 0) return stack.isEmpty();
        Item item = stack.getItem();
        return Arrays.stream(listed).anyMatch(candidate -> candidate.getItem() == item);
    }

    /** NeoForge's item list, which its recipe book and displays show, from the old stacks. */
    @Override
    public Stream<Holder<Item>> items() {
        return Arrays.stream(getItems()).map(stack -> (Holder<Item>) stack.getItem().builtInRegistryHolder()).distinct();
    }

    /** Forge's custom ingredients tested each stack themselves, which NeoForge calls not simple. */
    @Override
    public boolean isSimple() {
        return false;
    }

    /** The NeoForge ingredient type Retromod registered for this ingredient's old serializer. */
    @Override
    public IngredientType<?> getType() {
        IngredientType<?> type = LegacyNeoIngredientSerializers.type(getSerializer());
        if (type == null) {
            throw new IllegalStateException("Retromod has no NeoForge ingredient type for " + getClass().getName()
                    + ", because its old serializer was not registered while NeoForge registered ingredient types");
        }
        return type;
    }

    /** Forge's {@code getSerializer()}, which an old ingredient overrides with the serializer it registered. */
    public LegacyNeoIngredientSerializer<?> getSerializer() {
        return null;
    }

    /** The old {@code toJson()}, which an old ingredient overrides; the ingredient type's codec writes what it answers. */
    public JsonElement toJson() {
        return null;
    }

    /** Forge's {@code invalidate()}, which Moonlight calls after tags reload: the stacks are listed again when next asked. */
    public void invalidate() {
        stacks = null;
    }

    /** The old {@code isEmpty()}: whether it lists no stacks. */
    public boolean isEmpty() {
        return getItems().length == 0;
    }
}
