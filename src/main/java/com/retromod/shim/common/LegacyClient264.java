/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.RetromodTransformer;

/** Old client command, debug screen and key conversion calls on 26.4's client shapes. */
final class LegacyClient264 {

    private LegacyClient264() {}

    static void register(RetromodTransformer t) {
        registerClientCommands(t);
        registerDebugEntries(t);
        registerDebugGroups(t);
        registerCryptMoves(t);
    }

    // 26.4 keeps the client's command tree in a suggestion box and renamed the signature check. Retromod's rebuilt
    // sendUnsignedCommand and old mods still call the 26.3 members.
    private static void registerClientCommands(RetromodTransformer t) {
        String listener = "net/minecraft/client/multiplayer/ClientPacketListener";
        String commands = RebuiltApiClasses.ROOT + "minecraft/client/multiplayer/LegacyClientCommands";
        RebuiltApiClasses.registerTree(t, commands);
        t.registerMethodRedirect(listener, "getCommands", "()Lcom/mojang/brigadier/CommandDispatcher;", commands, "getCommands",
                "(L" + listener + ";)Lcom/mojang/brigadier/CommandDispatcher;", true);
        // The field the getter read; a mixin's shadow of it reads the same dispatcher through the same getter.
        t.registerTypedFieldStaticBridge(listener, "commands", "Lcom/mojang/brigadier/CommandDispatcher;", commands, "getCommands",
                "(L" + listener + ";)Lcom/mojang/brigadier/CommandDispatcher;", null, null);
        // The getter returns the client's suggestion context as its new interface, so the call casts it back.
        t.registerMethodRedirect(listener, "getSuggestionsProvider", "()Lnet/minecraft/client/multiplayer/ClientSuggestionProvider;",
                listener, "getSuggestionsProvider", "()Lnet/minecraft/commands/suggestions/SuggestionContext;");
        String signable = "net/minecraft/network/chat/SignableCommand";
        String parsed = "(Lcom/mojang/brigadier/ParseResults;)Z";
        t.registerMethodRedirect(signable, "hasSignableArguments", parsed, signable, "requiresSignature", parsed);
    }

    // Debug screen entries became a registry named by key. Old calls and constants still use the entry's id.
    private static void registerDebugEntries(RetromodTransformer t) {
        String debug = RebuiltApiClasses.ROOT + "minecraft/client/gui/components/debug/LegacyDebugEntries";
        RebuiltApiClasses.registerTree(t, debug);
        String list = "net/minecraft/client/gui/components/debug/DebugScreenEntryList";
        String id = "Lnet/minecraft/resources/Identifier;";
        for (String call : new String[] {"isCurrentlyEnabled", "toggleStatus"}) {
            t.registerMethodRedirect(list, call, "(" + id + ")Z", debug, call, "(L" + list + ";" + id + ")Z", true);
        }
        String status = "Lnet/minecraft/client/gui/components/debug/DebugScreenEntryStatus;";
        t.registerMethodRedirect(list, "setStatus", "(" + id + status + ")V", debug, "setStatus",
                "(L" + list + ";" + id + status + ")V", true);
        // An old registration goes into 26.4's client registry under its id, which the old call returned.
        String entries = "net/minecraft/client/gui/components/debug/DebugScreenEntries";
        String entry = "Lnet/minecraft/client/gui/components/debug/DebugScreenEntry;";
        for (String name : new String[] {"Ljava/lang/String;", id}) {
            String register = "(" + name + entry + ")" + id;
            t.registerMethodRedirect(entries, "register", register, debug, "register", register);
        }
        // A mod's read of any entry constant takes the key's id. Retromod's own hitbox switch reads ENTITY_HITBOXES
        // through a stand-in, the one field bridge its rebuilt classes take.
        t.registerStaticFieldTypeDrift(entries, id, "Lnet/minecraft/resources/ResourceKey;", debug, "id",
                "(Lnet/minecraft/resources/ResourceKey;)" + id);
        t.registerStandInStaticFieldBridge(entries, "ENTITY_HITBOXES", debug, "entityHitboxes", "()" + id);
    }

    // Crypt's key conversions moved unchanged to SigningCryptoUtils, read from the 26.3 and 26.4 jars.
    private static void registerCryptMoves(RetromodTransformer t) {
        String[][] conversions = {
            {"byteToPublicKey", "([B)Ljava/security/PublicKey;"},
            {"stringToRsaPublicKey", "(Ljava/lang/String;)Ljava/security/PublicKey;"},
            {"rsaPublicKeyToString", "(Ljava/security/PublicKey;)Ljava/lang/String;"},
            {"stringToPemRsaPrivateKey", "(Ljava/lang/String;)Ljava/security/PrivateKey;"},
            {"pemRsaPrivateKeyToString", "(Ljava/security/PrivateKey;)Ljava/lang/String;"},
        };
        for (String[] conversion : conversions) {
            t.registerMethodRedirect("net/minecraft/util/Crypt", conversion[0], conversion[1],
                    "net/minecraft/util/crypto/SigningCryptoUtils", conversion[0], conversion[1]);
        }
    }

    // 26.4's debug screen names a group object where 26.3 named an id; each old id keeps one titleless group, and a plain
    // line goes to the titleless misc group, where 26.4 moved its own.
    private static void registerDebugGroups(RetromodTransformer t) {
        String groups = RebuiltApiClasses.ROOT + "minecraft/client/gui/components/debug/LegacyDebugGroups";
        RebuiltApiClasses.registerTree(t, groups);
        String displayer = "net/minecraft/client/gui/components/debug/DebugScreenDisplayer";
        String id = "Lnet/minecraft/resources/Identifier;";
        for (String lines : new String[] {"Ljava/util/Collection;", "Ljava/lang/String;"}) {
            t.registerMethodRedirect(displayer, "addToGroup", "(" + id + lines + ")V", groups, "addToGroup",
                    "(L" + displayer + ";" + id + lines + ")V", true);
        }
        t.registerMethodRedirect(displayer, "addLine", "(Ljava/lang/String;)V", groups, "addLine",
                "(L" + displayer + ";Ljava/lang/String;)V", true);
    }
}
