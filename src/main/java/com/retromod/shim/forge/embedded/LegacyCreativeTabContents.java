/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.forge.embedded;

import com.retromod.shim.common.embedded.LegacyPublicMethods;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** Remembers which pre-1.19.3 creative tab each item asked for, lists those items, and registers the old tabs. */
public final class LegacyCreativeTabContents {

    // Up to 1.19.2 an item joined a tab through new Item.Properties().tab(TAB), and a tab listed itself once
    // constructed. 1.19.3 fills a tab from a displayItems callback and shows only registered tabs. This class names
    // no Minecraft member, because a Forge host runs SRG member names and this code is not remapped. It is
    // embedded per mod, so each mod keeps its own tabs.
    private static final String TAB_REGISTRY = "minecraft:creative_mode_tab";

    /** Properties do not override {@code equals}, so this is keyed by identity, and weakly. */
    private static final Map<Object, Object> TAB_BY_PROPERTIES =
            Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<Object, Set<Object>> ITEMS_BY_TAB = new IdentityHashMap<>();
    // The tab each item asked for, which the old Item.getItemCategory() answered.
    private static final Map<Object, Object> TAB_BY_ITEM = new IdentityHashMap<>();
    private static final Map<String, Object> PENDING_TABS = new LinkedHashMap<>();
    // Vanilla tabs an old mod named through the old constants; they list its items through the loader's tab event.
    private static final Set<Object> VANILLA_TABS = Collections.synchronizedSet(Collections.newSetFromMap(new IdentityHashMap<>()));
    private static boolean listening;
    private static boolean listeningForContents;
    private static volatile boolean warnedSkipped;
    // Each item or block class's own fillItemCategory override, or none.
    private static final ClassValue<Method> OWN_FILL = new ClassValue<>() {
        @Override
        protected Method computeValue(Class<?> type) {
            return ownFillMethod(type);
        }
    };

    private LegacyCreativeTabContents() {}

    /** {@code properties.tab(tab)}: remembers the tab for the item built from these properties. */
    public static Object tag(Object properties, Object tab) {
        // The item constructor call that receives these properties then records the finished item, and the tab's
        // displayItems callback lists those items in the order the mod created them.
        if (properties != null && tab != null) TAB_BY_PROPERTIES.put(properties, tab);
        return properties;
    }

    /** An item was constructed from {@code properties}; lists it in the tab they named. */
    public static void claim(Object item, Object properties) {
        if (item == null || properties == null) return;
        Object tab = TAB_BY_PROPERTIES.get(properties);
        if (tab == null || !isItem(item.getClass())) return;
        synchronized (ITEMS_BY_TAB) {
            ITEMS_BY_TAB.computeIfAbsent(tab, t -> new LinkedHashSet<>()).add(item);
            TAB_BY_ITEM.putIfAbsent(item, tab);
        }
    }

    /** {@code item.getItemCategory()}: the tab the item asked for, or null. */
    public static Object categoryOf(Object item) {
        synchronized (ITEMS_BY_TAB) {
            return TAB_BY_ITEM.get(item);
        }
    }

    /** {@code item.allowedIn(tab)}: its own tab, or the search tab when it has one. */
    public static boolean allowedIn(Object item, Object tab, Object searchTab) {
        Object category = categoryOf(item);
        return category != null && tab != null && (tab == category || tab == searchTab);
    }

    /** A vanilla tab read through an old constant; the items tagged with it join it when the game fills it. */
    public static Object vanilla(Object tab) {
        if (tab != null && VANILLA_TABS.add(tab)) listenForContents();
        return tab;
    }

    /** What {@code tab} lists: each item, or the stacks its own old {@code fillItemCategory} adds instead. */
    public static Object[] entries(Object tab) {
        List<Object> entries = new ArrayList<>();
        for (Object item : contents(tab)) {
            List<?> stacks = ownStacks(item, tab);
            if (stacks == null) {
                entries.add(item);
            } else {
                entries.addAll(stacks);
            }
        }
        return entries.toArray();
    }

    /** Runs the receiver's own {@code fillItemCategory}, as a call that named the vanilla class reached it; false when it has none. */
    public static boolean fillOverride(Object receiver, Object tab, Object list) {
        Method own = receiver == null ? null : OWN_FILL.get(receiver.getClass());
        if (own == null) return false;
        try {
            own.invoke(receiver, tab, list);
            return true;
        } catch (java.lang.reflect.InvocationTargetException failed) {
            throw LegacyCreativeTabContents.<RuntimeException>rethrow(failed.getCause());
        } catch (IllegalAccessException e) {
            return false;
        }
    }

    /** The registry's entries as an array of {@code type}, which the old {@code CreativeModeTab.TABS} held. */
    public static Object toArray(Object entries, Class<?> type) {
        List<Object> all = new ArrayList<>();
        if (entries instanceof Iterable<?> iterable) {
            for (Object entry : iterable) all.add(entry);
        }
        Object array = java.lang.reflect.Array.newInstance(type, all.size());
        for (int i = 0; i < all.size(); i++) java.lang.reflect.Array.set(array, i, all.get(i));
        return array;
    }

    /** The path of a tab's id, which stands in for its old recipe folder name. */
    public static String path(Object id) {
        if (id == null) return "";
        String text = id.toString();
        return text.substring(text.indexOf(':') + 1);
    }

    /** The stacks an item's own old {@code fillItemCategory}, or its block's, adds to {@code tab}; null when neither has one. */
    private static List<?> ownStacks(Object item, Object tab) {
        Object owner = item;
        Method own = OWN_FILL.get(item.getClass());
        if (own == null) {
            // A block item listed what its block's override added.
            owner = blockOf(item);
            own = owner == null ? null : OWN_FILL.get(owner.getClass());
        }
        if (own == null) return null;
        try {
            Object list = newList(own.getParameterTypes()[1]);
            if (list == null) return null;
            own.invoke(owner, tab, list);
            return list instanceof List<?> stacks ? stacks : null;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            log("could not list the variants of " + item + ": " + e);
            return null;
        }
    }

    // The old fillItemCategory under Mojang's, SRG and intermediary names.
    private static final Set<String> FILL_NAMES = Set.of("fillItemCategory", "m_6787_", "method_7850", "method_9578");

    /** The old {@code fillItemCategory(CreativeModeTab, NonNullList)} a mod class declares; Minecraft's own classes no longer have one. */
    private static Method ownFillMethod(Class<?> type) {
        for (Class<?> c = type; c != null && !c.getName().startsWith("net.minecraft."); c = c.getSuperclass()) {
            for (Method method : c.getDeclaredMethods()) {
                // An SRG host has the SRG name, and a Fabric host before 26.1 the intermediary one of Item or Block.
                if (FILL_NAMES.contains(method.getName())
                        && method.getParameterCount() == 2 && !java.lang.reflect.Modifier.isStatic(method.getModifiers())) {
                    try {
                        method.setAccessible(true);
                        return method;
                    } catch (RuntimeException inaccessible) {
                        return null;
                    }
                }
            }
        }
        return null;
    }

    // Block and Item under Mojang's names and intermediary.
    private static final Set<String> BLOCK_NAMES = Set.of("net.minecraft.world.level.block.Block", "net.minecraft.class_2248");
    private static final Set<String> ITEM_NAMES = Set.of("net.minecraft.world.item.Item", "net.minecraft.class_1792");

    /** A block item's block, found by its return type, since the getter's name differs between SRG and Mojang hosts. */
    private static Object blockOf(Object item) {
        for (Method method : item.getClass().getMethods()) {
            if (method.getParameterCount() == 0 && BLOCK_NAMES.contains(method.getReturnType().getName())) {
                try {
                    return method.invoke(item);
                } catch (ReflectiveOperationException | RuntimeException e) {
                    return null;
                }
            }
        }
        return null;
    }

    /** An empty list of the old list type, from its static factory with no arguments. */
    private static Object newList(Class<?> type) throws ReflectiveOperationException {
        for (Method method : type.getMethods()) {
            if (java.lang.reflect.Modifier.isStatic(method.getModifiers()) && method.getParameterCount() == 0
                    && type.isAssignableFrom(method.getReturnType())) {
                return method.invoke(null);
            }
        }
        return null;
    }

    /** Puts each entry {@code tab} lists into {@code output}, when an old mod named it through an old constant. */
    static void fill(Object tab, Object output) {
        if (tab == null || output == null || !VANILLA_TABS.contains(tab)) return;
        for (Object entry : entries(tab)) {
            Method accept = acceptFor(output.getClass(), entry);
            if (accept == null) {
                log("cannot add " + entry + " to " + tab + ": the output takes no such entry");
                continue;
            }
            try {
                accept.invoke(output, entry);
            } catch (java.lang.reflect.InvocationTargetException refused) {
                skipped(tab, entry, refused.getCause());
            } catch (ReflectiveOperationException | RuntimeException e) {
                skipped(tab, entry, e);
            }
        }
    }

    /** An entry the game's tab builder refused, such as a repeated stack or one of more than one item; logged once per mod. */
    public static void skipped(Object tab, Object entry, Throwable failure) {
        if (warnedSkipped) return;
        warnedSkipped = true;
        log("skipped " + entry + " in " + tab + ", which the game refused (" + failure
                + "); later refused entries of this mod are skipped quietly");
    }

    /** The output's one-argument {@code accept} that takes {@code entry}: an item or a stack. */
    private static Method acceptFor(Class<?> output, Object entry) {
        Method found = null;
        for (Method method : LegacyPublicMethods.methods(output)) {
            Class<?>[] parameters = method.getParameterTypes();
            // An SRG host names the inherited Output.accept by its SRG id, and an intermediary host by its intermediary id.
            String name = method.getName();
            boolean named = name.equals("accept") || name.startsWith("m_") || name.startsWith("method_");
            if (!named || parameters.length != 1 || method.getReturnType() != void.class
                    || parameters[0] == Object.class || !parameters[0].isInstance(entry)) {
                continue;
            }
            if (found == null || found.getParameterTypes()[0].isAssignableFrom(parameters[0])) found = method;
        }
        return found;
    }

    /** Listens for the game filling its tabs: Fabric API's tab event, or the loader's tab contents event. */
    private static synchronized void listenForContents() {
        if (listeningForContents) return;
        listeningForContents = true;
        if (listenOnFabric()) return;
        listenOnModBus();
    }

    // Fabric API's event for every tab: 26.1 renamed the item group API to the creative tab API.
    private static final String[][] FABRIC_EVENTS = {
        {"net.fabricmc.fabric.api.creativetab.v1.CreativeModeTabEvents", "MODIFY_OUTPUT_ALL",
                "net.fabricmc.fabric.api.creativetab.v1.CreativeModeTabEvents$ModifyOutputAll"},
        {"net.fabricmc.fabric.api.itemgroup.v1.ItemGroupEvents", "MODIFY_ENTRIES_ALL",
                "net.fabricmc.fabric.api.itemgroup.v1.ItemGroupEvents$ModifyEntriesAll"},
    };

    private static boolean listenOnFabric() {
        for (String[] names : FABRIC_EVENTS) {
            try {
                Object event = Class.forName(names[0]).getField(names[1]).get(null);
                Class<?> listenerType = Class.forName(names[2]);
                Object listener = java.lang.reflect.Proxy.newProxyInstance(listenerType.getClassLoader(),
                        new Class<?>[]{listenerType}, (proxy, method, args) -> {
                            if (method.getDeclaringClass() == Object.class) return objectMethod(proxy, method, args);
                            if (args != null && args.length == 2) fill(args[0], args[1]);
                            return null;
                        });
                LegacyPublicMethods.method(event.getClass(), "register", Object.class).invoke(event, listener);
                return true;
            } catch (ClassNotFoundException notThisApi) {
                // Try the older name, then the loader's own event.
            } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
                log("cannot list items in vanilla tabs through Fabric API: " + e);
                return true;
            }
        }
        return false;
    }

    private static Object objectMethod(Object proxy, Method method, Object[] args) {
        return switch (method.getName()) {
            case "equals" -> proxy == args[0];
            case "hashCode" -> System.identityHashCode(proxy);
            default -> "Retromod legacy creative tab contents";
        };
    }

    // The loader's tab contents event on the mod bus: NeoForge, Forge 1.20 and newer, then Forge 1.19.3 and 1.19.4.
    private static final String[][] MOD_BUS_EVENTS = {
        {"net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent", "net.neoforged.bus.api.EventPriority",
                "net.neoforged.bus.api.IEventBus"},
        {"net.minecraftforge.event.BuildCreativeModeTabContentsEvent", "net.minecraftforge.eventbus.api.EventPriority",
                "net.minecraftforge.eventbus.api.IEventBus"},
        {"net.minecraftforge.event.CreativeModeTabEvent$BuildContents", "net.minecraftforge.eventbus.api.EventPriority",
                "net.minecraftforge.eventbus.api.IEventBus"},
    };

    private static void listenOnModBus() {
        if (onEventBus7()) {
            // Forge 26.2's EventBus 7 keeps the event's bus in its static BUS field.
            try {
                Object bus = Class.forName("net.minecraftforge.event.BuildCreativeModeTabContentsEvent").getField("BUS").get(null);
                Consumer<Object> listener = LegacyCreativeTabContents::fillFromEvent;
                Class.forName(FORGE_EVENT_BUS_7).getMethod("addListener", Consumer.class).invoke(bus, listener);
            } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
                log("cannot list items in vanilla tabs on this loader: " + e);
            }
            return;
        }
        for (String[] names : MOD_BUS_EVENTS) {
            try {
                Class<?> eventType = Class.forName(names[0]);
                Object bus = modEventBus();
                if (bus == null) {
                    log("no mod event bus is active, so items in vanilla tabs stay unlisted");
                    return;
                }
                Class<?> priorityType = Class.forName(names[1]);
                Object normal = priorityType.getField("NORMAL").get(null);
                Method addListener = Class.forName(names[2])
                        .getMethod("addListener", priorityType, boolean.class, Class.class, Consumer.class);
                Consumer<Object> listener = LegacyCreativeTabContents::fillFromEvent;
                addListener.invoke(bus, normal, false, eventType, listener);
                return;
            } catch (ClassNotFoundException notThisLoader) {
                // Try the next loader's names.
            } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
                log("cannot list items in vanilla tabs on this loader: " + e);
                return;
            }
        }
        log("cannot list items in vanilla tabs on this loader: no tab contents event");
    }

    /** A loader's tab contents event: the tab it builds, filled through the event itself. */
    private static void fillFromEvent(Object event) {
        try {
            fill(LegacyPublicMethods.method(event.getClass(), "getTab").invoke(event), event);
        } catch (ReflectiveOperationException | RuntimeException e) {
            log("could not list items in a vanilla tab: " + e);
        }
    }

    private static final String FORGE_EVENT_BUS_7 = "net.minecraftforge.eventbus.api.bus.EventBus";
    private static final String FORGE_BUS_GROUP = "net.minecraftforge.eventbus.api.bus.BusGroup";

    /** Whether the host runs Forge's EventBus 7, from Forge 26.2 on. */
    private static boolean onEventBus7() {
        try {
            Class.forName(FORGE_EVENT_BUS_7);
            return true;
        } catch (ClassNotFoundException | LinkageError older) {
            return false;
        }
    }

    /** The constructing mod's bus group, which Forge 26.2's loading context hands out in place of its event bus. */
    private static Object forgeModBusGroup() throws ReflectiveOperationException {
        Object context;
        try {
            // Forge 26.4 keeps the active mod in ActiveModContainer and dropped FMLJavaModLoadingContext.get().
            Class<?> active = Class.forName("net.minecraftforge.fml.ActiveModContainer");
            boolean constructing = !"minecraft".equals(active.getMethod("getNamespace").invoke(null));
            context = constructing ? active.getMethod("get").invoke(null) : null;
        } catch (ClassNotFoundException olderForge) {
            context = Class.forName("net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext").getMethod("get").invoke(null);
        }
        if (context == null) throw new IllegalStateException("no mod is being constructed");
        return LegacyPublicMethods.method(context.getClass(), "getModBusGroup").invoke(context);
    }

    /** The active mod's namespace on Forge 26.4, which dropped ModLoadingContext.get(); null on older loaders. */
    private static Object forgeActiveNamespace() throws ReflectiveOperationException {
        try {
            return Class.forName("net.minecraftforge.fml.ActiveModContainer").getMethod("getNamespace").invoke(null);
        } catch (ClassNotFoundException olderLoader) {
            return null;
        }
    }

    @SuppressWarnings("unchecked")
    private static <T extends Throwable> T rethrow(Throwable failure) throws T {
        throw (T) failure;
    }

    /** The items that asked for {@code tab}, in creation order, each listed once. */
    public static Object[] contents(Object tab) {
        synchronized (ITEMS_BY_TAB) {
            Set<Object> items = ITEMS_BY_TAB.get(tab);
            return items == null ? new Object[0] : items.toArray();
        }
    }

    /** A legacy tab was constructed with {@code label}; registers it when the registry opens. */
    public static void created(Object tab, String label) {
        // A tab is registered under the constructing mod's namespace and its old label, during the creative tab
        // registry's RegisterEvent.
        String id = tabId(activeNamespace(), label);
        if (id == null) return;
        synchronized (PENDING_TABS) {
            PENDING_TABS.putIfAbsent(id, tab);
        }
        listenForRegistration();
    }

    /** {@code namespace:label} as a valid resource id, or null when neither part is usable. */
    static String tabId(String namespace, String label) {
        if (namespace == null || namespace.isEmpty() || "minecraft".equals(namespace)
                || !namespace.matches("[a-z0-9_.-]+") || label == null) {
            return null;
        }
        String path = label.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_./-]", "_");
        return path.isEmpty() ? null : namespace + ":" + path;
    }

    /** The tabs waiting for the creative tab registry, as {@code id -> tab}. */
    static Map<String, Object> pendingTabs() {
        synchronized (PENDING_TABS) {
            return new LinkedHashMap<>(PENDING_TABS);
        }
    }

    private static boolean isItem(Class<?> type) {
        for (Class<?> c = type; c != null; c = c.getSuperclass()) {
            if (ITEM_NAMES.contains(c.getName())) return true;
        }
        return false;
    }

    private static synchronized void listenForRegistration() {
        if (listening) return;
        listening = true;
        if (onEventBus7()) {
            // Forge 26.2's EventBus 7 has no IEventBus: RegisterEvent's bus comes from the mod's bus group.
            try {
                Object group = forgeModBusGroup();
                Object bus = Class.forName("net.minecraftforge.registries.RegisterEvent")
                        .getMethod("getBus", Class.forName(FORGE_BUS_GROUP)).invoke(null, group);
                Consumer<Object> listener = LegacyCreativeTabContents::onRegister;
                Class.forName(FORGE_EVENT_BUS_7).getMethod("addListener", Consumer.class).invoke(bus, listener);
            } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
                log("cannot register old creative tabs on this loader: " + e);
            }
            return;
        }
        // NeoForge first: it kept the protected Builder constructor the generated tab calls, but
        // renamed every bus and registry class, so the Forge names alone left its tabs unregistered.
        String[][] loaders = {
            {"net.neoforged.neoforge.registries.RegisterEvent", "net.neoforged.bus.api.EventPriority",
                    "net.neoforged.bus.api.IEventBus"},
            {"net.minecraftforge.registries.RegisterEvent", "net.minecraftforge.eventbus.api.EventPriority",
                    "net.minecraftforge.eventbus.api.IEventBus"},
        };
        for (String[] loader : loaders) {
            try {
                Class<?> eventType = Class.forName(loader[0]);
                Object bus = modEventBus();
                if (bus == null) {
                    log("no mod event bus is active, so its creative tabs stay unregistered");
                    return;
                }
                Class<?> priorityType = Class.forName(loader[1]);
                Object normal = priorityType.getField("NORMAL").get(null);
                Method addListener = Class.forName(loader[2])
                        .getMethod("addListener", priorityType, boolean.class, Class.class, Consumer.class);
                Consumer<Object> listener = LegacyCreativeTabContents::onRegister;
                addListener.invoke(bus, normal, false, eventType, listener);
                return;
            } catch (ClassNotFoundException notThisLoader) {
                // Try the next loader's names.
            } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
                log("cannot register old creative tabs on this loader: " + e);
                return;
            }
        }
        log("cannot register old creative tabs on this loader: no RegisterEvent");
    }

    private static void onRegister(Object event) {
        try {
            Object registryKey = LegacyPublicMethods.method(event.getClass(), "getRegistryKey").invoke(event);
            // ResourceKey.location() has an SRG name here; its toString does not, and it ends
            // with "<registry id>]".
            if (!String.valueOf(registryKey).endsWith(TAB_REGISTRY + "]")) return;
            Class<?> keyType = Class.forName("net.minecraft.resources.ResourceKey");
            Class<?> locationType;
            try {
                locationType = Class.forName("net.minecraft.resources.ResourceLocation");
            } catch (ClassNotFoundException renamed) {
                // 26.1 renamed it.
                locationType = Class.forName("net.minecraft.resources.Identifier");
            }
            Method register = LegacyPublicMethods.method(event.getClass(), "register", keyType, locationType, Supplier.class);
            List<Map.Entry<String, Object>> tabs = new ArrayList<>(pendingTabs().entrySet());
            for (Map.Entry<String, Object> tab : tabs) {
                Object location = location(locationType, tab.getKey());
                Object value = tab.getValue();
                Supplier<Object> supplier = () -> value;
                register.invoke(event, registryKey, location, supplier);
            }
            if (!tabs.isEmpty()) {
                log("registered " + tabs.size() + " creative tab(s): "
                        + String.join(", ", pendingTabs().keySet()));
            }
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            log("could not register old creative tabs: " + e);
        }
    }

    /**
     * {@code new ResourceLocation(id)}. 1.21 made that constructor private and added
     * {@code parse(String)}, which Forge exposes under its Mojang name from 1.20.6 on.
     */
    private static Object location(Class<?> locationType, String id) throws ReflectiveOperationException {
        try {
            return locationType.getConstructor(String.class).newInstance(id);
        } catch (NoSuchMethodException privateConstructor) {
            return locationType.getMethod("parse", String.class).invoke(null, id);
        }
    }

    private static Object modEventBus() throws ReflectiveOperationException {
        try {
            Object context = Class.forName("net.neoforged.fml.ModLoadingContext").getMethod("get").invoke(null);
            Object container = LegacyPublicMethods.method(context.getClass(), "getActiveContainer").invoke(context);
            return container == null ? null : LegacyPublicMethods.method(container.getClass(), "getEventBus").invoke(container);
        } catch (ClassNotFoundException notNeoForge) {
            Object context = Class.forName("net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext")
                    .getMethod("get").invoke(null);
            return context == null ? null : LegacyPublicMethods.method(context.getClass(), "getModEventBus").invoke(context);
        }
    }

    private static String activeNamespace() {
        try {
            Class<?> loading;
            try {
                loading = Class.forName("net.neoforged.fml.ModLoadingContext");
            } catch (ClassNotFoundException notNeoForge) {
                loading = Class.forName("net.minecraftforge.fml.ModLoadingContext");
            }
            Object namespace = forgeActiveNamespace();
            if (namespace == null) {
                Object context = loading.getMethod("get").invoke(null);
                namespace = LegacyPublicMethods.method(context.getClass(), "getActiveNamespace").invoke(context);
            }
            return namespace == null ? null : namespace.toString();
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            return null;
        }
    }

    private static void log(String message) {
        System.out.println("[Retromod] Legacy creative tabs: " + message);
    }
}
