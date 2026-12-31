package net.h2020.minestom;

import net.minestom.server.entity.Player;
import net.minestom.server.inventory.Inventory;
import net.minestom.server.item.ItemStack;
import net.minestom.server.item.Material;

import java.text.DecimalFormat;
import java.util.ArrayList;
import java.util.List;

/** A player's Bed Wars numbers, all together and by mode, and who leads in them. */
public final class BedwarsStatsMenu {

    private enum Board {
        WINS("wins", "Wins", "Games won"),
        FINAL_KILLS("final_kills", "Final Kills", "Enemies killed without a bed"),
        BEDS_BROKEN("beds_broken", "Beds Broken", "Enemy beds destroyed"),
        STAR("star", "Bed Wars Level", "Highest star");

        final String stat, title, about;

        Board(String stat, String title, String about) { this.stat = stat; this.title = title; this.about = about; }

        static Board of(String stat) {
            for (Board b : values()) if (b.stat.equalsIgnoreCase(stat)) return b;
            return WINS;
        }
    }

    private record ModePage(int slot, String id, String name) { }

    private static final List<ModePage> MODES = List.of(new ModePage(19, "bedwars_eight_one", "Solo"),
            new ModePage(21, "bedwars_eight_two", "Doubles"), new ModePage(23, "bedwars_four_three", "3v3v3v3"),
            new ModePage(25, "bedwars_four_four", "4v4v4v4"), new ModePage(31, "bedwars_duel", "Duel"));

    /** The lines of one icon: a caption and its value each, with gaps between the groups. */
    private static final class Lines {
        private final List<String> all = new ArrayList<>();

        Lines count(String caption, int value) { return text(caption, "\u00a7a" + Profiles.commas(value)); }

        /** A count with the place it holds on the server behind it. */
        Lines placed(String caption, int value, Profiles.Profile of, Board board) {
            int place = Profiles.leaderboardRank(of.uuid, board.stat);
            return text(caption, "\u00a7a" + Profiles.commas(value) + (place > 0 ? " \u00a77(#" + Profiles.commas(place) + ")" : ""));
        }

        Lines ratio(String caption, int over, int under) {
            return text(caption, "\u00a7a" + new DecimalFormat("#,##0.##").format(over / (double) Math.max(1, under)));
        }

        Lines text(String caption, String value) { all.add("\u00a77" + caption + ": " + value); return this; }

        Lines gap() { all.add(""); return this; }

        ItemStack on(String title) { return SettingsMenu.item(Material.PAPER, "\u00a7a" + title, all.toArray(String[]::new)); }
    }

    private BedwarsStatsMenu() { }

    public static boolean isMenu(Inventory inv) { return inv != null && SettingsMenu.isMenu(inv); }

    private static void show(Player p, Inventory inv) {
        SettingsMenu.fill(inv, Material.GRAY_STAINED_GLASS_PANE);
        MenuStyle.open(p, "bedwars-stats", inv);
    }

    private static void link(Inventory inv, int slot, Material icon, String title, String about, java.util.function.Consumer<Player> to) {
        SettingsMenu.put(inv, slot, SettingsMenu.item(icon, "\u00a7a" + title, "\u00a77" + about, "", "\u00a7eClick to view!"),
                (p, click) -> to.accept(p));
    }

    public static void open(Player p) { if (p != null) open(p, Profiles.get(p)); }

    /** The numbers of somebody, who need not be the one looking at them. */
    public static void open(Player viewer, Profiles.Profile of) {
        if (viewer == null || of == null) return;
        Inventory inv = SettingsMenu.menu("Bed Wars Statistics", 6);
        SettingsMenu.put(inv, 4, new Lines()
                .text("Star", BedwarsLevels.progress(of.bwStar, of.bwExp))
                .text("Coins", "\u00a7e" + Profiles.commas(of.bwCoins)).gap()
                .count("Games Played", of.bwWins + of.bwLosses)
                .placed("Wins", of.bwWins, of, Board.WINS).count("Losses", of.bwLosses).ratio("W/L Ratio", of.bwWins, of.bwLosses).gap()
                .placed("Beds Broken", of.bwBedsBroken, of, Board.BEDS_BROKEN).count("Beds Lost", of.bwBedsLost).gap()
                .count("Kills", of.bwKills).count("Deaths", of.bwDeaths)
                .placed("Final Kills", of.bwFinalKills, of, Board.FINAL_KILLS).count("Final Deaths", of.bwFinalDeaths)
                .ratio("Final K/D Ratio", of.bwFinalKills, of.bwFinalDeaths).gap()
                .count("Winstreak", of.bwWinStreak).count("Best Winstreak", of.bwBestWinStreak)
                .on("Overall Statistics"), null);
        for (ModePage m : MODES)
            link(inv, m.slot, Material.PAPER, m.name + " Statistics", "The same for " + m.name + " alone.", p -> openMode(p, of, m));
        link(inv, 45, Material.GOLDEN_APPLE, "Bed Wars Leaderboards", "The best players of this server.", BedwarsStatsMenu::openBoards);
        link(inv, 53, Material.ENDER_EYE, "Dream Calendar", "Which Dream mode is on, and when.", DreamMenu::open);
        SettingsMenu.close(inv, 49);
        show(viewer, inv);
    }

    private static void openMode(Player viewer, Profiles.Profile of, ModePage mode) {
        int[] n = of.bwModes.getOrDefault(mode.id, new int[Profiles.Profile.MODE_SIZE]);
        int wins = n[Profiles.Profile.MODE_WINS], losses = n[Profiles.Profile.MODE_LOSSES];
        int finals = n[Profiles.Profile.MODE_FINAL_KILLS], finalDeaths = n[Profiles.Profile.MODE_FINAL_DEATHS];
        Inventory inv = SettingsMenu.menu(mode.name + " Statistics", 4);
        SettingsMenu.put(inv, 13, new Lines()
                .count("Games Played", wins + losses).count("Wins", wins).count("Losses", losses).ratio("W/L Ratio", wins, losses).gap()
                .count("Beds Broken", n[Profiles.Profile.MODE_BEDS_BROKEN]).count("Beds Lost", n[Profiles.Profile.MODE_BEDS_LOST]).gap()
                .count("Kills", n[Profiles.Profile.MODE_KILLS]).count("Deaths", n[Profiles.Profile.MODE_DEATHS])
                .count("Final Kills", finals).count("Final Deaths", finalDeaths).ratio("Final K/D Ratio", finals, finalDeaths).gap()
                .count("Winstreak", n[Profiles.Profile.MODE_WINSTREAK])
                .on(mode.name + " Statistics"), null);
        SettingsMenu.back(inv, 31, "Bed Wars Statistics", p -> open(p, of));
        show(viewer, inv);
    }

    private static void openBoards(Player viewer) {
        Inventory inv = SettingsMenu.menu("Bed Wars Leaderboards", 4);
        int slot = 10;
        for (Board b : Board.values()) {
            link(inv, slot, Material.PAPER, b.title, b.about, p -> openLeaderboard(p, b.stat));
            slot += 2;
        }
        SettingsMenu.back(inv, 31, "Bed Wars Statistics", BedwarsStatsMenu::open);
        SettingsMenu.close(inv, 35);
        show(viewer, inv);
    }

    /** The ten best in one of the boards; wins when there is none of that name. */
    public static void openLeaderboard(Player viewer, String stat) {
        if (viewer == null) return;
        Board board = Board.of(stat);
        Inventory inv = SettingsMenu.menu("Bed Wars Leaderboards", 6);
        List<Profiles.TopEntry> best = Profiles.top(board.stat, 10);
        for (int i = 0; i < best.size(); i++) {
            String medal = switch (i) { case 0 -> "\u00a76"; case 1 -> "\u00a77"; case 2 -> "\u00a7c"; default -> "\u00a7a"; };
            // seven to a row, from the second column on
            SettingsMenu.put(inv, 10 + i / 7 * 9 + i % 7, SettingsMenu.item(Material.PLAYER_HEAD, medal + "#" + (i + 1) + " " + best.get(i).name(),
                    "\u00a77" + board.title + ": \u00a7e" + Profiles.commas(best.get(i).value())), null);
        }
        if (best.isEmpty()) SettingsMenu.put(inv, 22, SettingsMenu.item(Material.PAPER, "\u00a7cNobody is listed yet",
                "\u00a77Win a game of Bed Wars to be the first."), null);
        SettingsMenu.back(inv, 45, "Bed Wars Leaderboards", BedwarsStatsMenu::openBoards);
        SettingsMenu.close(inv, 49);
        show(viewer, inv);
    }
}
