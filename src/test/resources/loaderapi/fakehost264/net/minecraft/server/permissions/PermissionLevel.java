package net.minecraft.server.permissions;

public enum PermissionLevel {
    ALL, MODERATORS, GAMEMASTERS, ADMINS, OWNERS;
    public static PermissionLevel byId(int id) { return values()[id]; }
    public int id() { return ordinal(); }
}
