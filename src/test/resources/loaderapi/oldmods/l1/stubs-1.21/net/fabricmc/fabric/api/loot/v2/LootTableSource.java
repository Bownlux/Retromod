package net.fabricmc.fabric.api.loot.v2;

public enum LootTableSource {
    VANILLA, MOD, DATA_PACK, REPLACED;

    public boolean isBuiltin() {
        throw new AssertionError("compile-only");
    }
}
