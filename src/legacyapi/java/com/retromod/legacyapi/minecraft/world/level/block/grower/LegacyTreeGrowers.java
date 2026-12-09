/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.world.level.block.grower;

import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.random.WeightedList;
import net.minecraft.world.level.block.grower.TreeGrower;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.Optional;

/** The tree grower constructors 26.3 and 26.4 replaced: optional feature keys up to 26.2, and 26.3's named weighted lists. */
public final class LegacyTreeGrowers {

    // A secondary tree replaced the main one with the given chance; whole weights out of this total keep that chance.
    private static final int TOTAL_WEIGHT = 1000;
    private static final String NO_TREE_NAMESPACE = "retromod";
    private static final String NO_TREE_PATH = "legacy_tree_grower_no_tree";
    // 26.4 took the name out of the constructor, so the host's own one is found once and always takes the name first.
    private static final MethodHandle CONSTRUCTOR = hostConstructor();

    private LegacyTreeGrowers() {}

    /** {@code new TreeGrower(name, megaTree, tree, flowers)}. */
    public static TreeGrower create(String name, Optional<ResourceKey<?>> megaTree, Optional<ResourceKey<?>> tree,
            Optional<ResourceKey<?>> flowers) {
        return create(name, 0F, megaTree, Optional.empty(), tree, Optional.empty(), flowers, Optional.empty());
    }

    /** {@code new TreeGrower(name, secondaryChance, megaTree, secondaryMegaTree, tree, secondaryTree, flowers, secondaryFlowers)}. */
    public static TreeGrower create(String name, float secondaryChance, Optional<ResourceKey<?>> megaTree,
            Optional<ResourceKey<?>> secondaryMegaTree, Optional<ResourceKey<?>> tree, Optional<ResourceKey<?>> secondaryTree,
            Optional<ResourceKey<?>> flowers, Optional<ResourceKey<?>> secondaryFlowers) {
        int secondary = Math.round(Math.max(0F, Math.min(1F, secondaryChance)) * TOTAL_WEIGHT);
        // The tree checked for room before growing is the one the sapling grows most, as the old grower's was.
        ResourceKey<?> shortest = tree.orElse(flowers.orElse(megaTree.orElse(null)));
        return create(name, list(tree, secondaryTree, secondary), list(megaTree, secondaryMegaTree, secondary),
                list(flowers, secondaryFlowers, secondary), shortest);
    }

    /** 26.3's {@code new TreeGrower(name, trees, megaTrees, flowerTrees, shortestTreeType)}; a 26.4 grower has no name. */
    public static TreeGrower create(String name, WeightedList<ResourceKey<?>> trees, WeightedList<ResourceKey<?>> megaTrees,
            WeightedList<ResourceKey<?>> flowerTrees, ResourceKey<?> shortestTreeType) {
        try {
            return (TreeGrower) CONSTRUCTOR.invoke(name, trees, megaTrees, flowerTrees, shortestTreeType);
        } catch (RuntimeException | Error e) {
            throw e;
        } catch (Throwable e) {
            throw new IllegalStateException("Could not build the tree grower " + name, e);
        }
    }

    private static MethodHandle hostConstructor() {
        MethodType lists = MethodType.methodType(void.class, WeightedList.class, WeightedList.class, WeightedList.class,
                ResourceKey.class);
        MethodType named = lists.insertParameterTypes(0, String.class);
        MethodHandles.Lookup lookup = MethodHandles.lookup();
        try {
            if (hasConstructor(named)) return lookup.findConstructor(TreeGrower.class, named);
            // 26.4 and newer take the same lists without the name, which the handle then ignores.
            return MethodHandles.dropArguments(lookup.findConstructor(TreeGrower.class, lists), 0, String.class);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("This Minecraft version builds tree growers in a way Retromod does not know, "
                    + "so an old mod's saplings cannot be created. Report this with the Retromod and Minecraft versions.", e);
        }
    }

    private static boolean hasConstructor(MethodType type) {
        try {
            TreeGrower.class.getConstructor(type.parameterArray());
            return true;
        } catch (NoSuchMethodException e) {
            return false;
        }
    }

    /**
     * The main key weighted against the secondary one; a zero-weight key is left out. When only the secondary is
     * set, the old grower grew nothing on the rolls the secondary lost, so those rolls name a feature that does not
     * exist, which 26.3 grows as nothing.
     */
    private static WeightedList<ResourceKey<?>> list(Optional<ResourceKey<?>> main, Optional<ResourceKey<?>> secondary,
            int secondaryWeight) {
        WeightedList.Builder<ResourceKey<?>> builder = WeightedList.builder();
        int mainWeight = secondary.isPresent() ? TOTAL_WEIGHT - secondaryWeight : TOTAL_WEIGHT;
        Optional<ResourceKey<?>> mainOrNothing = main.isPresent() ? main : secondary.map(LegacyTreeGrowers::noTree);
        if (mainOrNothing.isPresent() && mainWeight > 0) builder.add(mainOrNothing.get(), mainWeight);
        if (secondary.isPresent() && secondaryWeight > 0) builder.add(secondary.get(), secondaryWeight);
        return builder.build();
    }

    /** A key in the same registry as {@code sibling} that no feature uses. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static ResourceKey<?> noTree(ResourceKey<?> sibling) {
        return ResourceKey.create((ResourceKey) sibling.registryKey(), Identifier.fromNamespaceAndPath(NO_TREE_NAMESPACE, NO_TREE_PATH));
    }
}
