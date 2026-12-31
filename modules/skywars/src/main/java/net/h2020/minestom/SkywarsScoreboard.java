package net.h2020.minestom;

import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.minestom.server.entity.Player;
import net.minestom.server.scoreboard.Sidebar;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** One viewer's SkyWars sidebar. {@link #lines} is the whole content as plain strings, testable without a client. */
public final class SkywarsScoreboard {

    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.legacySection();

    private final SkywarsGame game;
    private final UUID viewer;
    private final Sidebar sidebar;
    private List<String> shown = new ArrayList<>();

    SkywarsScoreboard(SkywarsGame game, UUID viewer) {
        this.game = game;
        this.viewer = viewer;
        LatticeConfig.Board board = board(game);
        String title = board == null ? "\u00a7e\u00a7lSKYWARS" : board.renderTitle(Map.of());
        this.sidebar = new Sidebar(LEGACY.deserialize(title));
        update();
    }

    private static LatticeConfig.Board board(SkywarsGame game) {
        return LatticeConfig.get().board(game.preGame() ? "skywars-waiting" : "skywars-playing");
    }

    /** The sidebar's lines for somebody, in order, top to bottom. */
    public static List<String> lines(SkywarsGame game, UUID viewer) {
        LatticeConfig.Board board = board(game);
        if (board == null || !board.enabled) return new ArrayList<>();
        Map<String, String> vars = new LinkedHashMap<>();
        vars.put("date", LatticeConfig.get().dateText());
        vars.put("id", game.gameId());
        vars.put("map", game.arena().map().name());
        vars.put("players", String.valueOf(game.playerCount()));
        vars.put("max", String.valueOf(game.maxPlayers()));
        vars.put("alive", String.valueOf(game.alive().size()));
        vars.put("teams", String.valueOf(game.teamsLeft()));
        vars.put("kills", String.valueOf(viewer == null ? 0 : game.kills(viewer)));
        vars.put("event", game.nextEvent());
        vars.put("mode", game.insane() ? "\u00a7cInsane" : "\u00a7aNormal");
        vars.put("countdown", String.valueOf(Math.max(0, (int) Math.ceil(game.countdown() / 20.0))));
        Set<String> flags = new LinkedHashSet<>();
        if (game.state() == SkywarsGame.State.COUNTDOWN) flags.add("starting");
        else if (game.state() == SkywarsGame.State.WAITING) flags.add("idle");
        if (game.teamSize() > 1) flags.add("teams");
        return board.render(vars, flags, null);
    }

    void update() {
        List<String> now = lines(game, viewer);
        if (now.size() == shown.size()) {
            for (int i = 0; i < now.size(); i++)
                if (!now.get(i).equals(shown.get(i))) sidebar.updateLineContent("l" + i, LEGACY.deserialize(now.get(i)));
        } else {
            for (int i = 0; i < shown.size(); i++) sidebar.removeLine("l" + i);
            for (int i = 0; i < now.size(); i++)
                sidebar.createLine(new Sidebar.ScoreboardLine("l" + i, LEGACY.deserialize(now.get(i)), now.size() - i));
        }
        shown = now;
    }

    void show(Player player) { sidebar.addViewer(player); }
    void hide(Player player) { sidebar.removeViewer(player); }
}
