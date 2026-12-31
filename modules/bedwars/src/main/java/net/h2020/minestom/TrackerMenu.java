package net.h2020.minestom;

import net.minestom.server.MinecraftServer;
import net.minestom.server.entity.Player;
import net.minestom.server.inventory.Inventory;
import net.minestom.server.item.ItemStack;
import net.minestom.server.item.Material;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** What the compass opens in a game of Bed Wars: short messages to the team, and a tracker for an enemy team. */
public final class TrackerMenu {

    private static final String STYLE = "bedwars-tracker";
    private static final int PRICE = 2;

    /** What still has to be chosen before a message can go out. */
    private enum Choice { NONE, TEAM, RESOURCE }

    private record Message(int slot, Material icon, String text, Choice choice) { }

    private static final List<Message> MESSAGES = List.of(
            new Message(10, Material.BOOK, "Hello (\uff9f\u25e1\uff9f)/!", Choice.NONE),
            new Message(11, Material.BOOK, "I'm coming back to base!", Choice.NONE),
            new Message(12, Material.IRON_BARS, "I'm defending!", Choice.NONE),
            new Message(13, Material.IRON_SWORD, "I'm attacking", Choice.TEAM),
            new Message(14, Material.DIAMOND, "I'm collecting", Choice.RESOURCE),
            new Message(15, Material.CHEST, "I have", Choice.RESOURCE),
            new Message(20, Material.BOOK, "Thank You!", Choice.NONE),
            new Message(21, Material.BOOK, "Get back to base!", Choice.NONE),
            new Message(22, Material.IRON_BARS, "Please defend!", Choice.NONE),
            new Message(23, Material.IRON_SWORD, "Let's attack", Choice.TEAM),
            new Message(24, Material.DIAMOND, "We need", Choice.RESOURCE),
            new Message(25, Material.FEATHER, "Player incoming!!", Choice.NONE));

    private static final Map<String, Material> RESOURCES = new java.util.TreeMap<>(Map.of(
            "Iron", Material.IRON_INGOT, "Gold", Material.GOLD_INGOT, "Diamond", Material.DIAMOND, "Emerald", Material.EMERALD));

    private TrackerMenu() { }

    public static boolean isMenu(Inventory inv) { return inv != null && SettingsMenu.isMenu(inv); }

    private static void show(Player p, Inventory inv) { MenuStyle.open(p, STYLE, inv); }

    private static Inventory done(Inventory inv) {
        SettingsMenu.fill(inv, Material.GRAY_STAINED_GLASS_PANE);
        return inv;
    }

    public static Inventory build(BedwarsGame game, Player viewer) {
        Inventory inv = SettingsMenu.menu("Tracker & Communication", 3);
        SettingsMenu.put(inv, 11, SettingsMenu.item(Material.EMERALD, "\u00a7aQuick Communications",
                "\u00a77Tell your team something with", "\u00a77a single click.", "", "\u00a7eClick to open!"), (p, click) -> show(p, messages(game, p)));
        SettingsMenu.put(inv, 15, SettingsMenu.item(Material.COMPASS, "\u00a7aTracker Shop",
                "\u00a77Let your compass point at an", "\u00a77enemy team until you die.", "", "\u00a7eClick to open!"), (p, click) -> show(p, trackers(game, p)));
        return done(inv);
    }

    private static Inventory messages(BedwarsGame game, Player viewer) {
        Inventory inv = SettingsMenu.menu("Quick Communications", 5);
        for (Message m : MESSAGES) {
            String title = switch (m.choice) { case NONE -> m.text; case TEAM -> m.text + " a team!"; case RESOURCE -> m.text + " resources!"; };
            SettingsMenu.put(inv, m.slot, SettingsMenu.item(m.icon, "\u00a7a" + title, "", m.choice == Choice.NONE ? "\u00a7eClick to send!"
                    : "\u00a7eClick to choose the " + (m.choice == Choice.TEAM ? "team!" : "resource!")), (p, click) -> {
                switch (m.choice) {
                    case NONE -> say(game, p, m.text);
                    case TEAM -> show(p, teams(game, p, m.text));
                    case RESOURCE -> show(p, resources(game, m.text));
                }
            });
        }
        SettingsMenu.back(inv, 40, "Tracker & Communication", p -> show(p, build(game, p)));
        return done(inv);
    }

    private static Inventory teams(BedwarsGame game, Player viewer, String start) {
        Inventory inv = SettingsMenu.menu("Select Team", 4);
        int n = 0;
        for (String team : enemies(game, viewer)) {
            String name = TeamColors.displayName(team) + " Team";
            SettingsMenu.put(inv, cell(n++), SettingsMenu.item(TeamColors.wool(team), TeamColors.chat(team) + name, "", "\u00a7eClick to send!"),
                    (p, click) -> say(game, p, start + " " + name + "!"));
        }
        SettingsMenu.back(inv, 31, "Quick Communications", p -> show(p, messages(game, p)));
        return done(inv);
    }

    private static Inventory resources(BedwarsGame game, String start) {
        Inventory inv = SettingsMenu.menu("Select Resource", 4);
        int n = 0;
        for (Map.Entry<String, Material> r : RESOURCES.entrySet())
            SettingsMenu.put(inv, cell(n++), SettingsMenu.item(r.getValue(), "\u00a7a" + r.getKey(), "", "\u00a7eClick to send!"),
                    (p, click) -> say(game, p, start + " " + r.getKey() + "!"));
        SettingsMenu.back(inv, 31, "Quick Communications", p -> show(p, messages(game, p)));
        return done(inv);
    }

    /** Seven to a row, from the second row and column on. */
    private static int cell(int n) { return 10 + n / 7 * 9 + n % 7; }

    private static List<String> enemies(BedwarsGame game, Player p) {
        List<String> all = new ArrayList<>(game.teams().keySet());
        all.remove(game.teamOf(p.getUuid()));
        return all;
    }

    /** Green, to the team; to the whole game when everybody plays alone. */
    private static void say(BedwarsGame game, Player from, String text) {
        from.closeInventory();
        String line = "\u00a7a\u00a7lTEAM > \u00a7r" + BedwarsGame.rankName(from) + "\u00a7f: " + text;
        String team = game.teamOf(from.getUuid());
        for (Player p : game.arena().instance().getPlayers())
            if (!Lobby.isBot(p) && (game.soloMode() || team != null && team.equals(game.teamOf(p.getUuid())))) p.sendMessage(line);
    }

    private static Inventory trackers(BedwarsGame game, Player viewer) {
        Inventory inv = SettingsMenu.menu("Purchase Enemy Tracker", 4);
        int n = 0;
        for (String team : enemies(game, viewer)) {
            if (game.teamIds(team).stream().noneMatch(id -> plays(game, id))) continue;
            String no = refusal(viewer, game, team);
            SettingsMenu.put(inv, cell(n++), SettingsMenu.item(TeamColors.wool(team),
                    (no == null ? "\u00a7a" : "\u00a7c") + "Track " + TeamColors.chat(team) + TeamColors.displayName(team) + " Team",
                    "\u00a77Your compass points at the", "\u00a77nearest player of this team", "\u00a77until you die.", "",
                    "\u00a77Cost: \u00a72" + PRICE + " Emeralds", "", no == null ? "\u00a7eClick to purchase!" : no), (p, click) -> {
                String refused = purchaseTracker(p, game, team);
                if (refused != null) p.sendMessage(refused);
                show(p, trackers(game, p));
            });
        }
        if (n == 0) SettingsMenu.put(inv, 13, SettingsMenu.item(Material.LIME_STAINED_GLASS_PANE, "\u00a7aNo enemies left",
                "\u00a77There is nobody to track."), null);
        SettingsMenu.back(inv, 31, "Tracker & Communication", p -> show(p, build(game, p)));
        return done(inv);
    }

    private static boolean plays(BedwarsGame game, UUID id) {
        return !game.isOut(id) && MinecraftServer.getConnectionManager().getOnlinePlayerByUuid(id) != null;
    }

    /** Why this player cannot have a tracker for the team now, or null. */
    private static String refusal(Player p, BedwarsGame game, String team) {
        List<String> enemies = enemies(game, p);
        if (team == null || !enemies.contains(team)) return "\u00a7cYou can only track an enemy team!";
        if (team.equals(game.trackedTeam(p.getUuid()))) return "\u00a7aYou are already tracking this team!";
        if (enemies.stream().anyMatch(game::hasBed)) return "\u00a7cUnlocks when all enemy beds are destroyed!";
        if (Shop.count(p.getInventory(), Material.EMERALD) < PRICE) return "\u00a7cYou don't have enough Emeralds!";
        return null;
    }

    /** Null when it was bought, otherwise the reason it was not. */
    public static String purchaseTracker(Player p, BedwarsGame game, String team) {
        String no = refusal(p, game, team);
        if (no != null) return no;
        Shop.remove(p.getInventory(), Material.EMERALD, PRICE);
        game.setTracker(p.getUuid(), team);
        p.sendMessage("\u00a7aYour compass now points at " + TeamColors.chat(team) + TeamColors.displayName(team) + " Team\u00a7a!");
        return null;
    }
}
