package net.h2020.api.core;

import net.h2020.api.game.ApiModes;
import net.h2020.minestom.GameModes;
import net.h2020.minestom.GameStart;
import net.h2020.minestom.Games;
import net.h2020.minestom.LastMode;
import net.h2020.minestom.LatticeGame;
import net.h2020.minestom.Lobby;
import net.h2020.minestom.LobbyCommands;
import net.h2020.minestom.MapCatalog;
import net.h2020.minestom.MapSelectorMenu;
import net.h2020.minestom.Party;
import net.h2020.minestom.Prefs;
import net.minestom.server.entity.Player;

/**
 * Shared end-of-game record + Play Again flow across Bed Wars, SkyWars, Duels and Practice.
 *
 * <p>Records both the core {@link LastMode} (needed by GameStart) and the api {@link LastGame} entry used by the
 * cooldown-checked requeue. {@code /playagain} and the end-screen paper route here.
 */
public final class PlayAgainFlow {

    private PlayAgainFlow() { }

    /** Record that a player finished a game of this mode on this map. */
    public static void record(Player p, GameModes.Mode mode, String map) {
        if (p == null || mode == null) return;
        LastMode.record(p, mode);
        LastGame.record(p, ApiModes.of(mode), map);
    }

    /**
     * Requeue a player for the mode they last finished, enforcing LastGame's cooldown and avoiding double-queueing.
     * Returns the message to display.
     */
    public static String requeue(Player p, MapCatalog catalog, Games games) {
        if (p == null) return "";
        LastGame.Entry e = LastGame.of(p);
        GameModes.Mode mode = null;
        if (e != null && e.mode != null) mode = GameModes.byId(e.mode.id());
        if (mode == null) mode = LastMode.of(p);
        if (mode == null) return "\u00a7cYou have not finished a game yet.";
        int cd = LastGame.cooldown(p);
        if (cd > 0) {
            return "\u00a7cYou must wait \u00a7e" + cd + "\u00a7c seconds before using /playagain again!";
        }
        LatticeGame cur = Lobby.gameOf(p);
        if (cur != null && !"PRACTICE".equalsIgnoreCase(cur.family()) && !"ENDING".equalsIgnoreCase(cur.gameState())) {
            if (!cur.isGhost(p)) return "\u00a7cYou are already in a game!";
            // out of a game that still runs: the same mode again
            GameModes.Mode same = GameModes.byId(cur.gameModeId());
            if (same != null) mode = same;
        }
        LastGame.stamp(p);
        String reply = GameStart.byMode(games, catalog, p, mode);
        return reply == null ? "" : reply;
    }

    /** The Play Again paper: the next game at once, or the map selector for those who set it so. */
    public static String paper(Player p, MapCatalog catalog, Games games) {
        LastGame.Entry e = LastGame.of(p);
        LatticeGame cur = Lobby.gameOf(p);
        GameModes.Mode mode = cur == null ? null : GameModes.byId(cur.gameModeId());
        if (mode == null) mode = e != null && e.mode != null ? GameModes.byId(e.mode.id()) : LastMode.of(p);
        if (mode != null && (mode.family().equals("BEDWARS") || mode.family().equals("SKYWARS"))
                && Prefs.on(p.getUuid(), Prefs.Toggle.MAP_SELECTOR)) {
            MapSelectorMenu.open(p, mode.id());
            return "";
        }
        return requeue(p, catalog, games);
    }

    private static final int AUTO_SECONDS = 3;
    private static MapCatalog maps;
    private static Games running;

    /** Into the next game by itself, for those who want it; a party goes where its leader goes. */
    private static void autoQueue(Player p) {
        if (Lobby.isBot(p) || maps == null || !Prefs.on(p.getUuid(), Prefs.Toggle.AUTO_QUEUE) || !Party.leads(p)) return;
        var over = p.getInstance();
        p.sendMessage(net.kyori.adventure.text.Component.text("\u00a7aAuto Queue: the next game starts for you in \u00a7e" + AUTO_SECONDS + "\u00a7a seconds."));
        net.minestom.server.MinecraftServer.getSchedulerManager().buildTask(() -> {
            if (!p.isOnline() || p.getInstance() != over) return;
            String reply = requeue(p, maps, running);
            if (!reply.isEmpty()) p.sendMessage(net.kyori.adventure.text.Component.text(reply));
        }).delay(net.minestom.server.timer.TaskSchedule.seconds(AUTO_SECONDS)).schedule();
    }

    /** Give the end-screen paper and the clickable prompt for a finished game. */
    public static void giveAndPrompt(Player p, boolean win, boolean bedWars) {
        if (p == null) return;
        PlayAgain.giveItem(p);
        PlayAgain.sendPrompt(p, win, bedWars);
        autoQueue(p);
    }

    /** Install the core /playagain hook once the api module has a catalog and games registry. */
    public static void install(MapCatalog catalog, Games games) {
        ApiModes.install();
        maps = catalog;
        running = games;
        LobbyCommands.setPlayAgainHandler(p -> requeue(p, catalog, games));
    }
}
