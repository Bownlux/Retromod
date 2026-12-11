/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.loaderapi.fabric.v26;

import com.retromod.loaderapi.fabric.v26.HostLink.Member;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** Every Fabric API member the v0 and v1 module helpers call exists on each 26.x host they serve. */
class V0HostMembersTest {

    private static final String V26 = "com.retromod.loaderapi.fabric.v26.";
    private static final List<String> HELPERS = List.of(
            V26 + "net.LegacyV0Networking", V26 + "net.LegacyPlayerStreams",
            V26 + "command.LegacyClientCommands", V26 + "lifecycle.LegacyLifecycleCalls",
            V26 + "render.LegacySprites", V26 + "render.LegacyRendererRegistriesV1",
            V26 + "content.LegacyBlockEntitySync", V26 + "content.LegacyMiningLevels");

    /** Members a helper looks for first and does without, because 26.4 removed them. */
    private static final Set<String> GONE_ON_26_4 = Set.of(
            "net/fabricmc/fabric/api/client/rendering/v1/EntityRendererRegistry.register",
            "net/fabricmc/fabric/api/client/rendering/v1/BlockEntityRendererRegistry.register");

    @ParameterizedTest(name = "on {0}")
    @ValueSource(strings = {"26.1", "26.2", "26.3", "26.4"})
    @DisplayName("The Fabric API members the v0 and v1 helpers call are on every indexed host")
    void fabricMembersExist(String line) throws Exception {
        HostSurface surface = HostSurface.forLine(line);
        List<String> missing = new ArrayList<>();
        for (Member member : members()) {
            if (!member.owner().startsWith("net/fabricmc/fabric/")) continue;
            if (line.equals("26.4") && GONE_ON_26_4.contains(member.owner() + "." + member.name())) continue;
            if (surface.member(member.owner(), member.name(), member.desc()) == HostSurface.Presence.MISSING) {
                missing.add(member.owner() + "." + member.name() + member.desc());
            }
        }
        assertEquals(List.of(), missing, "on " + line);
    }

    @Test
    @DisplayName("The static events the helpers listen on are on every indexed host")
    void eventsExist() {
        for (String line : List.of("26.1", "26.2", "26.3", "26.4")) {
            HostSurface surface = HostSurface.forLine(line);
            for (String[] event : List.of(
                    new String[]{"net/fabricmc/fabric/api/client/command/v2/ClientCommandRegistrationCallback", "EVENT"},
                    new String[]{"net/fabricmc/fabric/api/command/v2/CommandRegistrationCallback", "EVENT"},
                    new String[]{"net/fabricmc/fabric/api/client/event/lifecycle/v1/ClientLifecycleEvents", "CLIENT_STARTED"})) {
                assertNotEquals(HostSurface.Presence.MISSING,
                        surface.member(event[0], event[1], "Lnet/fabricmc/fabric/api/event/Event;"),
                        event[0] + "." + event[1] + " on " + line);
            }
        }
    }

    /** Every {@code Member} constant the helpers declare. */
    private static List<Member> members() throws Exception {
        List<Member> members = new ArrayList<>();
        for (String helper : HELPERS) {
            for (Field field : Class.forName(helper).getDeclaredFields()) {
                if (field.getType() != Member.class || !Modifier.isStatic(field.getModifiers())) continue;
                field.setAccessible(true);
                members.add((Member) field.get(null));
            }
        }
        return members;
    }
}
