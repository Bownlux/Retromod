/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.loaderapi.fabric.v26.net;

import com.retromod.loaderapi.fabric.v26.HostLink;
import com.retromod.loaderapi.fabric.v26.HostLink.Member;

/** Calls an old {@code ServerLoginConnectionEvents.QueryStart} the way 26.x shapes it, with a login packet sender. */
public final class LegacyLoginQueries {

    private static final String API = "net/fabricmc/fabric/api/networking/v1/";
    static final Member ON_LOGIN_START = Member.virtual(API + "ServerLoginConnectionEvents$QueryStart", "onLoginStart",
            "(Lnet/minecraft/server/network/ServerLoginPacketListenerImpl;Lnet/minecraft/server/MinecraftServer;L" + API
                    + "LoginPacketSender;L" + API + "ServerLoginNetworking$LoginSynchronizer;)V");

    private LegacyLoginQueries() {}

    /** A mod that fires the callback itself passes the sender it got, which during login is always a login sender. */
    public static void onLoginStart(Object callback, Object handler, Object server, Object sender, Object synchronizer) {
        try {
            HostLink.require(ON_LOGIN_START).invoke(callback, handler, server, sender, synchronizer);
        } catch (RuntimeException | Error e) {
            throw e;
        } catch (Throwable e) {
            throw new IllegalStateException("An old login query callback failed: " + callback, e);
        }
    }
}
