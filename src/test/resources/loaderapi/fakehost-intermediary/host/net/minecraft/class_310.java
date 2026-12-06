package net.minecraft;

import java.util.ArrayDeque;
import java.util.Queue;
import java.util.concurrent.Executor;

/** MinecraftClient, with the client's task loop. */
public class class_310 implements Executor {
    private static final class_310 INSTANCE = new class_310();
    private final class_634 connection = new class_634();

    public static class_310 method_1551() { return INSTANCE; }
    public class_634 method_1562() { return connection; }

    private final Queue<Runnable> tasks = new ArrayDeque<>();

    @Override
    public void execute(Runnable task) { tasks.add(task); }

    /** Runs the queued tasks the way the game's loop does: it catches exceptions, not errors. */
    public void runTasks() {
        for (Runnable task; (task = tasks.poll()) != null; ) {
            try {
                task.run();
            } catch (Exception e) {
                net.fabricmc.fabric.impl.networking.IntermediaryWire.LOG.add("client task failed " + e);
            }
        }
    }
}
