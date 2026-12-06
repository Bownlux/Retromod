/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.api.fabric.embedded;

import com.retromod.shim.api.common.embedded.ApiShimWarnings;

import com.retromod.shim.common.embedded.LegacyLog;
import com.retromod.shim.common.embedded.LegacyPublicMethods;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** Fabric API's FabricItemGroupBuilder, removed in 1.19.3: builds and registers the same tab through the current API. */
public class FabricItemGroupBuilderShim {

    private Object identifier;
    private Supplier<?> iconSupplier;
    private Consumer<?> appendItemsConsumer;
    private BiConsumer<?, ?> appendItemsWithTab;

    private FabricItemGroupBuilderShim() {}

    public static FabricItemGroupBuilderShim create(Object identifier) {
        FabricItemGroupBuilderShim builder = new FabricItemGroupBuilderShim();
        builder.identifier = identifier;
        return builder;
    }

    /** {@code create(Identifier)} as a mod calls it; the stub type becomes the host's id class when the shim is embedded. */
    public static FabricItemGroupBuilderShim create(net.minecraft.class_2960 identifier) {
        return create((Object) identifier);
    }

    public FabricItemGroupBuilderShim icon(Supplier<?> iconSupplier) {
        this.iconSupplier = iconSupplier;
        return this;
    }

    public FabricItemGroupBuilderShim appendItems(Consumer<?> appendItems) {
        this.appendItemsConsumer = appendItems;
        return this;
    }

    /** {@code appendItems((stacks, tab) -> ...)}, the form from Fabric API for 1.17, which also passes the tab. */
    public FabricItemGroupBuilderShim appendItems(BiConsumer<?, ?> appendItems) {
        this.appendItemsWithTab = appendItems;
        return this;
    }

    /** {@code stacksForDisplay(stacks -> ...)}, the older name of {@code appendItems}. */
    public FabricItemGroupBuilderShim stacksForDisplay(Consumer<?> appendItems) {
        return appendItems(appendItems);
    }

    /**
     * Legacy static {@code build(Identifier, Supplier<ItemStack>)} form (#57). The MC types are
     * compile-time stubs (class_2960, class_1761) stripped from the production jar.
     */
    public static net.minecraft.class_1761 build(net.minecraft.class_2960 id, Supplier<?> stack) {
        try {
            FabricItemGroupBuilderShim builder = create(id);
            if (stack != null) builder.icon(stack);
            return builder.build();
        } catch (Throwable t) {
            // no ItemGroup API on the host: return null so the caller's static init survives
            warn("build", id, "it returned null", t);
            return null;
        }
    }

    /** Where one Fabric API generation builds and registers a tab, in the host's names. */
    private record TabApi(String builderOwner, String title, String icon, String displayItems, String build,
            String component, String translatable, String generator, String registries, String tabRegistry,
            String registry, String register) {}

    // Fabric API's creative tab API from 26.1, in Mojang's names.
    private static final TabApi CREATIVE_TAB_API = new TabApi("net.fabricmc.fabric.api.creativetab.v1.FabricCreativeModeTab",
            "title", "icon", "displayItems", "build", "net.minecraft.network.chat.Component", "translatable",
            "net.minecraft.world.item.CreativeModeTab$DisplayItemsGenerator", "net.minecraft.core.registries.BuiltInRegistries",
            "CREATIVE_MODE_TAB", "net.minecraft.core.Registry", "register");
    // Its item group API from 1.20 to 1.21.11, which hands out the game's own tab builder in intermediary names.
    private static final TabApi ITEM_GROUP_API = new TabApi("net.fabricmc.fabric.api.itemgroup.v1.FabricItemGroup",
            "method_47321", "method_47320", "method_47317", "method_47324", "net.minecraft.class_2561", "method_43471",
            "net.minecraft.class_1761$class_7914", "net.minecraft.class_7923", "field_44687", "net.minecraft.class_2378",
            "method_10230");

    /** Builds and registers the tab: through Fabric API's creative tab API from 26.1 or its item group API from 1.20, else as before. */
    public net.minecraft.class_1761 build() {
        Object tab = buildCreativeTab(CREATIVE_TAB_API);
        if (tab == null) tab = buildCreativeTab(ITEM_GROUP_API);
        return (net.minecraft.class_1761) (tab != null ? tab : buildItemGroup());
    }

    /** {@code builder()} of {@code api}, filled like the old tab and registered under the old id; null on a host without it. */
    private Object buildCreativeTab(TabApi api) {
        Object builder;
        try {
            builder = Class.forName(api.builderOwner()).getMethod("builder").invoke(null);
        } catch (ClassNotFoundException | NoSuchMethodException otherApi) {
            // Another generation, or 1.19.3 and 1.19.4, whose builder took the id.
            return null;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            warn("build", identifier, "the item group was not created", e);
            return null;
        }
        try {
            Class<?> builderType = builder.getClass();
            // The old builder titled the tab with itemGroup.<namespace>.<path>, which the mod's language file names.
            Class<?> component = Class.forName(api.component());
            Object title = component.getMethod(api.translatable(), String.class).invoke(null, "itemGroup." + idText(identifier, "."));
            builderType.getMethod(api.title(), component).invoke(builder, title);
            if (iconSupplier != null) builderType.getMethod(api.icon(), Supplier.class).invoke(builder, guardedIcon());
            // The tab does not exist until build(), so its generator reads it from this holder.
            Object[] built = new Object[1];
            Class<?> generatorType = Class.forName(api.generator());
            Object generator = java.lang.reflect.Proxy.newProxyInstance(generatorType.getClassLoader(),
                    new Class<?>[]{generatorType}, (proxy, method, args) -> {
                        if (method.getDeclaringClass() == Object.class) return objectMethod(proxy, method, args);
                        display(built[0], args[1]);
                        return null;
                    });
            builderType.getMethod(api.displayItems(), generatorType).invoke(builder, generator);
            Object tab = builderType.getMethod(api.build()).invoke(builder);
            built[0] = tab;
            try {
                register(api, tab);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
                // Too late for the registry, as from a class that loads after startup: the mod still gets its tab,
                // which then shows in no creative menu.
                warn("register", identifier, "the item group is not shown", e);
            }
            return tab;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            warn("build", identifier, "the item group was not created", e);
            return null;
        }
    }

    /** {@code Registry.register(BuiltInRegistries.CREATIVE_MODE_TAB, id, tab)}, which a tab needs from 1.20 to be shown. */
    private void register(TabApi api, Object tab) throws ReflectiveOperationException {
        Object registry = Class.forName(api.registries()).getField(api.tabRegistry()).get(null);
        for (Method method : Class.forName(api.registry()).getMethods()) {
            Class<?>[] parameters = method.getParameterTypes();
            if (method.getName().equals(api.register()) && java.lang.reflect.Modifier.isStatic(method.getModifiers())
                    && parameters.length == 3 && parameters[1].isInstance(identifier)) {
                method.invoke(null, registry, identifier, tab);
                return;
            }
        }
        throw new NoSuchMethodException("Registry.register(Registry, Identifier, Object)");
    }

    /** Fills the tab as the old one listed itself: the appended stacks, or else every item tagged with it. */
    @SuppressWarnings("unchecked")
    private void display(Object tab, Object output) {
        List<Object> entries = new ArrayList<>();
        if (appendItemsConsumer != null || appendItemsWithTab != null) {
            List<Object> stacks = newStackList();
            // Vanilla does not catch around a tab's contents, so a failing old callback would stop every tab from
            // building when a player joins a world. The stacks it added before the failure still show.
            try {
                if (appendItemsConsumer != null) {
                    ((Consumer<List<Object>>) appendItemsConsumer).accept(stacks);
                } else {
                    ((BiConsumer<List<Object>, Object>) appendItemsWithTab).accept(stacks, tab);
                }
            } catch (RuntimeException | LinkageError e) {
                Object callback = appendItemsConsumer != null ? appendItemsConsumer : appendItemsWithTab;
                warnCallback("appendItems", callback, "it shows only the items added before the failure", e);
            }
            entries.addAll(stacks);
        } else {
            entries.addAll(java.util.Arrays.asList(taggedEntries(tab)));
        }
        for (Object entry : entries) {
            Method accept = acceptFor(output.getClass(), entry);
            if (accept == null) continue;
            try {
                accept.invoke(output, entry);
            } catch (ReflectiveOperationException e) {
                warn("appendItems", identifier, "an entry of the item group was skipped", e);
            }
        }
    }

    /** The mod's icon supplier, which vanilla calls when it draws the tab; an empty stack when it fails. */
    private Supplier<Object> guardedIcon() {
        Supplier<?> icon = iconSupplier;
        return () -> {
            try {
                return icon.get();
            } catch (RuntimeException | LinkageError e) {
                Object empty = emptyStack();
                // Without the host's empty stack there is nothing better to return than the failure itself.
                if (empty == null) throw e;
                warnCallback("icon", icon, "it has no icon", e);
                return empty;
            }
        };
    }

    /** {@code ItemStack.EMPTY} in Mojang's names, then by its intermediary id before 26.1; null when neither is found. */
    private static Object emptyStack() {
        String[][] fields = {{"net.minecraft.world.item.ItemStack", "EMPTY"}, {"net.minecraft.class_1799", "field_8037"}};
        for (String[] field : fields) {
            try {
                return Class.forName(field[0]).getField(field[1]).get(null);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
                // Try the other names.
            }
        }
        return null;
    }

    /** Warns once per tab and callback when the mod's own callback fails, naming the tab and the mod class. */
    private void warnCallback(String callback, Object modCallback, String effect, Throwable failure) {
        LegacyLog.warnOnce("Fabric item group:" + callback + ":" + identifier, "Fabric item group compatibility: the "
                + callback + " callback of " + modClass(modCallback) + " for item group " + identifier + " failed, so "
                + effect + ": " + ApiShimWarnings.describe(failure));
    }

    /** The mod class a callback comes from: a lambda's class name up to its {@code $$Lambda} suffix. */
    private static String modClass(Object callback) {
        String name = callback.getClass().getName();
        int lambda = name.indexOf("$$Lambda");
        return lambda < 0 ? name : name.substring(0, lambda);
    }

    /** The old stack list was a NonNullList, which a mod's callback may expect; a plain list where none can be made. */
    @SuppressWarnings("unchecked")
    private static List<Object> newStackList() {
        // Mojang's names, then intermediary on a host before 26.1.
        String[][] factories = {{"net.minecraft.core.NonNullList", "create"}, {"net.minecraft.class_2371", "method_10211"}};
        for (String[] factory : factories) {
            try {
                return (List<Object>) Class.forName(factory[0]).getMethod(factory[1]).invoke(null);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
                // Try the other names.
            }
        }
        return new ArrayList<>();
    }

    /** The items tagged with this tab, from the tab contents helper embedded beside this shim. */
    private static Object[] taggedEntries(Object tab) {
        String self = FabricItemGroupBuilderShim.class.getName();
        String unrelocated = "com.retromod.shim.api.fabric.embedded.FabricItemGroupBuilderShim";
        String prefix = self.endsWith(unrelocated) ? self.substring(0, self.length() - unrelocated.length()) : "";
        try {
            Class<?> contents = Class.forName(prefix + "com.retromod.shim.forge.embedded.LegacyCreativeTabContents",
                    true, FabricItemGroupBuilderShim.class.getClassLoader());
            return (Object[]) contents.getMethod("entries", Object.class).invoke(null, tab);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError none) {
            // No item of this mod named the tab, so nothing embedded the helper.
            return new Object[0];
        }
    }

    /** The output's one-argument {@code accept} that takes {@code entry}: an item or a stack. */
    private static Method acceptFor(Class<?> output, Object entry) {
        Method found = null;
        for (Method method : LegacyPublicMethods.methods(output)) {
            Class<?>[] parameters = method.getParameterTypes();
            // A host before 26.1 names the output's accept by its intermediary id.
            boolean named = method.getName().equals("accept") || method.getName().startsWith("method_");
            if (!named || parameters.length != 1 || method.getReturnType() != void.class || parameters[0] == Object.class
                    || !parameters[0].isInstance(entry)) {
                continue;
            }
            if (found == null || found.getParameterTypes()[0].isAssignableFrom(parameters[0])) found = method;
        }
        return found;
    }

    private static String idText(Object identifier, String separator) throws ReflectiveOperationException {
        // An id prints as namespace:path on every host, which spares the getters' intermediary ids before 26.1.
        String text = String.valueOf(identifier);
        int colon = text.indexOf(':');
        if (colon < 0) throw new NoSuchMethodException("an id without a namespace: " + text);
        return text.substring(0, colon) + separator + text.substring(colon + 1);
    }

    private static Object objectMethod(Object proxy, Method method, Object[] args) {
        return switch (method.getName()) {
            case "equals" -> proxy == args[0];
            case "hashCode" -> System.identityHashCode(proxy);
            default -> "Retromod legacy item group contents";
        };
    }

    /** Build via FabricItemGroup.builder(), falling back to the old builder. */
    private Object buildItemGroup() {
        try {
            Class<?> fabricItemGroupClass = Class.forName("net.fabricmc.fabric.api.itemgroup.v1.FabricItemGroup");
            Method builderMethod = fabricItemGroupClass.getMethod("builder");
            Object builder = builderMethod.invoke(null);
            
            Class<?> builderClass = builder.getClass();

            if (iconSupplier != null) {
                Method iconMethod = findMethod(builderClass, "icon", Supplier.class);
                if (iconMethod != null) {
                    builder = iconMethod.invoke(builder, iconSupplier);
                }
            }

            if (identifier != null) {
                try {
                    Method displayNameMethod = findMethod(builderClass, "displayName");
                    if (displayNameMethod != null) {
                        Object text = createDisplayName(identifier);
                        builder = displayNameMethod.invoke(builder, text);
                    }
                } catch (Exception e) {
                    warn("displayName", identifier, "the item group has no display name", e);
                }
            }

            // adapt old Consumer<List<ItemStack>> appendItems onto the new entries() BiConsumer
            if (appendItemsConsumer != null) {
                try {
                    Method entriesMethod = findMethod(builderClass, "entries");
                    if (entriesMethod != null) {
                        Object entriesCallback = createEntriesCallback(appendItemsConsumer);
                        builder = entriesMethod.invoke(builder, entriesCallback);
                    }
                } catch (Exception e) {
                    warn("appendItems", identifier, "the item group's items were not added", e);
                }
            }

            Method buildMethod = findMethod(builderClass, "build");
            return buildMethod.invoke(builder);

        } catch (Exception e) {
            return tryLegacyBuild();
        }
    }

    private Object tryLegacyBuild() {
        try {
            Class<?> oldBuilderClass = Class.forName("net.fabricmc.fabric.api.client.itemgroup.FabricItemGroupBuilder");
            Method createMethod = oldBuilderClass.getMethod("create", 
                Class.forName("net.minecraft.util.Identifier"));
            Object builder = createMethod.invoke(null, identifier);
            
            if (iconSupplier != null) {
                Method iconMethod = oldBuilderClass.getMethod("icon", Supplier.class);
                builder = iconMethod.invoke(builder, iconSupplier);
            }
            
            if (appendItemsConsumer != null) {
                Method appendMethod = oldBuilderClass.getMethod("appendItems", Consumer.class);
                builder = appendMethod.invoke(builder, appendItemsConsumer);
            }
            
            Method buildMethod = oldBuilderClass.getMethod("build");
            return buildMethod.invoke(builder);
            
        } catch (Exception e) {
            throw new RuntimeException("Cannot build item group with either old or new API", e);
        }
    }
    
    private Object createDisplayName(Object identifier) {
        try {
            Class<?> textClass = Class.forName("net.minecraft.text.Text");
            Method translatableMethod = textClass.getMethod("translatable", String.class);
            
            String namespace = LegacyPublicMethods.method(identifier.getClass(), "getNamespace").invoke(identifier).toString();
            String path = LegacyPublicMethods.method(identifier.getClass(), "getPath").invoke(identifier).toString();
            String key = "itemGroup." + namespace + "." + path;
            
            return translatableMethod.invoke(null, key);
        } catch (Exception e) {
            warn("createDisplayName", identifier, "the item group has no display name", e);
            return null;
        }
    }

    private static void warn(String call, Object receiver, String effect, Throwable failure) {
        ApiShimWarnings.warnOnce("Fabric item group", call, receiver, effect, failure);
    }
    
    private Object createEntriesCallback(Consumer<?> oldConsumer) {
        // proxy the new entries interface: feed the old consumer a list, forward to Entries.add
        return java.lang.reflect.Proxy.newProxyInstance(
            getClass().getClassLoader(),
            new Class<?>[] { findEntriesInterface() },
            (proxy, method, args) -> {
                if (method.getName().equals("accept") && args.length == 2) {
                    // args: [0] DisplayContext, [1] Entries
                    java.util.List<Object> items = new java.util.ArrayList<>();
                    ((Consumer<java.util.List<Object>>) oldConsumer).accept(items);

                    Object entries = args[1];
                    Method addMethod = LegacyPublicMethods.method(entries.getClass(), "add",
                        Class.forName("net.minecraft.item.ItemStack"));
                    for (Object item : items) {
                        addMethod.invoke(entries, item);
                    }
                }
                return null;
            }
        );
    }
    
    private Class<?> findEntriesInterface() {
        try {
            return Class.forName("net.fabricmc.fabric.api.itemgroup.v1.ItemGroupEvents$ModifyEntries");
        } catch (ClassNotFoundException e) {
            try {
                return Class.forName("java.util.function.BiConsumer");
            } catch (ClassNotFoundException e2) {
                return Object.class;
            }
        }
    }
    
    private Method findMethod(Class<?> clazz, String name, Class<?>... params) {
        try {
            if (params.length > 0) {
                return clazz.getMethod(name, params);
            }
            for (Method m : clazz.getMethods()) {
                if (m.getName().equals(name)) {
                    return m;
                }
            }
        } catch (Exception e) {
            // ignore
        }
        return null;
    }
}
