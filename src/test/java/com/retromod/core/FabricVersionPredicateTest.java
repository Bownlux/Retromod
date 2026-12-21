/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.core;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Fabric Loader predicates read as ranges of Minecraft versions, in the shapes 26.3 mods declare. */
class FabricVersionPredicateTest {

    @Test
    @DisplayName("finite predicates from 26.3's line that admit 26.4")
    void finitePredicatesFrom263Admitting264() {
        for (String predicate : List.of(">=26.3 <27", ">=26.3-alpha.1 <27", ">=26.3 <=26.4", "^26.3",
                ">=26.3 <99.99.99", ">=26.3.1 <27")) {
            assertTrue(admits(predicate), predicate);
        }
    }

    @Test
    @DisplayName("finite predicates that admit 26.4 but start on another line, or have no lower bound")
    void predicatesFromOtherLines() {
        for (String predicate : List.of(">26.2 <27", ">=1.17 <=26.4.9", "26.4", "=26.4", "~26.4", "26.4.x", "<27",
                ">=26.4 <26.5")) {
            assertFalse(admits(predicate), predicate);
        }
    }

    @Test
    @DisplayName("predicates that stop below 26.4")
    void predicatesBelow264() {
        for (String predicate : List.of("~26.3", "~26.3-", "26.3.x", ">=26.3 <26.4", ">=26.3.0 <26.4.0-0", "26.3",
                ">26.2 <26.4", ">=26.3 <26.3.1")) {
            assertFalse(admits(predicate), predicate);
        }
    }

    @Test
    @DisplayName("open or unreadable predicates never count as finite")
    void openOrUnreadable() {
        for (String predicate : List.of(">=26.3", "*", ">26.2.999", ">=26.3-", "banana", ">=x")) {
            assertFalse(admits(predicate), predicate);
        }
        assertNull(FabricVersionPredicate.parse("banana"));
        assertFalse(FabricVersionPredicate.admitsFromLine(List.of(), "26.4", "26.3"));
    }

    @Test
    @DisplayName("a list counts when its entry admitting 26.4 starts on 26.3's line and every entry is finite")
    void lists() {
        assertTrue(FabricVersionPredicate.admitsFromLine(List.of("~26.2", ">=26.3 <27"), "26.4", "26.3"));
        assertFalse(FabricVersionPredicate.admitsFromLine(List.of("~26.3", "~26.4"), "26.4", "26.3"));
        assertFalse(FabricVersionPredicate.admitsFromLine(List.of("~26.3", ">=26.4"), "26.4", "26.3"));
        assertFalse(FabricVersionPredicate.admitsFromLine(List.of("~26.2", "~26.3"), "26.4", "26.3"));
    }

    private static boolean admits(String predicate) {
        return FabricVersionPredicate.admitsFromLine(List.of(predicate), "26.4", "26.3");
    }
}
