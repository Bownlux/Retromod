/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.core;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Supplier;

/** The indexed library mods a jar declares as required, whose classes a check of that jar may read. */
public final class RequiredLibraries {

    /** No library index, as on a path that indexes none: no class is read and no library is reported missing. */
    public static final RequiredLibraries NONE = new RequiredLibraries(SyntheticLibraries.NONE, Set.of(), Set::of);

    private final SyntheticLibraries index;
    private final Set<String> required;
    // The mod ids of the jars the declaring jar bundles, read only when a missing library is asked for.
    private final Supplier<Set<String>> bundledIds;
    private Set<String> bundled;

    private RequiredLibraries(SyntheticLibraries index, Set<String> required, Supplier<Set<String>> bundledIds) {
        this.index = index;
        this.required = required;
        this.bundledIds = bundledIds;
    }

    /** The libraries in {@code index} that {@code required} names, for a jar that bundles none. */
    public static RequiredLibraries of(SyntheticLibraries index, Set<String> required) {
        if (index == null || index.indexesNothing() || required == null) return NONE;
        return new RequiredLibraries(index, Collections.unmodifiableSet(new LinkedHashSet<>(required)), Set::of);
    }

    /** The libraries in {@code index} that the original metadata of {@code modJar} declares as required. */
    public static RequiredLibraries of(SyntheticLibraries index, Path modJar) {
        if (index == null || index.indexesNothing()) return NONE;
        return new RequiredLibraries(index, DeclaredMods.ofJar(modJar).required(), () -> DeclaredMods.bundledIds(modJar));
    }

    /** As above, for a jar held in memory, such as one bundled in the mod's jar. */
    public static RequiredLibraries ofJarBytes(SyntheticLibraries index, byte[] jar) {
        if (index == null || index.indexesNothing()) return NONE;
        return new RequiredLibraries(index, DeclaredMods.ofJar(jar).required(), () -> DeclaredMods.bundledIds(jar));
    }

    /** These requirements without the mods in {@code loadedWithIt}, read only when some are required. */
    public RequiredLibraries without(Supplier<Set<String>> loadedWithIt) {
        if (required.isEmpty()) return this;
        Set<String> kept = new LinkedHashSet<>(required);
        kept.removeAll(loadedWithIt.get());
        return new RequiredLibraries(index, Collections.unmodifiableSet(kept), bundledIds);
    }

    /** The required library mod whose indexed jar defines the class, or null when none does. */
    public String modShipping(String internalName) {
        if (required.isEmpty()) return null;
        for (String modId : index.modIdsDefining(internalName)) {
            if (required.contains(modId)) return modId;
        }
        return null;
    }

    /** The class as that required library's indexed jar holds it, or null. */
    public byte[] classBytes(String internalName) {
        return modShipping(internalName) == null ? null : index.classBytes(internalName);
    }

    /** The required library mods that no indexed jar names or provides and the jar does not bundle, in metadata order. */
    public List<String> missing() {
        List<String> missing = new ArrayList<>();
        for (String modId : required) {
            // A library the jar bundles loads with it, though Retromod reads no class from it here.
            if (!index.providesMod(modId) && !bundled().contains(modId)) missing.add(modId);
        }
        return missing;
    }

    /** The required library mods an indexed jar names or provides, whose classes a check reads, in metadata order. */
    public List<String> indexed() {
        List<String> indexed = new ArrayList<>();
        for (String modId : required) {
            if (index.providesMod(modId)) indexed.add(modId);
        }
        return indexed;
    }

    private synchronized Set<String> bundled() {
        if (bundled == null) bundled = bundledIds.get();
        return bundled;
    }
}
