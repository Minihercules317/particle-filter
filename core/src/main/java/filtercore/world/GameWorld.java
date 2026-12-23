package filtercore.world;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

import java.nio.file.Path;
import java.util.Optional;
import java.util.function.Supplier;

/** Reads from the game which world and dimension the player is in ({@link WorldKey} holds them) and what they look at. */
public final class GameWorld {

    private GameWorld() {}

    /** Called every client tick: updates {@link WorldKey}, whose listeners react when the world or dimension changed. */
    public static void update() {
        Minecraft mc = Minecraft.getInstance();
        String world = null;
        String dimension = null;
        Supplier<String> legacyKey = () -> null;
        if (mc.level != null) {
            dimension = mc.level.dimension().location().toString();
            ServerData server = mc.getCurrentServer();
            IntegratedServer local = mc.getSingleplayerServer();
            if (server != null) {
                WorldKey.setServer(server.ip, server.name, server.isLan(), dimension);
                return;
            }
            if (local != null) {
                Path folder = local.getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize();
                world = folder.getFileName().toString();
                String name = local.getWorldData().getLevelName();
                legacyKey = () -> WorldKey.legacyKey(folder, name); // looks at the disk: only when the world changes
            } else {
                world = "unknown";
            }
        }
        WorldKey.set(world, dimension, legacyKey);
    }

    /** The block under the crosshair, if the player is looking at one. */
    public static Optional<BlockPos> targetedBlock() {
        HitResult hit = Minecraft.getInstance().hitResult;
        if (hit instanceof BlockHitResult blockHit && hit.getType() == HitResult.Type.BLOCK) return Optional.of(blockHit.getBlockPos());
        return Optional.empty();
    }
}
