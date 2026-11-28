/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.resources;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.retromod.util.RetromodLog;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Map;
import java.util.Set;

/** Renames a Forge mod's model keys and model loader ids to the names NeoForge reads. */
final class ForgeModelNames implements ModResourceConverter {

    private static final Logger LOGGER = LoggerFactory.getLogger("Retromod-Resources");

    /**
     * NeoForge's own line, which reads {@code neoforge_data} and refuses a model with {@code forge_data} (checked in the
     * 1.20.2, 1.20.4 and 21.1 patches). Its 1.20.1 build is a Forge fork that still reads Forge's names.
     */
    static final String FIRST_NEOFORGE_MODEL_HOST = ForgeDataNamespaceMigrator.FIRST_NEOFORGE_NAMES_HOST;
    /** 1.21.4 moved item models to item definitions; NeoForge 21.11 registers no item layer, element or per-view loader. */
    static final String FIRST_ITEM_DEFINITION_HOST = "1.21.4";

    static final String OLD_DATA = "forge_data";
    static final String NEW_DATA = "neoforge_data";
    /** Loaders every NeoForge host registers under its own namespace (checked on 21.1, 21.11 and 26.3). */
    static final Set<String> LOADERS = Set.of("composite", "empty", "fluid_container", "obj");
    /** Item model loaders NeoForge registers until 1.21.4; later the item definition step reads the Forge ones. */
    static final Set<String> ITEM_MODEL_LOADERS = Set.of("elements", "item_layers", "separate_transforms");

    @Override
    public String name() {
        return "Forge model names on NeoForge";
    }

    @Override
    public boolean appliesTo(MigrationContext context) {
        return context.sourceLoader() == MigrationContext.Loader.FORGE
                && context.targetLoader() == MigrationContext.Loader.NEOFORGE
                && context.targetAtLeast(FIRST_NEOFORGE_MODEL_HOST);
    }

    @Override
    public int apply(ResourceTree tree, MigrationContext context) throws java.io.IOException {
        boolean itemLoaders = !context.targetAtLeast(FIRST_ITEM_DEFINITION_HOST);
        int changed = 0;
        for (String name : ModModels.modelFiles(tree.names(), context.ownNamespaces())) {
            JsonObject model = ModModels.read(tree, name);
            if (model == null || !rename(model, itemLoaders)) continue;
            ModModels.write(tree, name, model);
            changed++;
        }
        if (changed > 0) {
            LOGGER.debug(RetromodLog.DETAIL, "Renamed Forge model keys or loaders in {} model(s) for NeoForge {}", changed,
                    context.targetMcVersion());
        }
        return changed;
    }

    /**
     * Renames {@code forge_data} and {@code forge:} loader ids anywhere in the model, which covers its elements, their
     * faces, and the child models of a composite model. Returns whether anything changed.
     */
    static boolean rename(JsonElement value, boolean itemLoaders) {
        if (value.isJsonArray()) {
            boolean changed = false;
            for (JsonElement item : value.getAsJsonArray()) changed |= rename(item, itemLoaders);
            return changed;
        }
        if (!value.isJsonObject()) return false;
        JsonObject object = value.getAsJsonObject();
        boolean changed = false;
        // A model that already has both keeps the new one, as NeoForge would read it.
        if (object.has(OLD_DATA)) {
            JsonElement data = object.remove(OLD_DATA);
            if (!object.has(NEW_DATA)) object.add(NEW_DATA, data);
            changed = true;
        }
        JsonElement loader = object.get("loader");
        if (loader != null && loader.isJsonPrimitive() && loader.getAsJsonPrimitive().isString()) {
            String renamed = renamedLoader(loader.getAsString(), itemLoaders);
            if (renamed != null) {
                object.addProperty("loader", renamed);
                changed = true;
            }
        }
        for (Map.Entry<String, JsonElement> entry : object.entrySet()) changed |= rename(entry.getValue(), itemLoaders);
        return changed;
    }

    private static String renamedLoader(String loader, boolean itemLoaders) {
        if (!loader.startsWith("forge:")) return null;
        String path = loader.substring("forge:".length());
        boolean known = LOADERS.contains(path) || itemLoaders && ITEM_MODEL_LOADERS.contains(path);
        return known ? "neoforge:" + path : null;
    }
}
