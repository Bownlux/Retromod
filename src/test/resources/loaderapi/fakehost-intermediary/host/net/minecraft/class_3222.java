package net.minecraft;

import net.minecraft.server.MinecraftServer;

/** ServerPlayerEntity as 1.21.1 shapes it: a public server field beside its level. */
public class class_3222 {
    public class_3244 field_13987;
    public final MinecraftServer field_13995;
    private final class_3218 level;

    public class_3222(MinecraftServer server) {
        this.field_13995 = server;
        this.level = new class_3218(server);
    }

    public class_3218 method_51469() { return level; }
}
