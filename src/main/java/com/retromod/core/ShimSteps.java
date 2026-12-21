/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. MIT License.
 */
package com.retromod.core;

import com.retromod.embedder.ModVersionInfo;
import com.retromod.shim.ShimRegistry;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;

/** Records which version shim step registered each redirect, so a mod takes only the steps its own chain holds. */
public final class ShimSteps {

    /** One version shim's step: the loader whose chain holds it and the Minecraft version it reaches. */
    public record Step(String loader, String target) {}

    // What a registration scope for every mod records: a pass, an API shim or what an entry point adds after its shims.
    private static final Step EVERY_MOD = new Step("every mod", "");
    // The target of a pass a step runs for every mod of its loader: newer than any Minecraft version.
    private static final String EVERY_VERSION = "9999";

    /** Ends a registration scope and restores the one around it. */
    public interface Scope extends AutoCloseable {
        @Override
        void close();
    }

    // The scope registering on this thread: a step, EVERY_MOD, or none outside any registration scope.
    private final ThreadLocal<Step> registering = new ThreadLocal<>();
    private final Supplier<String> modVersion;
    private final Supplier<Path> modJar;
    // Worked out once per mod and registration set: which loader's chain it takes and from which version.
    private final Map<ModKey, ModRule> rules = new ConcurrentHashMap<>();
    // The rule each thread read last, since a class pass asks about the same mod many times.
    private final ThreadLocal<ModRule> lastRule = new ThreadLocal<>();
    private volatile int epoch;

    ShimSteps(Supplier<String> modVersion, Supplier<Path> modJar) {
        this.modVersion = modVersion;
        this.modJar = modJar;
    }

    /** Marks what {@code shim} registers until the scope closes; an API shim's registrations reach every mod. */
    public Scope step(VersionShim shim) {
        if (shim == null || shim instanceof AuxiliaryVersionShim) return enter(EVERY_MOD);
        return enter(new Step(canonicalLoader(shim.getModLoaderType()), shim.getTargetVersion()));
    }

    /** Marks what registers until the scope closes as reaching every mod, as the CLI registers a shared pass alone. */
    public Scope everyMod() {
        Step step = registering.get();
        if (step == null || step == EVERY_MOD) return enter(EVERY_MOD);
        // Inside a step it reaches every mod of that step's loader: a NeoForge mod's chain runs a pass the Forge steps
        // run too only once, at its own step.
        return enter(new Step(step.loader(), EVERY_VERSION));
    }

    /** Runs {@code action} with each registration of {@code key} in {@code map}, oldest first, in its own scope. */
    @SuppressWarnings("unchecked")
    public <V> void forEachOrigin(Map<?, V> map, Object key, V current, java.util.function.Consumer<V> action) {
        List<? extends Origin<?>> origins = map instanceof StepMap<?, ?> steps ? steps.history.get(key) : null;
        // A key registered outside any step runs once with its current value, for every mod.
        if (origins == null) {
            try (Scope everyMod = enter(EVERY_MOD)) {
                action.accept(current);
            }
            return;
        }
        // What is built from each registration reaches the same mods it does.
        for (Origin<?> origin : origins) {
            try (Scope reach = enter(origin.step() == null ? EVERY_MOD : origin.step())) {
                action.accept((V) origin.value());
            }
        }
    }

    /** Marks what registers until the scope closes as reaching only mods that also take each of {@code keys}. */
    public Scope narrowedTo(Map<?, ?> map, Iterable<?> keys) {
        // An alias built from several class redirects reaches the mods that take the open scope and the last
        // registration of each redirect.
        Step reach = registering.get() == EVERY_MOD ? null : registering.get();
        if (map instanceof StepMap<?, ?> steps) {
            for (Object key : keys) reach = narrower(reach, steps.lastStep(key));
        }
        return enter(reach == null ? EVERY_MOD : reach);
    }

    /** The step whose mods also take the other's registrations: the older target, and for Forge with NeoForge, Forge's. */
    private static Step narrower(Step a, Step b) {
        if (a == null) return b;
        if (b == null) return a;
        // On a NeoForge host a NeoForge mod takes no Forge step and a Forge mod takes every step.
        if (!a.loader().equals(b.loader())) return "forge".equals(a.loader()) ? a : b;
        try {
            return RetromodVersion.compareMcVersions(a.target(), b.target()) <= 0 ? a : b;
        } catch (RuntimeException unreadable) {
            return a;
        }
    }

    private Scope enter(Step step) {
        Step outer = registering.get();
        registering.set(step);
        return () -> {
            if (outer == null) registering.remove();
            else registering.set(outer);
        };
    }

    /** The step registering on this thread now, or null for a registration every mod takes. */
    Step registering() {
        Step step = registering.get();
        return step == EVERY_MOD ? null : step;
    }

    /** Whether a registration {@code origin} made reaches every mod the open scope reaches, or null outside a scope. */
    Boolean coversOpenScope(Step origin) {
        // A bridge that registers once asks this, so a later step or an every-mod pass registers again where the
        // CLI's chain would.
        Step scope = registering.get();
        if (scope == null) return null;
        if (origin == null) return true;
        if (scope == EVERY_MOD) return false;
        try {
            if (RetromodVersion.compareMcVersions(origin.target(), scope.target()) < 0) return false;
        } catch (RuntimeException unreadable) {
            return false;
        }
        // A Forge mod on a NeoForge host takes every step, so any newer step reaches the mods a Forge step reaches.
        return "forge".equals(scope.loader()) || origin.loader().equals(scope.loader());
    }

    /** Whether a registration scope is open on this thread. */
    boolean registeringNow() {
        return registering.get() != null;
    }

    /** Whether lookups follow steps now: only while a mod whose version is known is transformed. */
    boolean filtering() {
        return modVersion.get() != null;
    }

    /** Whether the mod being transformed takes a registration that {@code step} made. */
    boolean takes(Step step) {
        ModRule rule = currentRule();
        // A mod whose version is unknown keeps every shim, as it does on every path.
        return rule == null || rule.takes(step);
    }

    /** What lookups answer for now: equal for mods that take the same steps, null while they answer everything. */
    Object view() {
        // A pass that builds a table from lookups rebuilds it when this changes, so each mod gets its own.
        ModRule rule = currentRule();
        return rule == null ? null : rule.view();
    }

    private ModRule currentRule() {
        String version = modVersion.get();
        if (version == null) return null;
        Path jar = modJar.get();
        ModRule rule = lastRule.get();
        // The same instances mean the same mod; other instances with equal values find the same rule in the map.
        if (rule == null || rule.version() != version || rule.jar() != jar || rule.epoch() != epoch) {
            int current = epoch;
            rule = rules.computeIfAbsent(new ModKey(version, jar), key -> ModRule.of(key.version(), key.jar(), current));
            lastRule.set(rule);
        }
        return rule;
    }

    /** Forgets each mod's rule, which reads the host, when the registrations are cleared. */
    void forgetMods() {
        epoch++;
        rules.clear();
    }

    /** A map of registrations whose lookups answer what the current mod's own chain registered under a key. */
    public <K, V> Map<K, V> map() {
        return new StepMap<>(this, true);
    }

    /** The same, but {@code get} answers every registration, for a table whose values are read to embed or analyze. */
    public <K, V> Map<K, V> gateMap() {
        return new StepMap<>(this, false);
    }

    /** A set of registrations whose {@code contains} answers whether the current mod's own chain added an element. */
    public <E> Set<E> set() {
        return new StepSet<>(this);
    }

    static String canonicalLoader(String loader) {
        return loader != null && "quilt".equalsIgnoreCase(loader) ? "fabric" : loader;
    }

    private record ModKey(String version, Path jar) {}

    /** What decides which steps a mod takes; mods with equal views take the same steps. */
    private record View(String from, String loader, boolean everyStep, int epoch) {}

    /** Which steps one mod takes, the way {@code ShimRegistry.findTranslationShims} builds its chain. */
    private record ModRule(String version, Path jar, int epoch, String loader, boolean everyStep, String from,
            View view, Map<Step, Boolean> answers) {

        // The version a 1.12-era jar takes its steps from, whatever its stale mods.toml declares.
        private static final String LAST_BEFORE_113 = "1.12.2";

        static ModRule of(String version, Path jar, int epoch) {
            // On a NeoForge host from 1.20.2 the CLI gives a Forge mod every shim the entry point registers.
            boolean neoForgeEntryPoint = com.retromod.util.McReflect.isNeoForge()
                    && !RetromodVersion.mcVersionExceeds("1.20.2", RetromodVersion.TARGET_MC_VERSION);
            String loader = neoForgeEntryPoint ? loaderOf(jar) : null;
            // A jar whose loader cannot be read keeps every step, as a mod of unknown version does.
            boolean everyStep = neoForgeEntryPoint && (loader == null || "forge".equals(loader));
            // A 1.12.2 jar can carry a stale mods.toml that declares a newer version. Its other metadata tells, as in
            // the transformer's modKnownFrom, and it takes every step from 1.12.2.
            String from = !everyStep && declaresModern(version) && McpEraJarSigns.predates113(jar)
                    ? LAST_BEFORE_113 : version;
            return new ModRule(version, jar, epoch, loader, everyStep, from, new View(from, loader, everyStep, epoch),
                    new ConcurrentHashMap<>());
        }

        private static boolean declaresModern(String version) {
            try {
                return RetromodVersion.compareMcVersions(version, "1.13") >= 0;
            } catch (RuntimeException unreadable) {
                return false;
            }
        }

        boolean takes(Step step) {
            return answers.computeIfAbsent(step, this::decide);
        }

        private boolean decide(Step step) {
            if (everyStep) return true;
            // A NeoForge mod's chain holds only NeoForge steps.
            if ("neoforge".equals(loader) && "forge".equals(step.loader())) return false;
            try {
                String resolved = ShimRegistry.resolveVersionForLoader(step.loader(), from);
                return RetromodVersion.mcVersionExceeds(step.target(), resolved);
            } catch (RuntimeException unreadable) {
                return true;
            }
        }

        private static String loaderOf(Path jar) {
            if (jar == null) return null;
            try {
                ModVersionInfo info = ModVersionDetector.metadataOnly().detectVersion(jar);
                return info == null ? null : canonicalLoader(info.modLoaderType());
            } catch (Exception unreadable) {
                return null;
            }
        }
    }

    /** One registration of a key: the step that made it, or null for one every mod takes, and its value. */
    private record Origin<V>(Step step, V value) {}

    /** A registration map that keeps each step's value for a key, so a lookup returns the last one the mod takes. */
    private static final class StepMap<K, V> implements Map<K, V> {

        private final ShimSteps steps;
        private final boolean filterValues;
        private final ConcurrentHashMap<K, V> all = new ConcurrentHashMap<>();
        // Only keys a step registered have a history; it lists their registrations, oldest first.
        private final ConcurrentHashMap<K, List<Origin<V>>> history = new ConcurrentHashMap<>();

        StepMap(ShimSteps steps, boolean filterValues) {
            this.steps = steps;
            this.filterValues = filterValues;
        }

        /** The step that made the last registration of {@code key}, or null when every mod takes it. */
        Step lastStep(Object key) {
            List<Origin<V>> origins = history.get(key);
            return origins == null ? null : origins.get(origins.size() - 1).step();
        }

        /** The value the current mod's own chain would hold for {@code key}, or null. */
        private V lookup(Object key) {
            V value = all.get(key);
            if (value == null || history.isEmpty()) return value;
            List<Origin<V>> origins = history.get(key);
            if (origins == null || !steps.filtering()) return value;
            for (int i = origins.size() - 1; i >= 0; i--) {
                Origin<V> origin = origins.get(i);
                if (origin.step() == null || steps.takes(origin.step())) return origin.value();
            }
            return null;
        }

        /** Adds a registration of {@code key} after {@code previous}, which was the value before it, or null. */
        private void record(K key, V value, V previous) {
            Step step = steps.registering();
            // A registration every mod takes replaces whatever the steps registered before it.
            if (step == null) {
                history.remove(key);
                return;
            }
            List<Origin<V>> next = new ArrayList<>();
            List<Origin<V>> before = previous == null ? null : history.get(key);
            Origin<V> added = new Origin<>(step, value);
            // The same registration again, as an alias rebuilt for a later class redirect is, changes nothing.
            if (before != null && before.get(before.size() - 1).equals(added)) return;
            if (before != null) next.addAll(before);
            else if (previous != null) next.add(new Origin<>(null, previous));
            next.add(added);
            history.put(key, List.copyOf(next));
        }

        @Override
        public V get(Object key) {
            return filterValues ? lookup(key) : all.get(key);
        }

        @Override
        public boolean containsKey(Object key) {
            // A gate table asked while a scope registers answers for that scope, which is how its guards ask.
            if (!filterValues && steps.registeringNow()) return registeredForOpenScope(key);
            return lookup(key) != null;
        }

        private boolean registeredForOpenScope(Object key) {
            if (!all.containsKey(key)) return false;
            List<Origin<V>> origins = history.get(key);
            if (origins == null) return true;
            for (Origin<V> origin : origins) {
                if (Boolean.TRUE.equals(steps.coversOpenScope(origin.step()))) return true;
            }
            return false;
        }

        @Override
        public V getOrDefault(Object key, V defaultValue) {
            V value = get(key);
            return value != null ? value : defaultValue;
        }

        @Override
        public synchronized V put(K key, V value) {
            V previous = all.put(key, value);
            record(key, value, previous);
            return previous;
        }

        @Override
        public synchronized V putIfAbsent(K key, V value) {
            V previous = all.putIfAbsent(key, value);
            if (previous == null) {
                record(key, value, null);
                return null;
            }
            // Present already: a mod that takes none of the earlier registrations gets this one, as its chain would.
            List<Origin<V>> before = history.get(key);
            if (before != null) {
                List<Origin<V>> next = new ArrayList<>();
                next.add(new Origin<>(steps.registering(), value));
                next.addAll(before);
                history.put(key, List.copyOf(next));
            }
            return previous;
        }

        @Override
        public void putAll(Map<? extends K, ? extends V> map) {
            map.forEach(this::put);
        }

        @Override
        public synchronized V remove(Object key) {
            history.remove(key);
            return all.remove(key);
        }

        @Override
        public synchronized boolean remove(Object key, Object value) {
            if (!all.remove(key, value)) return false;
            history.remove(key);
            return true;
        }

        @Override
        public synchronized V computeIfAbsent(K key, Function<? super K, ? extends V> mapping) {
            V present = all.get(key);
            if (present != null) return present;
            V value = mapping.apply(key);
            if (value != null) put(key, value);
            return value;
        }

        @Override
        public synchronized V computeIfPresent(K key, BiFunction<? super K, ? super V, ? extends V> remapping) {
            V present = all.get(key);
            if (present == null) return null;
            return replaceWith(key, remapping.apply(key, present));
        }

        @Override
        public synchronized V compute(K key, BiFunction<? super K, ? super V, ? extends V> remapping) {
            return replaceWith(key, remapping.apply(key, all.get(key)));
        }

        @Override
        public synchronized V merge(K key, V value, BiFunction<? super V, ? super V, ? extends V> remapping) {
            V present = all.get(key);
            return replaceWith(key, present == null ? value : remapping.apply(present, value));
        }

        private V replaceWith(K key, V value) {
            if (value == null) remove(key);
            else put(key, value);
            return value;
        }

        @Override
        public synchronized void clear() {
            all.clear();
            history.clear();
        }

        // Size, iteration and views answer every registration: they serve sweeps, reports and copies, not lookups.
        @Override
        public int size() {
            return all.size();
        }

        @Override
        public boolean isEmpty() {
            return all.isEmpty();
        }

        @Override
        public boolean containsValue(Object value) {
            return all.containsValue(value);
        }

        @Override
        public Set<K> keySet() {
            return all.keySet();
        }

        @Override
        public Collection<V> values() {
            return all.values();
        }

        @Override
        public Set<Entry<K, V>> entrySet() {
            return all.entrySet();
        }

        @Override
        public boolean equals(Object other) {
            return all.equals(other);
        }

        @Override
        public int hashCode() {
            return all.hashCode();
        }

        @Override
        public String toString() {
            return all.toString();
        }
    }

    /** A registration set that keeps the steps that added each element, so {@code contains} follows the current mod. */
    private static final class StepSet<E> implements Set<E> {

        private final ShimSteps steps;
        private final Set<E> all = ConcurrentHashMap.newKeySet();
        // Only elements a step added have origins; one a pass for every mod added has none.
        private final ConcurrentHashMap<E, Set<Step>> origins = new ConcurrentHashMap<>();

        StepSet(ShimSteps steps) {
            this.steps = steps;
        }

        @Override
        public boolean contains(Object element) {
            if (!all.contains(element)) return false;
            if (origins.isEmpty()) return true;
            Set<Step> added = origins.get(element);
            if (added == null || !steps.filtering()) return true;
            for (Step step : added) {
                if (steps.takes(step)) return true;
            }
            return false;
        }

        @Override
        public synchronized boolean add(E element) {
            Step step = steps.registering();
            boolean added = all.add(element);
            if (step == null) {
                origins.remove(element);
                return added;
            }
            Set<Step> before = added ? null : origins.get(element);
            // Already added by a pass every mod takes.
            if (!added && before == null) return false;
            Set<Step> next = new HashSet<>();
            if (before != null) next.addAll(before);
            next.add(step);
            origins.put(element, Set.copyOf(next));
            return added;
        }

        @Override
        public synchronized boolean remove(Object element) {
            origins.remove(element);
            return all.remove(element);
        }

        @Override
        public synchronized void clear() {
            all.clear();
            origins.clear();
        }

        @Override
        public boolean containsAll(Collection<?> elements) {
            for (Object element : elements) {
                if (!contains(element)) return false;
            }
            return true;
        }

        @Override
        public boolean addAll(Collection<? extends E> elements) {
            boolean changed = false;
            for (E element : elements) changed |= add(element);
            return changed;
        }

        @Override
        public synchronized boolean removeAll(Collection<?> elements) {
            elements.forEach(origins::remove);
            return all.removeAll(elements);
        }

        @Override
        public synchronized boolean retainAll(Collection<?> elements) {
            origins.keySet().retainAll(elements);
            return all.retainAll(elements);
        }

        @Override
        public synchronized boolean removeIf(Predicate<? super E> filter) {
            return all.removeIf(filter);
        }

        // Size and iteration answer every element: they serve sweeps and reports, not lookups.
        @Override
        public int size() {
            return all.size();
        }

        @Override
        public boolean isEmpty() {
            return all.isEmpty();
        }

        @Override
        public Iterator<E> iterator() {
            return all.iterator();
        }

        @Override
        public Object[] toArray() {
            return all.toArray();
        }

        @Override
        public <T> T[] toArray(T[] array) {
            return all.toArray(array);
        }

        @Override
        public boolean equals(Object other) {
            return all.equals(other);
        }

        @Override
        public int hashCode() {
            return all.hashCode();
        }

        @Override
        public String toString() {
            return all.toString();
        }
    }
}
