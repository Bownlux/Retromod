/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.core;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Reads a Fabric Loader version predicate, such as {@code >=26.3 <27} or {@code ~26.3}, as a range of Minecraft versions. */
final class FabricVersionPredicate {

    private static final Pattern VERSION = Pattern.compile("^(\\d{1,9}(?:\\.\\d{1,9})*)(\\.[xX*])?(?:[-+].*)?$");
    private static final int MAX_PREDICATE_LENGTH = 256;

    /** The versions one predicate admits. A null bound is open. */
    record Bounds(String lower, boolean lowerInclusive, String upper, boolean upperInclusive) {

        static final Bounds ANY = new Bounds(null, true, null, true);

        boolean admits(String version) {
            if (lower != null) {
                int compared = RetromodVersion.compareMcVersions(version, lower);
                if (compared < 0 || (compared == 0 && !lowerInclusive)) return false;
            }
            if (upper != null) {
                int compared = RetromodVersion.compareMcVersions(version, upper);
                if (compared > 0 || (compared == 0 && !upperInclusive)) return false;
            }
            return true;
        }

        Bounds and(Bounds other) {
            Bounds result = this;
            if (other.lower != null && (result.lower == null || isNarrowerLower(other, result))) {
                result = new Bounds(other.lower, other.lowerInclusive, result.upper, result.upperInclusive);
            }
            if (other.upper != null && (result.upper == null || isNarrowerUpper(other, result))) {
                result = new Bounds(result.lower, result.lowerInclusive, other.upper, other.upperInclusive);
            }
            return result;
        }

        private static boolean isNarrowerLower(Bounds a, Bounds b) {
            int compared = RetromodVersion.compareMcVersions(a.lower, b.lower);
            return compared > 0 || (compared == 0 && !a.lowerInclusive);
        }

        private static boolean isNarrowerUpper(Bounds a, Bounds b) {
            int compared = RetromodVersion.compareMcVersions(a.upper, b.upper);
            return compared < 0 || (compared == 0 && !a.upperInclusive);
        }
    }

    private FabricVersionPredicate() {}

    /** Whether every constraint is bounded above and one admitting {@code version} starts on {@code line}'s release line. */
    static boolean admitsFromLine(List<String> constraints, String version, String line) {
        if (constraints == null || constraints.isEmpty() || version == null || line == null) return false;
        boolean admitted = false;
        for (String constraint : constraints) {
            Bounds bounds = parse(constraint);
            // An open or unreadable entry says nothing about the build, since Fabric takes any entry that matches.
            if (bounds == null || bounds.upper() == null) return false;
            // A lower bound on an older line, or none, kept its reading before release evidence existed.
            admitted |= bounds.admits(version) && bounds.lower() != null
                    && RetromodVersion.sameMinorVersion(bounds.lower(), line);
        }
        return admitted;
    }

    /** The versions a predicate admits: its space-separated terms must all match. Null when a term is unreadable. */
    static Bounds parse(String predicate) {
        if (predicate == null || predicate.isBlank() || predicate.length() > MAX_PREDICATE_LENGTH) return null;
        Bounds bounds = Bounds.ANY;
        for (String term : predicate.trim().split("\\s+")) {
            Bounds next = term(term);
            if (next == null) return null;
            bounds = bounds.and(next);
        }
        return bounds;
    }

    private static Bounds term(String term) {
        if (term.equals("*")) return Bounds.ANY;
        String operator = operator(term);
        Matcher version = VERSION.matcher(term.substring(operator.length()));
        if (!version.matches()) return null;
        String number = version.group(1);
        // A wildcard such as 26.3.x admits every version that starts with the part before it.
        if (version.group(2) != null) {
            return operator.isEmpty() || operator.equals("=")
                    ? new Bounds(number, true, bumped(number, number.split("\\.").length - 1), false) : null;
        }
        return switch (operator) {
            case ">=" -> new Bounds(number, true, null, true);
            case ">" -> new Bounds(number, false, null, true);
            case "<=" -> new Bounds(null, true, number, true);
            case "<" -> new Bounds(null, true, number, false);
            // Tilde stays below the next minor version, caret below the next major one.
            case "~" -> new Bounds(number, true, bumped(number, number.contains(".") ? 1 : 0), false);
            case "^" -> new Bounds(number, true, bumped(number, 0), false);
            default -> new Bounds(number, true, number, true);
        };
    }

    private static String operator(String term) {
        for (String operator : new String[] {">=", "<=", ">", "<", "=", "~", "^"}) {
            if (term.startsWith(operator)) return operator;
        }
        return "";
    }

    /** The version with component {@code index} raised by one and everything after it dropped. */
    private static String bumped(String number, int index) {
        String[] parts = number.split("\\.");
        StringBuilder result = new StringBuilder();
        for (int i = 0; i <= index && i < parts.length; i++) {
            if (i > 0) result.append('.');
            result.append(i == index ? String.valueOf(Integer.parseInt(parts[i]) + 1) : parts[i]);
        }
        return result.toString();
    }
}
