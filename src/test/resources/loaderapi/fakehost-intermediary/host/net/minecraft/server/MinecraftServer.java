package net.minecraft.server;

import java.util.ArrayDeque;
import java.util.Queue;
import java.util.concurrent.Executor;

/** The server's task loop: a receiver runs as a task, so its own execute calls queue later tasks. */
public class MinecraftServer implements Executor {
    private final Queue<Runnable> tasks = new ArrayDeque<>();

    @Override
    public void execute(Runnable task) { tasks.add(task); }

    public void method_40000(Runnable task) { execute(task); }

    /** Runs the queued tasks the way the game's loop does: it catches exceptions, not errors. */
    public void runTasks() {
        for (Runnable task; (task = tasks.poll()) != null; ) {
            try {
                task.run();
            } catch (Exception e) {
                net.fabricmc.fabric.impl.networking.IntermediaryWire.LOG.add("task failed " + e);
            }
        }
    }
}
