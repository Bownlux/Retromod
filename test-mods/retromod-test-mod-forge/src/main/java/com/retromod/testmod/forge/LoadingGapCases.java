/*
 * Retromod Test Mod (Forge)
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testmod.forge;

import net.minecraft.core.RegistryAccess;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.inventory.CraftingContainer;
import net.minecraft.world.item.DyeableLeatherItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingBookCategory;
import net.minecraft.world.item.crafting.CustomRecipe;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.ForgeRegistry;
import net.minecraftforge.registries.RegisterEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** What Farmer's Delight and Alex's Mobs call on the way to loading: a registry alias, a compound ingredient, a custom recipe, dye color. */
final class LoadingGapCases {

    private static final Logger LOG = LoggerFactory.getLogger("Retromod-Test-Forge");
    private static final String PREFIX = "[Retromod-Test-Forge]";
    private static final ResourceLocation OLD_STONE = new ResourceLocation("retromod_test_mod_forge", "old_stone");

    private LoadingGapCases() {}

    static void register(IEventBus modBus, boolean compoundIngredients) {
        modBus.addListener(LoadingGapCases::addAlias);
        MinecraftForge.EVENT_BUS.addListener((ServerStartedEvent event) -> check(compoundIngredients));
    }

    /** Farmer's Delight renames old blocks with an alias on Forge's concrete registry while blocks register. */
    private static void addAlias(RegisterEvent event) {
        if (!event.getRegistryKey().equals(ForgeRegistries.Keys.BLOCKS)) return;
        try {
            ((ForgeRegistry<?>) ForgeRegistries.BLOCKS).addAlias(OLD_STONE, new ResourceLocation("minecraft", "stone"));
        } catch (Throwable t) {
            LOG.info("{} ForgeRegistry.addAlias while blocks register: fail: {}: {}", PREFIX, t.getClass().getSimpleName(), t.getMessage());
        }
    }

    private static void check(boolean compoundIngredients) {
        LOG.info("{} a block alias added through ForgeRegistry.addAlias resolves (server started): {}", PREFIX,
                result(() -> ForgeRegistries.BLOCKS.getValue(OLD_STONE) == Blocks.STONE ? "success" : "fail: the alias does not resolve"));
        LOG.info("{} a CompoundIngredient subclass matches its children's items (server started): {}", PREFIX,
                compoundIngredients ? result(LoadingGapCompound::matches) : "skipped: this host has no rebuilt ingredients");
        LOG.info("{} a 1.20.1 CustomRecipe subclass builds from its id and category (server started): {}", PREFIX,
                result(() -> new SpecialRecipe(new ResourceLocation("retromod_test_mod_forge", "special")).category()
                        == CraftingBookCategory.MISC ? "success" : "fail: wrong category"));
        LOG.info("{} DyeableLeatherItem sets and reads a stack's color (server started): {}", PREFIX, result(LoadingGapCases::dye));
    }

    private static String dye() {
        DyeableLeatherItem dyeable = new DyeableLeatherItem() {
        };
        ItemStack stack = new ItemStack(Items.LEATHER_CHESTPLATE);
        dyeable.setColor(stack, 0x123456);
        return dyeable.hasCustomColor(stack) && dyeable.getColor(stack) == 0x123456 ? "success" : "fail: wrong color";
    }

    private static String result(java.util.concurrent.Callable<String> check) {
        try {
            return check.call();
        } catch (Throwable t) {
            return "fail: " + t.getClass().getSimpleName() + ": " + t.getMessage();
        }
    }

    /** A 1.20.1 special recipe, whose constructor took the recipe id. */
    static final class SpecialRecipe extends CustomRecipe {
        SpecialRecipe(ResourceLocation id) {
            super(id, CraftingBookCategory.MISC);
        }

        @Override
        public boolean matches(CraftingContainer container, Level level) {
            return false;
        }

        @Override
        public ItemStack assemble(CraftingContainer container, RegistryAccess access) {
            return ItemStack.EMPTY;
        }

        @Override
        public boolean canCraftInDimensions(int width, int height) {
            return true;
        }

        @Override
        public RecipeSerializer<?> getSerializer() {
            return RecipeSerializer.SHIELD_DECORATION;
        }
    }
}
