package net.h2020.minestom;

import net.kyori.adventure.text.Component;
import net.minestom.server.MinecraftServer;
import net.minestom.server.entity.Player;
import net.minestom.server.instance.Instance;
import net.minestom.server.timer.Task;
import net.minestom.server.timer.TaskSchedule;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** The bed in a game's hotbar: to the lobby in three seconds, unless it is clicked once more. */
public final class LeaveDelay {

    static final int SECONDS = 3;
    private static final Map<UUID, Task> GOING = new ConcurrentHashMap<>();

    private LeaveDelay() { }

    public static void click(Player p, String family) {
        UUID id = p.getUuid();
        Task going = GOING.remove(id);
        if (going != null) {
            going.cancel();
            p.sendMessage(Component.text("\u00a7c\u00a7lTeleport cancelled!"));
            return;
        }
        Instance from = p.getInstance();
        p.sendMessage(Component.text("\u00a7a\u00a7lTeleporting you to the lobby in " + SECONDS
                + " seconds... Right-click again to cancel the teleport!"));
        GOING.put(id, MinecraftServer.getSchedulerManager().buildTask(() -> {
            GOING.remove(id);
            if (p.isOnline() && p.getInstance() == from) Lobby.send(p, family);
        }).delay(TaskSchedule.seconds(SECONDS)).schedule());
    }
}
