/*
 * Retromod Test Mod
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testmod.tests;

import com.retromod.testmod.Test;
import com.retromod.testmod.TestResult;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.Version;
import net.fabricmc.loader.api.VersionParsingException;
import net.minecraft.class_8662;
import net.minecraft.text.Text;

/** #451: Item Interactions builds its video settings button with the icon button builder's old public constructor. */
public final class Test101IconButtonBuilder implements Test {

    @Override
    public String description() {
        return "#451 an icon button builder made with its old public constructor";
    }

    @Override
    public TestResult run() {
        try {
            return Builder.make() != null ? TestResult.success() : TestResult.fail("the builder was null");
        } catch (NoClassDefFoundError e) {
            // Icon buttons came in 1.20.2, so only an older host may lack the class.
            if (hostBefore("1.20.2")) return TestResult.success();
            return TestResult.fail("NoClassDefFoundError: " + e.getMessage());
        } catch (LinkageError e) {
            // 26.2 made the constructor private: IllegalAccessError unless Retromod builds it through SpriteIconButton.builder.
            return TestResult.fail(e.getClass().getSimpleName() + ": " + e.getMessage());
        }
    }

    /** Whether the running Minecraft is older than {@code version}. */
    static boolean hostBefore(String version) {
        try {
            Version host = FabricLoader.getInstance().getModContainer("minecraft").orElseThrow().getMetadata().getVersion();
            return host.compareTo(Version.parse(version)) < 0;
        } catch (VersionParsingException | RuntimeException unreadable) {
            return false;
        }
    }

    /** Holds the call, so a host without the class fails this case instead of loading the suite. */
    private static final class Builder {
        static Object make() {
            return new class_8662.class_8663(Text.literal("Item interactions mod settings"), button -> {}, true);
        }
    }
}
