package particlefilter.world;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.world.level.storage.LevelResource;

import java.nio.file.Path;

/** Reads which world and dimension the player is in from the game; {@link WorldKey} holds them. */
public final class GameWorld {

    private GameWorld() {}

    /** Called every client tick: updates {@link WorldKey}, whose listeners react when the world or dimension changed. */
    public static void update() {
        Minecraft mc = Minecraft.getInstance();
        String world = null;
        String dimension = null;
        String legacyKey = null;
        if (mc.level != null) {
            ServerData server = mc.getCurrentServer();
            IntegratedServer local = mc.getSingleplayerServer();
            if (server != null) {
                world = server.ip;
            } else if (local != null) {
                Path folder = local.getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize();
                world = folder.getFileName().toString();
                legacyKey = WorldKey.legacyKey(folder, local.getWorldData().getLevelName());
            } else {
                world = "unknown";
            }
            dimension = mc.level.dimension().location().toString();
        }
        WorldKey.set(world, dimension, legacyKey);
    }
}
