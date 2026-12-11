/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.loaderapi.fabric.v26.render;

import com.retromod.loaderapi.fabric.v26.HostLink;
import com.retromod.loaderapi.fabric.v26.HostLink.Member;

import java.util.List;

/** Serves a 26.1 to 26.3 mod's own calls of level render callbacks on 26.4, which gives each render phase its own context. */
public final class LegacyLevelRenderEvents {

    static final String LEVEL = "net/fabricmc/fabric/api/client/rendering/v1/level/";
    static final String EVENTS = LEVEL + "LevelRenderEvents$";
    private static final String PASS = "(L" + LEVEL + "LevelRenderPassRenderContext;)V";
    private static final String TRANSLUCENT = "(L" + LEVEL + "LevelTranslucentRenderContext;)V";

    // Every host member these helpers call, in the 26.4 shape; NewerModCallbacksTest checks each on the 26.4 surface.
    static final Member START_MAIN = Member.virtual(EVENTS + "StartMain", "startMain", PASS);
    static final Member AFTER_OPAQUE_TERRAIN = Member.virtual(EVENTS + "AfterOpaqueTerrain", "afterOpaqueTerrain", PASS);
    static final Member AFTER_SOLID_FEATURES = Member.virtual(EVENTS + "AfterSolidFeatures", "afterSolidFeatures", PASS);
    static final Member BEFORE_TRANSLUCENT_TERRAIN = Member.virtual(EVENTS + "BeforeTranslucentTerrain",
            "beforeTranslucentTerrain", TRANSLUCENT);
    static final Member AFTER_TRANSLUCENT_TERRAIN = Member.virtual(EVENTS + "AfterTranslucentTerrain",
            "afterTranslucentTerrain", TRANSLUCENT);
    static final Member AFTER_TRANSLUCENT_FEATURES = Member.virtual(EVENTS + "AfterTranslucentFeatures",
            "afterTranslucentFeatures", TRANSLUCENT);
    static final Member END_MAIN = Member.virtual(EVENTS + "EndMain", "endMain", PASS);

    static final List<Member> MEMBERS = List.of(START_MAIN, AFTER_OPAQUE_TERRAIN, AFTER_SOLID_FEATURES,
            BEFORE_TRANSLUCENT_TERRAIN, AFTER_TRANSLUCENT_TERRAIN, AFTER_TRANSLUCENT_FEATURES, END_MAIN);

    private LegacyLevelRenderEvents() {}

    /** {@code callback.startMain(context)}, called with a 26.3 context. */
    public static void startMain(Object callback, Object context) {
        call(START_MAIN, callback, context);
    }

    /** {@code callback.afterOpaqueTerrain(context)}. */
    public static void afterOpaqueTerrain(Object callback, Object context) {
        call(AFTER_OPAQUE_TERRAIN, callback, context);
    }

    /** {@code callback.afterSolidFeatures(context)}. */
    public static void afterSolidFeatures(Object callback, Object context) {
        call(AFTER_SOLID_FEATURES, callback, context);
    }

    /** {@code callback.beforeTranslucentTerrain(context)}. */
    public static void beforeTranslucentTerrain(Object callback, Object context) {
        call(BEFORE_TRANSLUCENT_TERRAIN, callback, context);
    }

    /** {@code callback.afterTranslucentTerrain(context)}. */
    public static void afterTranslucentTerrain(Object callback, Object context) {
        call(AFTER_TRANSLUCENT_TERRAIN, callback, context);
    }

    /** {@code callback.afterTranslucentFeatures(context)}. */
    public static void afterTranslucentFeatures(Object callback, Object context) {
        call(AFTER_TRANSLUCENT_FEATURES, callback, context);
    }

    /** {@code callback.endMain(context)}. */
    public static void endMain(Object callback, Object context) {
        call(END_MAIN, callback, context);
    }

    // Fabric API passes one context object that is every phase's context, so the host method takes it as it is.
    private static void call(Member member, Object callback, Object context) {
        try {
            HostLink.require(member).invoke(callback, context);
        } catch (RuntimeException | Error e) {
            throw e;
        } catch (Throwable t) {
            throw new IllegalStateException(t);
        }
    }
}
