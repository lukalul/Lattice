package net.h2020.minestom;

import net.kyori.adventure.text.Component;
import net.minestom.server.entity.Entity;
import net.minestom.server.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Sudden Death ender dragons, one per surviving team (two with Dragon Buff). Each leaves its own team alone. */
final class Dragons {

    private final BedwarsGame g;
    private final List<DragonFlight> dragons = new ArrayList<DragonFlight>();

    Dragons(BedwarsGame g) { this.g = g; }

    void spawnAll() {
        for (String team : g.aliveTeams()) {
            int n = g.upgradeLevel(team, Upgrades.DRAGON_BUFF) > 0 ? 2 : 1;
            for (int i = 0; i < n; i++) spawn(team);
        }
    }

    private void spawn(String team) {
        DragonFlight d = new DragonFlight(g.arena().instance(), g.midPoint(), () -> enemies(team));
        Entity body = d.body();
        body.setTag(net.minestom.server.tag.Tag.String("bw_label"), TeamColors.coloredName(team) + " Dragon");
        body.setCustomName(Component.text(TeamColors.coloredName(team) + " Dragon"));
        body.setCustomNameVisible(false);
        dragons.add(d);
    }

    private List<Player> enemies(String team) {
        List<Player> out = new ArrayList<Player>();
        for (Map.Entry<String, List<UUID>> e : g.teams().entrySet()) {
            if (e.getKey().equals(team)) continue;
            for (UUID id : e.getValue()) {
                Player p = MinecraftServerPlayers.byUuid(id);
                if (p != null && p.getInstance() == g.arena().instance() && !g.isOut(id) && !g.isGhost(p)) out.add(p);
            }
        }
        return out;
    }

    int count() { return dragons.size(); }

    void tick() {
        dragons.removeIf(DragonFlight::gone);
        for (DragonFlight d : dragons) d.tick();
    }

    void clear() {
        for (DragonFlight d : dragons) d.remove();
        dragons.clear();
    }
}
