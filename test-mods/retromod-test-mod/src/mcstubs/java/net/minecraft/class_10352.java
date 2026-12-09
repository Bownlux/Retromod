/*
 * Retromod Test Mod
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package net.minecraft;

import net.minecraft.loot.context.LootContextParameter;
import net.minecraft.loot.context.LootContextType;

/**
 * Compile-time stand-in for 1.21.11's {@code ContextMap}, under its intermediary name. 1.20.1's loot
 * context parameter and type carry the ids 1.21.2 gave ContextKey and ContextKeySet. It is not
 * packaged, so the test mod's calls keep the names a 1.21.11 Fabric mod carries.
 */
public final class class_10352 {

    /** {@code getOptional(key)}. */
    public <T> T method_64968(LootContextParameter<T> key) {
        throw new AssertionError("compile-time stand-in");
    }

    /** {@code ContextMap.Builder}. */
    public static final class class_10353 {

        public class_10353() {
            throw new AssertionError("compile-time stand-in");
        }

        /** {@code withParameter(key, value)}. */
        public <T> class_10353 method_64970(LootContextParameter<T> key, T value) {
            throw new AssertionError("compile-time stand-in");
        }

        /** {@code withOptionalParameter(key, value)}. */
        public <T> class_10353 method_64973(LootContextParameter<T> key, T value) {
            throw new AssertionError("compile-time stand-in");
        }

        /** {@code getParameter(key)}. */
        public <T> T method_64969(LootContextParameter<T> key) {
            throw new AssertionError("compile-time stand-in");
        }

        /** {@code create(keySet)}. */
        public class_10352 method_64971(LootContextType keySet) {
            throw new AssertionError("compile-time stand-in");
        }
    }
}
