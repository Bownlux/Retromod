// Compile-only stub of a 26.3 host type for src/legacyapi; never packaged.
package net.minecraft.world.entity.player;

import com.mojang.authlib.GameProfile;
import net.minecraft.util.Prediction;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;

public class Player extends LivingEntity {
    public boolean isTextFilteringEnabled() { throw new UnsupportedOperationException(); }
    public void displayClientMessage(net.minecraft.network.chat.Component text, boolean overlay) { throw new UnsupportedOperationException(); }
    public net.minecraft.world.inventory.AbstractContainerMenu containerMenu;
    public Inventory getInventory() { throw new UnsupportedOperationException(); }
    public GameProfile getGameProfile() { throw new UnsupportedOperationException(); }
    public net.minecraft.server.players.NameAndId nameAndId() { throw new UnsupportedOperationException(); }
    public ItemEntity drop(ItemStack stack, boolean randomly, Prediction prediction) { throw new UnsupportedOperationException(); }
    public boolean isCreative() { throw new UnsupportedOperationException(); }
    public net.minecraft.server.permissions.PermissionSet permissions() { throw new UnsupportedOperationException(); }
    public float getLuck() { throw new UnsupportedOperationException(); }
    public double blockInteractionRange() { throw new UnsupportedOperationException(); }
    public void sendSystemMessage(net.minecraft.network.chat.Component message) { throw new UnsupportedOperationException(); }
    public com.mojang.datafixers.util.Either<BedSleepingProblem, net.minecraft.util.Unit> startSleepInBed(
            net.minecraft.world.level.block.AbstractBedBlock bed, net.minecraft.world.level.block.state.BlockState state,
            net.minecraft.world.attribute.BedRule rule, net.minecraft.core.BlockPos pos) { throw new UnsupportedOperationException(); }

    // A record on 1.21.11 and newer hosts, which keep these four of the old enum's constants.
    public static final class BedSleepingProblem {
        public static final BedSleepingProblem TOO_FAR_AWAY = null;
        public static final BedSleepingProblem OBSTRUCTED = null;
        public static final BedSleepingProblem OTHER_PROBLEM = null;
        public static final BedSleepingProblem NOT_SAFE = null;
        public BedSleepingProblem(net.minecraft.network.chat.Component message) { throw new UnsupportedOperationException(); }
        public net.minecraft.network.chat.Component message() { throw new UnsupportedOperationException(); }
    }
}
