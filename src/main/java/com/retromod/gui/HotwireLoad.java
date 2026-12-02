/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.gui;

import com.retromod.util.McI18n;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.InvocationTargetException;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.TimeUnit;

/** Loads the mods Retromod just converted into the running game through Hotwire's public API, once the player accepts. */
public final class HotwireLoad {

    private static final Logger LOGGER = LoggerFactory.getLogger("Retromod-Hotwire");
    // Hotwire is reached only by name, so Retromod ships none of its code and loads without it.
    private static final String API = "dev.moon.hotwire.api.";
    private static volatile boolean installed;
    // A player who has not accepted Hotwire's prompt by then gets the restart message instead.
    private static final long PROMPT_WAIT_NANOS = TimeUnit.MINUTES.toNanos(5);

    private HotwireLoad() {}

    /** Fabric's client entry point calls this when Hotwire is installed. */
    public static void hotwireInstalled() {
        installed = true;
    }

    /** Asks the player whether to load {@code jars} now; false when Hotwire cannot, so the caller shows the restart. */
    static boolean offer(Object titleScreen, List<Path> jars, Runnable restart) {
        if (!installed || jars.isEmpty()) return false;
        try {
            Object api = type("HotwireApi").getMethod("getInstance").invoke(null);
            Object state = call("ApiStatus", call("HotwireApi", api, "getStatus"), "state");
            if (!"READY".equals(String.valueOf(state))) {
                LOGGER.info("Hotwire is {}, so the converted mods load after a restart.", state);
                return false;
            }
            boolean shown = InGameScreenFactory.showChoice(titleScreen, McI18n.literal("Hotwire"),
                    McI18n.translatable("retromod.hotwire.offer", jars.size()),
                    McI18n.translatable("gui.yes"), McI18n.translatable("gui.no"),
                    () -> plan(api, titleScreen, jars, restart), restart);
            if (shown) LOGGER.info("Offered to load {} converted mod(s) into this game with Hotwire.", jars.size());
            return shown;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            LOGGER.warn("Retromod could not reach Hotwire's API: {}", describe(e));
            return false;
        }
    }

    private static void plan(Object api, Object titleScreen, List<Path> jars, Runnable restart) {
        try {
            // Hotwire's license requires its opening prompt before any change. Retromod's next screen would cover it,
            // so while the player has not accepted it, the change waits for them.
            boolean promptWaiting = call("HotwireApi", api, "findOpeningPrompt") != null;
            call("HotwireApi", api, "showPrompt");
            if (promptWaiting) {
                planOnceAccepted(api, titleScreen, jars, restart);
                return;
            }
            requestPlan(api, titleScreen, jars, restart);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            fallBack("Hotwire's API failed: " + describe(e), restart);
        }
    }

    private static void requestPlan(Object api, Object titleScreen, List<Path> jars, Runnable restart)
            throws ReflectiveOperationException {
        Object request = type("ChangeRequest").getConstructor().newInstance();
        for (Path jar : jars) request = type("ChangeRequest").getMethod("jar", Path.class).invoke(request, jar);
        request = type("ChangeRequest").getMethod("tag", String.class).invoke(request, "retromod");
        // Hotwire completes every future on the game thread, so its answers can open screens directly.
        ((CompletableFuture<?>) type("HotwireApi").getMethod("planChange", type("ChangeRequest")).invoke(api, request))
                .whenComplete((plan, error) -> showPlan(plan, error, titleScreen, restart));
    }

    /** Waits off the game thread until the player accepts Hotwire's prompt, then plans the change on the game thread. */
    private static void planOnceAccepted(Object api, Object titleScreen, List<Path> jars, Runnable restart) {
        Thread waiter = new Thread(() -> {
            boolean accepted = waitForAcceptedPrompt(api);
            try {
                // Hotwire's futures complete on the game thread, so this one brings the next step back there.
                ((CompletableFuture<?>) call("HotwireApi", api, "awaitIdle")).whenComplete((idle, error) -> {
                    if (!accepted) {
                        fallBack("the player did not accept Hotwire's opening prompt", restart);
                        return;
                    }
                    try {
                        requestPlan(api, titleScreen, jars, restart);
                    } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
                        fallBack("Hotwire's API failed: " + describe(e), restart);
                    }
                });
            } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
                // The held jars still move into mods/ when the game closes.
                LOGGER.info("Retromod did not load the mods with Hotwire: {}. They load after a restart.", describe(e));
            }
        }, "Retromod Hotwire prompt");
        waiter.setDaemon(true);
        waiter.start();
    }

    private static boolean waitForAcceptedPrompt(Object api) {
        long end = System.nanoTime() + PROMPT_WAIT_NANOS;
        try {
            while (System.nanoTime() < end) {
                if (call("HotwireApi", api, "findOpeningPrompt") == null) return true;
                Thread.sleep(250);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            LOGGER.warn("Retromod could not read Hotwire's opening prompt: {}", describe(e));
        }
        return false;
    }

    private static void showPlan(Object plan, Throwable error, Object titleScreen, Runnable restart) {
        try {
            if (error != null || plan == null) {
                fallBack("Hotwire could not plan the change: " + describe(error), restart);
                return;
            }
            String reason = String.valueOf(call("ChangePlan", plan, "getReason"));
            if (!Boolean.TRUE.equals(call("ChangePlan", plan, "canApply"))
                    || !(reason.equals("NONE") || reason.equals("NEEDS_REOPEN"))) {
                call("ChangePlan", plan, "cancel");
                fallBack("Hotwire cannot load them now (" + reason + ")", restart);
                return;
            }
            // Adding a mod is always the player's call, so the plan applies only when they proceed.
            List<?> planLines = (List<?>) call("ChangePlan", plan, "getLines");
            String lines = String.join("\n", planLines.stream().map(String::valueOf).toList());
            InGameScreenFactory.showChoice(titleScreen, McI18n.literal("Hotwire"), McI18n.literal(lines),
                    McI18n.translatable("gui.proceed"), McI18n.translatable("gui.cancel"),
                    () -> accept(plan, titleScreen, restart),
                    () -> { cancelQuietly(plan); fallBack("the player cancelled Hotwire's plan", restart); });
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            cancelQuietly(plan);
            fallBack("Hotwire's plan failed: " + describe(e), restart);
        }
    }

    private static void accept(Object plan, Object titleScreen, Runnable restart) {
        try {
            ((CompletableFuture<?>) call("ChangePlan", plan, "accept"))
                    .whenComplete((result, error) -> finished(result, error, titleScreen, restart));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            fallBack("Hotwire could not apply the plan: " + describe(e), restart);
        }
    }

    private static void finished(Object result, Throwable error, Object titleScreen, Runnable restart) {
        try {
            if (error != null || result == null) {
                fallBack("Hotwire did not say how the change went: " + describe(error), restart);
                return;
            }
            String kind = String.valueOf(call("SwitchResult", result, "kind"));
            String message = String.valueOf(call("SwitchResult", result, "message"));
            // A change Hotwire finishes only at the next start still needs the restart.
            if (!kind.equals("DONE") || !((List<?>) call("SwitchResult", result, "atNextStart")).isEmpty()) {
                fallBack("Hotwire answered " + kind + ": " + message, restart);
                return;
            }
            LOGGER.info("Hotwire loaded the mods Retromod converted into this game. No restart is needed.");
            RestartPrompt.loadedWithoutRestart();
            InGameScreenFactory.showAlertText(titleScreen, McI18n.literal("Hotwire"), McI18n.literal(message));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            fallBack("Hotwire's answer could not be read: " + describe(e), restart);
        }
    }

    private static void fallBack(String why, Runnable restart) {
        LOGGER.info("Retromod did not load the mods with Hotwire: {}. They load after a restart.", why);
        restart.run();
    }

    private static void cancelQuietly(Object plan) {
        try {
            call("ChangePlan", plan, "cancel");
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            // The plan is dropped either way.
        }
    }

    /** Calls a no-argument method through Hotwire's public API type, which is accessible where its implementation may not be. */
    private static Object call(String apiType, Object target, String method) throws ReflectiveOperationException {
        return type(apiType).getMethod(method).invoke(target);
    }

    private static Class<?> type(String simpleName) throws ClassNotFoundException {
        return Class.forName(API + simpleName, false, HotwireLoad.class.getClassLoader());
    }

    private static String describe(Throwable error) {
        if (error == null) return "no answer";
        boolean wrapped = error instanceof InvocationTargetException || error instanceof CompletionException;
        Throwable cause = wrapped && error.getCause() != null ? error.getCause() : error;
        return cause.getClass().getSimpleName() + (cause.getMessage() != null ? ": " + cause.getMessage() : "");
    }
}
