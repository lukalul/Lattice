package net.h2020.minestom;

import net.h2020.api.npc.Hologram;
import net.h2020.minestom.via.LegacyTestClient;
import net.h2020.minestom.via.LegacyTestClient.Thing;
import net.minestom.server.MinecraftServer;
import net.minestom.server.coordinate.Pos;
import net.minestom.server.entity.Entity;
import net.minestom.server.entity.Player;
import net.minestom.server.item.ItemStack;
import net.minestom.server.item.Material;

import java.util.ArrayList;
import java.util.List;

import static net.h2020.minestom.PlayTest.await;
import static net.h2020.minestom.PlayTest.check;
import static net.h2020.minestom.PlayTest.onTick;

/** What a 1.8 client has on its screen: NPCs, floating texts and blocks, and who turns red when hit. */
final class SeenTest {

    private SeenTest() { }

    private static String plain(String s) { return s.replaceAll("\u00a7.", ""); }

    /** Every NPC of the lobby one stands in: the body drawn, no name on it, and the three lines over it. */
    private static void lobby(LegacyTestClient c, Player p, String family, String when) throws Exception {
        LobbyNpcs npcs = Lobby.npcsFor(family);
        // the first visit has to wait for the world
        long since = System.currentTimeMillis();
        await(() -> p.getPosition().distance(Lobby.spawnFor(family)) < 12, 15);
        since = System.currentTimeMillis() - since;
        Thread.sleep(1200);
        int near = 0, under = 0, bodies = 0, names = 0, lines = 0;
        for (Entity e : npcs.all()) {
            if (e.getPosition().distance(p.getPosition()) > 50) continue;
            near++;
            Thing body = c.things.get(e.getEntityId());
            if (body != null && body.drawn()) bodies++;
            LegacyTestClient.Seen as = c.players.get(e.getEntityId());
            String[] team = as == null ? null : c.tags.get(as.name);
            if (team == null || !c.nameless.contains(team[2])) {
                names++;
                System.out.println("[play]   " + e.getEntityId() + " " + (as == null ? "not a player" : as.name) + " " + (team == null ? "no team" : team[2]));
            }
            NpcHologram h = npcs.hologramOf(e);
            boolean all = true;
            for (int i = 0; i < 3; i++) {
                Thing t = c.things.get(h.entityIds().get(i));
                all &= t != null && t.drawn() && t.labelShown && plain(t.label).equals(plain(h.lines().get(i)));
            }
            if (all) lines++;
            else System.out.println("[play]   " + h.lines() + " " + h.entityIds().stream().map(c.things::get).map(t -> t == null ? "none" : t.drawn() + " " + t.label).toList());
            Pos text = h.standPositions().getLast();
            if (body != null && Math.hypot(body.x - text.x(), body.z - text.z()) < 0.2 && text.y() - body.y > 1 && text.y() - body.y < 3) under++;
            else System.out.println("[play]   text at " + text + ", body at " + (body == null ? "-" : body.x + " " + body.y + " " + body.z) + ", server " + e.getPosition());
        }
        check(near > 0 && bodies == near && lines == near && under == near && names == 0, "NPCs, " + family.toLowerCase() + " lobby " + when + ": " + near
                + " near, " + bodies + " drawn, " + lines + " with all their lines, " + under + " right under them, " + names + " with a name on them, there after " + since + " ms");
    }

    /**
     * From one world to the next with a ping of 150 ms. The client has to be told to forget the old world, and is put
     * into the new one once, when the chunks within 32 blocks are there. Before that a 1.8 client does not move its
     * player on and draws it swinging between the old place and the new one, among what is left of the old world.
     */
    static void worlds() throws Exception {
        LegacyTestClient c = new LegacyTestClient("PlayOne");
        Player p = PlayTest.player("PlayOne");
        c.lag = 150;
        c.stand(2500);
        check(c.blind == 0 && c.teleports > 0, "after login: " + c.teleports + " places, " + c.blind + " before the world was there");
        check(c.chat.stream().noneMatch(l -> l.contains("maps loaded")), "nothing said about loaded maps");
        go(c, p, "the bed in the Game Menu", () -> {
            c.hold(0);
            c.use();
            await(() -> c.windowId != 0, 3);
            c.stand(300);
            c.click(11, 0, 0);
        }, () -> Lobby.BEDWARS.equals(Lobby.familyOf(p.getInstance())));
        check(p.getPosition().distance(Lobby.spawnFor(Lobby.BEDWARS)) < 3, "at the spawn of the Bed Wars lobby: " + p.getPosition());
        for (String to : new String[]{"skywars", "main", "duels", "bedwars"})
            go(c, p, "/lobby " + to, () -> c.say("/lobby " + to), () -> Lobby.familyKey(to).equals(Lobby.familyOf(p.getInstance())));
        go(c, p, "into a game", () -> c.say("/play bedwars_eight_one"), () -> Lobby.gameOf(p) != null);
        go(c, p, "back to the lobby", () -> { c.say("/lobby"); c.stand(300); if (!Lobby.isInLobby(p)) c.say("/lobby"); }, () -> Lobby.isInLobby(p));
        check(c.level == Profiles.get(p).networkLevel, "level bar " + c.level + ", profile " + Profiles.get(p).networkLevel);
        check(c.own.getOrDefault(36, -1) == 345, "compass in the first slot: " + c.own.get(36));
        int joined = c.chat.size();
        c.say("/lobby main");
        c.stand(1500);
        long lines = c.chat.subList(joined, c.chat.size()).stream().filter(l -> l.contains("joined the lobby")).count();
        check(lines <= 1, "join lines for one change of lobby: " + lines);
        c.close();
    }

    private interface Way { void take() throws Exception; }

    private static void go(LegacyTestClient c, Player p, String how, Way way, java.util.function.BooleanSupplier there) throws Exception {
        int worlds = c.worlds, places = c.teleports, blind = c.blind, doubled = c.doubled;
        c.trail = new java.util.concurrent.CopyOnWriteArrayList<>();
        way.take();
        await(there, 10);
        c.stand(2500);
        boolean ok = there.getAsBoolean() && c.worlds - worlds == 2 && c.teleports - places == 1 && c.blind == blind && c.doubled == doubled
                && Math.abs(c.x - p.getPosition().x()) + Math.abs(c.z - p.getPosition().z()) < 0.1;
        if (!ok) c.trail.stream().filter(l -> !l.contains("chunk ") && !l.contains("unload")).forEach(l -> System.out.println("[play]   " + l));
        check(ok, how + ": old world " + (c.worlds - worlds == 2 ? "forgotten" : "kept") + ", " + (c.teleports - places) + " places, "
                + (c.blind - blind) + " before the world was there, " + (c.doubled - doubled) + " chunks laid over old ones");
    }

    static void npcs() throws Exception {
        LegacyTestClient c = new LegacyTestClient("PlayOne");
        Player p = PlayTest.player("PlayOne");
        lobby(c, p, Lobby.MAIN, "after login");
        for (String family : Lobby.GAME_FAMILIES) {
            c.say("/lobby " + family.toLowerCase());
            await(() -> family.equals(Lobby.familyOf(p.getInstance())), 5);
            lobby(c, p, family, "the first time");
        }
        for (int round = 1; round <= 2; round++) {
            c.say("/lobby bedwars");
            await(() -> Lobby.BEDWARS.equals(Lobby.familyOf(p.getInstance())), 5);
            lobby(c, p, Lobby.BEDWARS, "after coming back, " + round);
            PlayTest.join(c, p, "bedwars_eight_one");
            c.say("/lobby");
            Thread.sleep(300);
            await(() -> Lobby.isInLobby(p), 5);
            lobby(c, p, Lobby.familyOf(p.getInstance()), "after a game, " + round);
        }
        // far away, so that the chunks go, and back
        Pos home = p.getPosition();
        onTick(() -> p.teleport(home.add(0, 0, 300)));
        Thread.sleep(400);
        onTick(() -> p.teleport(home));
        lobby(c, p, Lobby.familyOf(p.getInstance()), "after a walk");
        c.close();
        await(() -> !p.isOnline(), 5);
        c = new LegacyTestClient("PlayOne");
        Player again = PlayTest.player("PlayOne");
        lobby(c, again, Lobby.familyOf(again.getInstance()), "after a new connection");
        c.close();
        Thread.sleep(300);
    }

    private static boolean drawn(LegacyTestClient c, Hologram h) {
        for (int i = 0; i < h.lines().size(); i++) {
            Thing t = c.things.get(h.entityIds().get(i));
            if (t == null || !t.drawn() || !t.labelShown || !plain(t.label).equals(plain(h.lines().get(i)))) return false;
        }
        return true;
    }

    private static String state(LegacyTestClient c, Hologram h) {
        Thing t = c.things.get(h.entityIds().getFirst());
        return t == null ? "not there" : "lost " + t.lost + ", chunk there " + t.settled + ", label " + t.label + ", " + c.doubled + " chunks sent twice";
    }

    /** Flies to every text of the game and looks whether the client draws it there. */
    private static void tour(BedwarsGame g, LegacyTestClient c, Player p, String when) throws Exception {
        List<Hologram> all = new ArrayList<>(g.npcHolograms());
        int shops = all.size();
        all.addAll(g.chestHolograms());
        for (MidGenerator m : g.midGenerators()) all.add(m.hologram());
        int seen = 0, shopsSeen = 0;
        List<Hologram> left = new ArrayList<>(all);
        while (!left.isEmpty()) {
            Pos at = left.getFirst().bottom();
            onTick(() -> { p.setAllowFlying(true); p.setFlying(true); return p.teleport(at.add(0, 3, 4)); });
            // a client gets its chunks a few at a time
            await(() -> left.stream().allMatch(h -> h.bottom().distance(at) >= 24 || drawn(c, h)), 4);
            for (Hologram h : new ArrayList<>(left)) if (h.bottom().distance(at) < 24) {
                left.remove(h);
                if (!drawn(c, h)) { System.out.println("[play]   not drawn: " + h.lines() + " at " + h.bottom() + " " + state(c, h)); continue; }
                seen++;
                if (all.indexOf(h) < shops) shopsSeen++;
            }
        }
        check(shops > 0 && seen == all.size(), "texts, " + when + ": " + seen + " of " + all.size() + " drawn, " + shopsSeen + " of " + shops + " at the shops");
    }

    static void holograms() throws Exception {
        LegacyTestClient c = new LegacyTestClient("PlayOne"), d = new LegacyTestClient("PlayTwo");
        Player p = PlayTest.player("PlayOne"), watcher = PlayTest.player("PlayTwo");
        BedwarsGame g = (BedwarsGame) PlayTest.join(c, p, "bedwars_eight_one");
        await(() -> g.state() == BedwarsGame.State.PLAYING, 40);
        Thread.sleep(1000);
        for (Player o : new ArrayList<>(g.instance().getPlayers())) if (o != p) onTick(() -> { o.setInvulnerable(true); return null; });
        onTick(() -> { p.setInvulnerable(true); return null; });
        tour(g, c, p, "a player");
        tour(g, c, p, "the same round again");
        int named = 0, npcs = 0;
        for (String team : g.teams().keySet()) for (BedwarsGame.NpcKind kind : BedwarsGame.NpcKind.values()) {
            Entity npc = g.npcFor(team, kind);
            if (npc == null) continue;
            npcs++;
            if (npc.getCustomName() != null || npc.isCustomNameVisible() || c.mobLabels.containsKey(npc.getEntityId())) named++;
        }
        check(npcs > 0 && named == 0, "shopkeepers: " + named + " of " + npcs + " with a name of their own");

        MidGenerator gen = g.midGenerators().getFirst();
        onTick(() -> p.teleport(gen.position().add(2, 3, 2)));
        Thread.sleep(600);
        Thing block = null;
        for (Thing t : c.things.values()) if (t.kind == 30 && (t.head == 57 || t.head == 133)
                && Math.hypot(t.x - gen.position().x(), t.z - gen.position().z()) < 0.1) block = t;
        check(block != null && block.drawn(), "generator: the block is there, " + (block == null ? "-" : "item " + block.head));
        if (block != null) {
            double low = 1e9, high = -1e9;
            int turns = 0, before = block.yaw;
            for (int i = 0; i < 170; i++) {
                low = Math.min(low, block.y); high = Math.max(high, block.y);
                if (block.yaw != before) turns++;
                before = block.yaw;
                Thread.sleep(25);
            }
            // the block sits 1.42 over the feet of the stand that carries it
            double rest = (low + high) / 2 + 1.42 - gen.position().y();
            check(Math.abs(high - low - 0.5) < 0.05 && Math.abs(rest - 3.45) < 0.05 && turns > 50, String.format(java.util.Locale.ROOT,
                    "generator: up and down %.2f around %.2f over the pad, %d turns seen in 4 s", high - low, rest, turns));
        }
        // someone who only watches, and the player after the connection was lost
        d.say("/spectate PlayOne");
        await(() -> watcher.getInstance() == g.instance(), 5);
        tour(g, d, watcher, "a watcher");
        d.close();
        c.close();
        await(() -> !p.isOnline(), 5);
        Thread.sleep(500);
        c = new LegacyTestClient("PlayOne");
        Player back = PlayTest.player("PlayOne");
        c.say("/rejoin");
        await(() -> back.getInstance() == g.instance(), 5);
        Thread.sleep(500);
        tour(g, c, back, "after /rejoin");
        c.close();
        Thread.sleep(300);
    }

    private static int hurts(LegacyTestClient c, Entity e) { return c.hurt.getOrDefault(e.getEntityId(), 0); }

    static void hurt() throws Exception {
        LegacyTestClient c = new LegacyTestClient("PlayOne"), d = new LegacyTestClient("PlayTwo");
        Player p = PlayTest.player("PlayOne"), two = PlayTest.player("PlayTwo");
        // the lobby: a bot and a player, both hit five times
        Bot idle = onTick(() -> BotRegistry.spawn(p.getInstance(), p.getPosition().add(1.5, 0, 0)));
        idle.setBrain(null);
        for (Player victim : new Player[]{idle.entity(), two}) {
            String who = victim == two ? "a player" : "a bot";
            Pos at = p.getPosition();
            onTick(() -> victim.teleport(at.add(1.5, 0, 0)));
            onTick(() -> { victim.setHealth(20f); return null; });
            Thread.sleep(1500);
            int before = hurts(c, victim);
            // a bot walks about in a lobby by itself, a player only when pushed
            Pos stood = victim.getPosition();
            int pushes = d.pushes;
            for (int i = 0; i < 5; i++) { c.moveTo(at.x(), at.y(), at.z(), -90, 20, true); c.entity(victim.getEntityId(), 1); Thread.sleep(550); }
            check(victim.getHealth() == 20f && hurts(c, victim) == before && (victim != two || victim.getPosition().distance(stood) < 0.2 && d.pushes == pushes),
                    "lobby: " + who + " hit five times has " + victim.getHealth() + " health, " + (hurts(c, victim) - before) + " hurt animations, moved "
                            + String.format(java.util.Locale.ROOT, "%.2f", victim.getPosition().distance(stood)));
        }
        onTick(() -> { BotRegistry.remove(idle); return null; });

        BedwarsGame g = (BedwarsGame) PlayTest.join(c, p, "bedwars_eight_one");
        await(() -> g.state() == BedwarsGame.State.PLAYING, 40);
        Thread.sleep(1500);
        Player bot = null;
        for (Player o : g.instance().getPlayers()) if (o != p && Lobby.isBot(o) && g.teamOf(o.getUuid()) != null) bot = o;
        check(bot != null, "game: a bot plays");
        if (bot == null) return;
        Player victim = bot;
        Bot of = null;
        for (Bot b : BotRegistry.all()) if (b.entity() == victim) of = b;
        if (of != null) of.setBrain(null);
        Pos high = p.getPosition().withY(y -> Math.min(230, y + 60));
        onTick(() -> {
            for (int x = -3; x <= 5; x++) for (int z = -3; z <= 3; z++) g.instance().setBlock(high.add(x, -1, z), net.minestom.server.instance.block.Block.OBSIDIAN);
            p.teleport(high);
            return null;
        });
        Thread.sleep(3500);
        int seen = 0, hits = 0, own = 0;
        for (int i = 0; i < 5; i++) {
            onTick(() -> { victim.teleport(high.add(1.5, 0, 0)); victim.setHealth(20f); return null; });
            Thread.sleep(700);
            int before = hurts(c, victim);
            c.moveTo(high.x(), high.y(), high.z(), -90, 20, true);
            c.entity(victim.getEntityId(), 1);
            Thread.sleep(300);
            if (victim.getHealth() < 20f) hits++;
            if (hurts(c, victim) == before + 1) seen++;
        }
        check(hits == 5 && seen == 5, "game: a bot hit five times lost health " + hits + " times and turned red for the client " + seen + " times");
        for (int i = 0; i < 3; i++) {
            int before = hurts(c, p);
            onTick(() -> { p.setHealth(20f); p.damage(net.minestom.server.entity.damage.DamageType.GENERIC, 1f); return null; });
            Thread.sleep(700);
            if (hurts(c, p) > before) own++;
        }
        check(own == 3, "game: hurt oneself three times, the own client is told " + own + " times");
        c.close();
        d.close();
        Thread.sleep(300);
    }
}
