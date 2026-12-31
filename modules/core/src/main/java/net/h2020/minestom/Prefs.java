package net.h2020.minestom;

import net.minestom.server.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/** What a player has chosen under Settings: switches, and how open they are to others. Kept in their profile. */
public final class Prefs {

    /** Switches. Each one is read where it matters; none is only for show. */
    public enum Toggle {
        CHAT("chat", true, "Chat Visibility", "Toggles ability to see chat."),
        PM_SOUND("pm-sound", true, "Private Message Sounds", "Toggle hearing a ding when you", "receive a private message."),
        PARTY_SOUND("party-sound", false, "Party Message Sounds", "Toggle hearing a ding when you", "receive a party message."),
        CHAT_ALERTS("chat-alerts", false, "Chat Alerts", "Ping and highlight your name when", "somebody mentions you in chat."),
        JOIN_MESSAGE("join-message", true, "Lobby Join Message (Self)", "Toggles the message others see when", "you join a lobby. \u00a7bMVP\u00a7c+\u00a77 only."),
        LOBBY_PROTECTION("lobby-protection", true, "/lobby Protection", "Makes you type /lobby twice to", "leave a running game."),
        FLIGHT("flight", false, "Lobby Flight", "Lets you fly in lobbies. \u00a7aVIP\u00a77 or higher."),
        PETS("pets", true, "Pet Visibility", "Toggles ability to see the pets", "of other players."),
        FRIEND_NOTICES("friend-notices", true, "Friend Notifications", "Receive messages when your fellow", "friends log in or out."),
        AUTO_QUEUE("auto-queue", false, "Auto Queue", "Puts you into the next game a few", "seconds after yours is over."),
        MAP_SELECTOR("map-selector", false, "In-Game Map Selector", "The \"Play Again\" paper opens the map", "selector instead of queueing again."),
        BLOOD("blood", false, "Blood & Gore", "Toggles blood when a player is hit.");

        final String key, title;
        final boolean def;
        final String[] about;

        Toggle(String key, boolean def, String title, String... about) {
            this.key = key;
            this.def = def;
            this.title = title;
            this.about = about;
        }
    }

    /** Who gets through at a privacy level. Staff always do. */
    public enum Who { STAFF, BEST, FRIENDS, FRIENDS_PARTY, PARTY, ANYONE }

    public record Level(String name, String color, Who who) { }

    public enum Privacy {
        MESSAGES("privacy.messages", "Private Message Privacy", "who can message you", "message you",
                Who.BEST, Who.FRIENDS, Who.FRIENDS_PARTY, Who.ANYONE),
        FRIENDS("privacy.friends", "Friend Request Privacy", "who can send you friend requests", "send you friend requests",
                Who.STAFF, Who.PARTY, Who.ANYONE),
        PARTY("privacy.party", "Party Invite Privacy", "who can send you party invites", "send you party invites",
                Who.STAFF, Who.BEST, Who.FRIENDS, Who.ANYONE),
        DUELS("privacy.duels", "Duel Invite Privacy", "who can send you duel requests", "send you duel requests",
                Who.STAFF, Who.BEST, Who.FRIENDS, Who.ANYONE);

        final String key, title, change, act;
        final List<Level> levels = new ArrayList<>();

        Privacy(String key, String title, String change, String act, Who... who) {
            this.key = key;
            this.title = title;
            this.change = change;
            this.act = act;
            // the strictest is Max, the last None, and what lies between is counted down from High
            String[] names = who.length == 3 ? new String[]{"Max", "Medium", "None"} : new String[]{"Max", "High", "Low", "None"};
            String[] colors = who.length == 3 ? new String[]{"\u00a7c", "\u00a7e", "\u00a7a"} : new String[]{"\u00a7c", "\u00a76", "\u00a7e", "\u00a7a"};
            for (int i = 0; i < who.length; i++) levels.add(new Level(names[i], colors[i], who[i]));
        }

        String sentence(Level l) {
            return switch (l.who()) {
                case STAFF -> "Only staff can " + act + ".";
                case BEST -> "Staff and best friends can " + act + ".";
                case FRIENDS -> "Staff and friends can " + act + ".";
                case FRIENDS_PARTY -> "Staff, friends and party members can " + act + ".";
                case PARTY -> "Staff and party members can " + act + ".";
                case ANYONE -> "Anyone can " + act + ".";
            };
        }
    }

    public enum Status {
        ONLINE("Online", "\u00a7a"), AWAY("Away", "\u00a7e"), BUSY("Busy", "\u00a75"), OFFLINE("Appear Offline", "\u00a77");
        final String title, color;
        Status(String title, String color) { this.title = title; this.color = color; }
    }

    /** How many particles are shown; the share of each cloud that is kept. */
    public enum Particles {
        NONE("No Particles", "\u00a7c", 0), LOW("Low", "\u00a76", 0.25), MEDIUM("Medium", "\u00a7e", 0.5), HIGH("High", "\u00a7a", 1);
        final String title, color;
        final double share;
        Particles(String title, String color, double share) { this.title = title; this.color = color; this.share = share; }
    }

    private Prefs() { }

    public static boolean on(UUID player, Toggle t) {
        String v = Profiles.playerData(player, "settings." + t.key);
        return v == null ? t.def : v.equals("true");
    }

    public static void set(Player p, Toggle t, boolean on) {
        Profiles.setPlayerData(p, "settings." + t.key, on == t.def ? null : String.valueOf(on));
    }

    public static Level level(UUID player, Privacy what) {
        String v = Profiles.playerData(player, "settings." + what.key);
        for (Level l : what.levels) if (l.who().name().equals(v)) return l;
        return what.levels.getLast();
    }

    public static void set(Player p, Privacy what, Level l) {
        Profiles.setPlayerData(p, "settings." + what.key, l == what.levels.getLast() ? null : l.who().name());
    }

    static Level next(UUID player, Privacy what) {
        List<Level> all = what.levels;
        // from open to closed and round again
        return all.get(Math.floorMod(all.indexOf(level(player, what)) - 1, all.size()));
    }

    /** May {@code from} do this to {@code to}? A bot is never open to anything. */
    public static boolean allows(Player to, Privacy what, Player from) {
        if (Lobby.isBot(to)) return false;
        if (Profiles.get(from).rank == Rank.ADMIN) return true;
        UUID a = to.getUuid(), b = from.getUuid();
        boolean friend = FriendList.areFriends(a, b), party = Party.together(a, b);
        return switch (level(a, what).who()) {
            case STAFF -> false;
            case BEST -> FriendList.isBest(a, b);
            case FRIENDS -> friend;
            case FRIENDS_PARTY -> friend || party;
            case PARTY -> party;
            case ANYONE -> true;
        };
    }

    public static Status status(UUID player) { return pick(Status.class, player, "settings.status", Status.ONLINE); }

    static void set(Player p, Status s) { Profiles.setPlayerData(p, "settings.status", s == Status.ONLINE ? null : s.name()); }

    public static Particles particles(UUID player) { return pick(Particles.class, player, "settings.particles", Particles.HIGH); }

    static void set(Player p, Particles q) { Profiles.setPlayerData(p, "settings.particles", q == Particles.HIGH ? null : q.name()); }

    private static <E extends Enum<E>> E pick(Class<E> of, UUID player, String key, E def) {
        String v = Profiles.playerData(player, key);
        if (v != null) for (E e : of.getEnumConstants()) if (e.name().equals(v.toUpperCase(Locale.ROOT))) return e;
        return def;
    }
}
