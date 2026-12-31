package net.h2020.minestom;

import net.kyori.adventure.key.Key;
import net.minestom.server.MinecraftServer;
import net.minestom.server.instance.InstanceContainer;
import net.minestom.server.world.DimensionType;

import java.util.UUID;

/**
 * Makes the worlds of lobbies and games. Each has a name of its own: a client only drops the chunks and entities of the
 * world it leaves, and only waits for the new one, when the name of the world changes.
 */
public final class Worlds {

    private Worlds() { }

    public static InstanceContainer create() {
        UUID id = UUID.randomUUID();
        InstanceContainer world = new InstanceContainer(id, DimensionType.OVERWORLD, Key.key("lattice", id.toString()));
        MinecraftServer.getInstanceManager().registerInstance(world);
        return world;
    }
}
