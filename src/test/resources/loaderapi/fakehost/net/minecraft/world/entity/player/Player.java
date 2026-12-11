package net.minecraft.world.entity.player;

import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;

public class Player extends LivingEntity {
    private final Level level = new Level();

    public Level level() { return level; }

    public record BedSleepingProblem(Component message) {}
}
