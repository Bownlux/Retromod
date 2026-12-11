/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.loaderapi.fabric.v26.resource;

import com.retromod.loaderapi.fabric.v26.HostLink;
import com.retromod.loaderapi.fabric.v26.HostLink.Member;

import java.lang.invoke.MethodHandle;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.Optional;

/** Serves a 1.20.5 to 1.21.1 mod's own {@code ResourceCondition.test(HolderLookup.Provider)} call on each 26.x host. */
public final class LegacyConditionLookups {

    static final String CONDITION = "net/fabricmc/fabric/api/resource/conditions/v1/ResourceCondition";
    static final String HOLDER_LOOKUP_PROVIDER = "net/minecraft/core/HolderLookup$Provider";
    // 26.1 to 26.3 test a condition with a registry info lookup; 26.4 with a holder getter provider.
    static final String REGISTRY_INFO_LOOKUP = "net/minecraft/resources/RegistryOps$RegistryInfoLookup";
    static final String HOLDER_GETTER_PROVIDER = "net/minecraft/core/HolderGetter$Provider";
    static final Member TEST_WITH_INFO_LOOKUP = Member.virtual(CONDITION, "test", "(L" + REGISTRY_INFO_LOOKUP + ";)Z");
    static final Member TEST_WITH_GETTERS = Member.virtual(CONDITION, "test", "(L" + HOLDER_GETTER_PROVIDER + ";)Z");
    static final Member PROVIDER_LOOKUP = Member.virtual(HOLDER_LOOKUP_PROVIDER, "lookup",
            "(Lnet/minecraft/resources/ResourceKey;)Ljava/util/Optional;");

    private LegacyConditionLookups() {}

    /** An old mod's {@code condition.test(provider)}: its own old method, or the host's with the provider adapted. */
    public static boolean test(Object condition, Object provider) {
        // A condition an old mod wrote keeps its old method, which takes the provider as it is.
        Method own = OWN_TEST.get(condition.getClass());
        if (own != null) {
            try {
                return (Boolean) own.invoke(condition, provider);
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException("Retromod could not test the resource condition " + condition, e);
            }
        }
        // 26.4 takes any holder getter provider, which a holder lookup provider is.
        Optional<MethodHandle> getters = HostLink.handle(TEST_WITH_GETTERS);
        if (getters.isPresent()) return (Boolean) call(getters.get(), condition, provider);
        return (Boolean) call(HostLink.require(TEST_WITH_INFO_LOOKUP), condition, infoLookup(provider));
    }

    /** A registry info lookup that answers from {@code provider}, whose registry lookups are holder getters too. */
    private static Object infoLookup(Object provider) {
        if (provider == null) return null;
        Class<?> type = HostLink.type(REGISTRY_INFO_LOOKUP).orElseThrow(() -> new IllegalStateException(
                "This Minecraft host has no " + REGISTRY_INFO_LOOKUP + " to test a resource condition with."));
        return Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, (proxy, method, args) -> {
            if (method.getName().equals("lookup") && args != null && args.length == 1) {
                return call(HostLink.require(PROVIDER_LOOKUP), provider, args[0]);
            }
            if (method.getName().equals("equals") && args != null && args.length == 1) return proxy == args[0];
            if (method.getName().equals("hashCode")) return System.identityHashCode(proxy);
            if (method.getName().equals("toString")) return "lookup of " + provider;
            throw new UnsupportedOperationException("A registry info lookup made from a holder lookup has no "
                    + method.getName());
        });
    }

    // The old test(HolderLookup.Provider) a class declares itself, or null for the host's own conditions.
    private static final ClassValue<Method> OWN_TEST = new ClassValue<>() {
        @Override
        protected Method computeValue(Class<?> type) {
            Optional<Class<?>> provider = HostLink.type(HOLDER_LOOKUP_PROVIDER);
            if (provider.isEmpty()) return null;
            try {
                Method method = type.getMethod("test", provider.get());
                if (java.lang.reflect.Modifier.isAbstract(method.getModifiers())) return null;
                method.setAccessible(true);
                return method;
            } catch (NoSuchMethodException | RuntimeException e) {
                return null;
            }
        }
    };

    private static Object call(MethodHandle handle, Object... args) {
        try {
            return handle.asFixedArity().invokeWithArguments(args);
        } catch (RuntimeException | Error e) {
            throw e;
        } catch (Throwable e) {
            throw new IllegalStateException("A host call failed: " + handle, e);
        }
    }
}
