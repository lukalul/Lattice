package net.h2020.minestom;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.HoverEvent;
import net.minestom.server.entity.Player;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Friends. Each side keeps its own list in its profile, as best friends and nicknames are one-sided; both lists change
 * together when a friendship begins or ends. Requests are kept the same way, so one can wait for somebody offline.
 */
public final class FriendList {

    static int requestSeconds = 300;
    private static final int PAGE = 8;
    private static final String LIST = "social.friends", ASKED = "social.friend-requests", SEEN = "social.last-seen";
    private static final Object LOCK = new Object();
    /** Who was turned down or ran out lately, and may not be asked again yet. */
    private static final Map<String, Long> WAIT = new ConcurrentHashMap<>();

    /** One friend as its owner sees them. */
    record Friend(UUID id, String name, long since, boolean best, String nick) { }

    /** A request that waits; {@code until} is 0 while the one asked has not come online since. */
    private record Request(UUID from, long until) { }

    private FriendList() { }

    // ---------------------------------------------------------------- storage

    static Map<UUID, Friend> of(UUID owner) {
        Map<UUID, Friend> out = new LinkedHashMap<>();
        String raw = Profiles.playerData(owner, LIST);
        if (raw != null) for (String line : raw.split("\n")) {
            String[] f = line.split(";", 5);
            try {
                if (f.length == 5) {
                    UUID id = UUID.fromString(f[0]);
                    out.put(id, new Friend(id, f[1], Long.parseLong(f[2]), f[3].equals("1"), f[4]));
                }
            } catch (IllegalArgumentException ignored) { }
        }
        return out;
    }

    private static void save(UUID owner, Map<UUID, Friend> friends) {
        StringBuilder b = new StringBuilder();
        for (Friend f : friends.values()) {
            if (!b.isEmpty()) b.append('\n');
            b.append(f.id()).append(';').append(f.name()).append(';').append(f.since()).append(';').append(f.best() ? 1 : 0).append(';').append(f.nick());
        }
        Profiles.setPlayerData(owner, LIST, b.isEmpty() ? null : b.toString());
    }

    private static List<Request> requests(UUID owner) {
        List<Request> out = new ArrayList<>();
        String raw = Profiles.playerData(owner, ASKED);
        long now = System.currentTimeMillis();
        if (raw != null) for (String line : raw.split("\n")) {
            String[] f = line.split(";");
            try {
                long until = Long.parseLong(f[1]);
                if (until == 0 || until > now) out.add(new Request(UUID.fromString(f[0]), until));
            } catch (RuntimeException ignored) { }
        }
        return out;
    }

    private static void saveRequests(UUID owner, List<Request> all) {
        StringBuilder b = new StringBuilder();
        for (Request r : all) {
            if (!b.isEmpty()) b.append('\n');
            b.append(r.from()).append(';').append(r.until());
        }
        Profiles.setPlayerData(owner, ASKED, b.isEmpty() ? null : b.toString());
    }

    private static boolean drop(UUID owner, UUID from) {
        List<Request> all = requests(owner);
        boolean had = all.removeIf(r -> r.from().equals(from));
        if (had) saveRequests(owner, all);
        return had;
    }

    public static boolean areFriends(UUID a, UUID b) { return of(a).containsKey(b); }

    static boolean isBest(UUID owner, UUID other) {
        Friend f = of(owner).get(other);
        return f != null && f.best();
    }

    /** On the server and not hiding it. */
    static boolean shownOnline(Player p) { return p != null && Prefs.status(p.getUuid()) != Prefs.Status.OFFLINE; }

    private static void no(Player p, String line) { Social.framed(p, "\u00a7c" + line); }

    static int requestsOpen(UUID to) { return requests(to).size(); }

    // ---------------------------------------------------------------- coming and going

    static void joined(Player p) {
        UUID me = p.getUuid();
        synchronized (LOCK) {
            List<Request> all = requests(me);
            boolean waited = false;
            for (int i = 0; i < all.size(); i++) if (all.get(i).until() == 0) {
                all.set(i, new Request(all.get(i).from(), System.currentTimeMillis() + requestSeconds * 1000L));
                expireLater(me, all.get(i).from());
                waited = true;
            }
            if (waited) saveRequests(me, all);
            if (!all.isEmpty()) Social.framed(p, "\u00a7eYou have " + all.size() + " pending friend request" + (all.size() == 1 ? "" : "s")
                    + ". Use \u00a7b/f requests \u00a7eto see " + (all.size() == 1 ? "it" : "them") + "!");
        }
        Prefs.Status s = Prefs.status(me);
        if (s != Prefs.Status.ONLINE)
            p.sendMessage(Component.text("\u00a76\u00a7lREMINDER: \u00a76Your Online Status is currently set to \u00a7e\u00a7l" + s.title));
        notice(p, "joined");
    }

    static void left(Player p) {
        Profiles.setPlayerData(p, SEEN, String.valueOf(System.currentTimeMillis()));
        notice(p, "left");
    }

    private static void notice(Player p, String what) {
        if (!shownOnline(p)) return;
        for (Friend f : of(p.getUuid()).values()) {
            Player o = Social.online(f.id());
            if (o != null && o != p && Prefs.on(f.id(), Prefs.Toggle.FRIEND_NOTICES))
                o.sendMessage(Component.text("\u00a7aFriend > " + Social.shortName(p.getUuid()) + " \u00a7e" + what + "."));
        }
    }

    // ---------------------------------------------------------------- the command

    private static final String[][] HELP = {
            {"accept <player>", "Accept a friend request"},
            {"add <player>", "Add a player as a friend"},
            {"best <player>", "Make a friend a best friend, or not any more"},
            {"deny <player>", "Decline a friend request"},
            {"help", "Prints this help message"},
            {"list [page/best]", "List your friends"},
            {"nickname <player> [nickname]", "Give a friend a nickname"},
            {"notifications", "Toggle friend join and leave messages"},
            {"remove <player>", "Remove a player from your friends"},
            {"removeall", "Remove everybody but your best friends"},
            {"requests [page]", "View friend requests"},
            {"toggle", "Toggle friend requests"},
    };

    static List<String> tab(Player p, String[] typed) {
        if (typed.length < 2) {
            List<String> out = new ArrayList<>(java.util.Arrays.stream(HELP).map(h -> h[0].split(" ")[0]).toList());
            out.addAll(Social.names(p));
            return out;
        }
        if (typed.length > 2) return List.of();
        return switch (typed[0].toLowerCase(Locale.ROOT)) {
            case "add" -> Social.names(p);
            case "accept", "deny" -> requests(p.getUuid()).stream().map(r -> Profiles.get(r.from()).name).toList();
            case "remove", "best", "nickname", "nick" -> of(p.getUuid()).values().stream().map(Friend::name).toList();
            case "list" -> List.of("best");
            default -> List.of();
        };
    }

    static void run(Player p, String[] a) {
        synchronized (LOCK) {
            String sub = a.length == 0 ? "help" : a[0].toLowerCase(Locale.ROOT);
            String who = a.length > 1 ? a[1] : null;
            switch (sub) {
                case "help", "?" -> help(p);
                case "add" -> add(p, who);
                case "accept" -> accept(p, who);
                case "deny", "decline" -> deny(p, who);
                case "remove", "delete" -> remove(p, who);
                case "removeall" -> removeAll(p, who);
                case "best" -> best(p, who);
                case "nickname", "nick" -> nick(p, who, a.length > 2 ? a[2] : "");
                case "list" -> list(p, who, a.length > 2 ? a[2] : null);
                case "requests" -> requests(p, who);
                case "notifications" -> {
                    boolean on = !Prefs.on(p.getUuid(), Prefs.Toggle.FRIEND_NOTICES);
                    Prefs.set(p, Prefs.Toggle.FRIEND_NOTICES, on);
                    Social.framed(p, on ? "\u00a7aEnabled friend join and leave notifications." : "\u00a7aDisabled friend join and leave notifications.");
                }
                case "toggle" -> {
                    Prefs.Privacy what = Prefs.Privacy.FRIENDS;
                    boolean closed = Prefs.level(p.getUuid(), what).who() == Prefs.Who.STAFF;
                    Prefs.set(p, what, closed ? what.levels.getLast() : what.levels.getFirst());
                    Social.framed(p, "\u00a7a" + (closed ? "Enabled" : "Disabled") + " other player's ability to send you friend requests.");
                }
                default -> { if (a.length == 1) add(p, a[0]); else help(p); }
            }
        }
    }

    private static void help(Player p) {
        List<Component> out = new ArrayList<>();
        out.add(Social.text("\u00a7aFriend Commands:"));
        for (String[] h : HELP) out.add(Social.text("\u00a7e/f " + h[0] + "\u00a77 - \u00a7b" + h[1]));
        Social.framed(p, out.toArray(Component[]::new));
    }

    private static void add(Player p, String name) {
        if (name == null) { no(p, "Invalid usage! Valid usage: /friend add Player"); return; }
        UUID me = p.getUuid();
        Player to = Social.online(name);
        Profiles.Profile known = to != null ? Profiles.get(to) : Profiles.findByName(name);
        if (known == null) { no(p, "Can't find a player by that name!"); return; }
        UUID id = known.uuid;
        if (id.equals(me)) { no(p, "You can't add yourself as a friend!"); return; }
        if (areFriends(me, id)) { no(p, "You're already friends with this person!"); return; }
        if (requests(me).stream().anyMatch(r -> r.from().equals(id))) { accept(p, name); return; }
        if (requests(id).stream().anyMatch(r -> r.from().equals(me))) { no(p, "You've already sent a friend request to this person!"); return; }
        if (Chat.blocked(id, me)) { no(p, "This person has blocked you from sending friend requests to them!"); return; }
        Prefs.Who open = Prefs.level(id, Prefs.Privacy.FRIENDS).who();
        if (Profiles.get(p).rank != Rank.ADMIN || to != null && Lobby.isBot(to)) {
            if (open == Prefs.Who.STAFF) { no(p, "This person has friend requests disabled!"); return; }
            if (to != null && !Prefs.allows(to, Prefs.Privacy.FRIENDS, p) || to == null && open != Prefs.Who.ANYONE) {
                no(p, "You aren't allowed to send friend requests to this person!");
                return;
            }
        }
        Long wait = WAIT.get(me + ">" + id);
        if (wait != null && wait > System.currentTimeMillis()) { no(p, "Please wait before sending this person another request!"); return; }
        Profiles.get(p);
        List<Request> theirs = requests(id);
        theirs.add(new Request(me, to == null ? 0 : System.currentTimeMillis() + requestSeconds * 1000L));
        saveRequests(id, theirs);
        int minutes = Math.max(1, requestSeconds / 60);
        if (to == null || !shownOnline(to))
            Social.framed(p, "\u00a7eYou sent a friend request to " + Social.name(id) + "\u00a7e! They will have " + minutes + " minutes to accept it once they come online!");
        else Social.framed(p, "\u00a7eYou sent a friend request to " + Social.name(id) + "\u00a7e! They have " + minutes + " minutes to accept it!");
        if (to == null) return;
        expireLater(id, me);
        Social.framed(to, Social.text("\u00a7eFriend request from " + Social.name(me)), answers(p.getUsername()));
    }

    private static Component answers(String from) {
        return Social.button("\u00a7a\u00a7l[ACCEPT]", "/friend accept " + from, "\u00a7bClick to accept the friend request")
                .append(Social.text(" \u00a78- "))
                .append(Social.button("\u00a7c\u00a7l[DENY]", "/friend deny " + from, "\u00a7bClick to deny the friend request"))
                .append(Social.text(" \u00a78- "))
                .append(Social.button("\u00a77\u00a7l[BLOCK]", "/block add " + from, "\u00a7bClick to block this player"));
    }

    private static void expireLater(UUID to, UUID from) {
        Social.later(requestSeconds, () -> {
            synchronized (LOCK) {
                // one that was answered is gone, a new one has a later end
                String raw = Profiles.playerData(to, ASKED);
                boolean open = requests(to).stream().anyMatch(r -> r.from().equals(from));
                if (open || raw == null || !raw.contains(from + ";")) return;
                saveRequests(to, requests(to));
                WAIT.put(from + ">" + to, System.currentTimeMillis() + 60000L);
                Social.framed(Social.online(from), "\u00a7eYour friend request to " + Social.name(to) + "\u00a7e has expired.");
                Social.framed(Social.online(to), "\u00a7eThe friend request from " + Social.name(from) + "\u00a7e has expired.");
            }
        });
    }

    private static UUID asker(Player p, String name) {
        for (Request r : requests(p.getUuid())) if (Profiles.get(r.from()).name.equalsIgnoreCase(name)) return r.from();
        return null;
    }

    private static void accept(Player p, String name) {
        if (name == null) { no(p, "Invalid usage! Valid usage: /friend accept Player"); return; }
        UUID from = asker(p, name), me = p.getUuid();
        if (from == null) {
            no(p, "That person hasn't invited you to be friends! Try \u00a7e/friend " + name);
            return;
        }
        drop(me, from);
        drop(from, me);
        long now = System.currentTimeMillis();
        Map<UUID, Friend> mine = of(me), theirs = of(from);
        mine.put(from, new Friend(from, Profiles.get(from).name, now, false, ""));
        theirs.put(me, new Friend(me, p.getUsername(), now, false, ""));
        save(me, mine);
        save(from, theirs);
        Social.framed(p, "\u00a7aYou are now friends with " + Social.name(from));
        Social.framed(Social.online(from), "\u00a7aYou are now friends with " + Social.name(me));
    }

    private static void deny(Player p, String name) {
        if (name == null) { no(p, "Invalid usage! Valid usage: /friend deny Player"); return; }
        UUID from = asker(p, name);
        if (from == null) { no(p, name + " hasn't sent you a friend request!"); return; }
        drop(p.getUuid(), from);
        WAIT.put(from + ">" + p.getUuid(), System.currentTimeMillis() + 60000L);
        Social.framed(p, "\u00a7eDeclined " + Social.name(from) + "\u00a7e's friend request!");
    }

    /** The friend of that name or nickname, or null after telling the asker. */
    private static Friend friend(Player p, String name, String usage) {
        if (name == null) { no(p, "Invalid usage! Valid usage: /friend " + usage); return null; }
        for (Friend f : of(p.getUuid()).values())
            if (name(f).equalsIgnoreCase(name) || f.nick().equalsIgnoreCase(name)) return f;
        no(p, name + "\u00a7c isn't on your friends list!");
        return null;
    }

    /** What the friend is called now; a name can change. */
    private static String name(Friend f) {
        String now = Profiles.get(f.id()).name;
        return now == null || now.isEmpty() ? f.name() : now;
    }

    static void part(UUID a, UUID b) {
        synchronized (LOCK) {
            Map<UUID, Friend> mine = of(a), theirs = of(b);
            if (mine.remove(b) != null) save(a, mine);
            if (theirs.remove(a) != null) save(b, theirs);
        }
    }

    private static void remove(Player p, String name) {
        Friend f = friend(p, name, "remove Player");
        if (f == null) return;
        part(p.getUuid(), f.id());
        Social.framed(p, "\u00a7eYou removed " + Social.name(f.id()) + "\u00a7e from your friends list!");
    }

    private static void removeAll(Player p, String sure) {
        List<Friend> going = of(p.getUuid()).values().stream().filter(f -> !f.best()).toList();
        if (going.isEmpty()) { no(p, "You don't have any friends to remove!"); return; }
        if (!"confirm".equalsIgnoreCase(sure)) {
            Social.framed(p, Social.text("\u00a7eThis removes " + going.size() + " friend" + (going.size() == 1 ? "" : "s") + ". Best friends stay."),
                    Social.button("\u00a7c\u00a7lCLICK HERE \u00a7eto confirm.", "/friend removeall confirm", "\u00a7cThis cannot be undone"));
            return;
        }
        for (Friend f : going) part(p.getUuid(), f.id());
        Social.framed(p, "\u00a7eYou removed " + going.size() + " friend" + (going.size() == 1 ? "" : "s") + " from your friends list!");
    }

    private static void best(Player p, String name) {
        Friend f = friend(p, name, "best Player");
        if (f == null) return;
        Map<UUID, Friend> all = of(p.getUuid());
        all.put(f.id(), new Friend(f.id(), f.name(), f.since(), !f.best(), f.nick()));
        save(p.getUuid(), all);
        Social.framed(p, Social.name(f.id()) + (f.best() ? "\u00a7e is no longer a best friend!" : "\u00a7a is now a best friend!"));
    }

    private static void nick(Player p, String name, String nick) {
        Friend f = friend(p, name, "nickname Player [nickname]");
        if (f == null) return;
        String clean = LobbyCommands.stripColor(nick).replaceAll("[;\\s]", "");
        if (clean.length() > 16) { no(p, "Nicknames can only be 16 characters long!"); return; }
        Map<UUID, Friend> all = of(p.getUuid());
        all.put(f.id(), new Friend(f.id(), f.name(), f.since(), f.best(), clean));
        save(p.getUuid(), all);
        Social.framed(p, Social.name(f.id()) + (clean.isEmpty() ? "\u00a7a no longer has a nickname!" : "\u00a7a now has the nickname " + clean + "!"));
    }

    /** All friends, those online first, then by when they were last here. */
    static List<Friend> sorted(UUID owner, boolean best) {
        return of(owner).values().stream().filter(f -> !best || f.best())
                .sorted(Comparator.comparing((Friend f) -> !shownOnline(Social.online(f.id()))).thenComparing(f -> -lastSeen(f.id()))).toList();
    }

    static long lastSeen(UUID id) {
        try { return Long.parseLong(Profiles.playerData(id, SEEN)); } catch (RuntimeException e) { return 0; }
    }

    /** "is in a Bed Wars Game" and so on, with the colour it is written in. */
    static String whereabouts(UUID id) {
        Player p = Social.online(id);
        if (!shownOnline(p)) return "\u00a7cis currently offline";
        Prefs.Status s = Prefs.status(id);
        if (s != Prefs.Status.ONLINE) return "\u00a7eis currently " + s.color + s.title;
        LatticeGame g = Lobby.gameOf(p);
        if (g != null) return g.isGhost(p) && !g.holds(id) ? "\u00a7eis spectating a " + Social.game(g.family()) + " Game" : "\u00a7eis in a " + Social.game(g.family()) + " Game";
        String family = Lobby.familyOf(p.getInstance());
        if (family == null) return "\u00a7eis in an unknown realm";
        return Lobby.MAIN.equals(family) ? "\u00a7eis in the Main Lobby" : "\u00a7eis in a " + Social.game(family) + " Lobby";
    }

    static String ago(long since) {
        long s = Math.max(0, System.currentTimeMillis() - since) / 1000;
        long[] size = {86400, 3600, 60, 1};
        String[] unit = {"day", "hour", "minute", "second"};
        for (int i = 0; i < 4; i++) if (s >= size[i]) { long n = s / size[i]; return n + " " + unit[i] + (n == 1 ? "" : "s"); }
        return "a moment";
    }

    private static int page(Player p, String raw, int pages) {
        if (raw == null) return 1;
        try {
            int n = Integer.parseInt(raw);
            if (n < 1) { no(p, "Page number must be positive!"); return 0; }
            if (n > pages) { no(p, "Invalid page number!"); return 0; }
            return n;
        } catch (NumberFormatException e) {
            no(p, "Invalid page number!");
            return 0;
        }
    }

    /** A page heading with arrows to the pages before and after. */
    static Component heading(String title, int page, int pages, String command) {
        Component c = page > 1 ? Social.button("\u00a7e\u00a7l<<", command + " " + (page - 1), "\u00a7eClick to view page " + (page - 1)) : Social.text("  ");
        c = Component.text("                      ").append(c).append(Social.text(" \u00a76" + title + " (Page " + page + " of " + pages + ") "));
        return page < pages ? c.append(Social.button("\u00a7e\u00a7l>>", command + " " + (page + 1), "\u00a7eClick to view page " + (page + 1))) : c;
    }

    private static void list(Player p, String what, String then) {
        boolean best = "best".equalsIgnoreCase(what);
        List<Friend> all = sorted(p.getUuid(), best);
        if (all.isEmpty()) {
            Social.framed(p, best ? "\u00a7eYou don't have any best friends yet! Add some with \u00a7b/friend best player"
                    : "\u00a7eYou don't have any friends yet! Add some with \u00a7b/friend add player");
            return;
        }
        int pages = (all.size() + PAGE - 1) / PAGE, page = page(p, best ? then : what, pages);
        if (page == 0) return;
        List<Component> out = new ArrayList<>();
        out.add(heading(best ? "Best Friends" : "Friends", page, pages, best ? "/friend list best" : "/friend list"));
        for (Friend f : all.subList((page - 1) * PAGE, Math.min(all.size(), page * PAGE))) {
            String name = Social.shortName(f.id());
            if (f.best()) name = name.substring(0, 2) + "\u00a7l" + name.substring(2) + "\u00a7r";
            if (!f.nick().isEmpty()) name += "\u00a7r\u00a77*" + f.nick();
            boolean on = shownOnline(Social.online(f.id()));
            String hover = "\u00a7eFriends for " + ago(f.since()) + (on || lastSeen(f.id()) == 0 ? "" : "\n\u00a7eLast seen " + ago(lastSeen(f.id())) + " ago");
            out.add(Social.text(name + " " + whereabouts(f.id())).hoverEvent(HoverEvent.showText(Component.text(hover))));
        }
        Social.framed(p, out.toArray(Component[]::new));
    }

    private static void requests(Player p, String raw) {
        List<Request> all = requests(p.getUuid());
        if (all.isEmpty()) { Social.framed(p, "\u00a7eYou don't have any pending friend requests!"); return; }
        int pages = (all.size() + PAGE - 1) / PAGE, page = page(p, raw, pages);
        if (page == 0) return;
        List<Component> out = new ArrayList<>();
        out.add(heading("Friend Requests", page, pages, "/friend requests"));
        for (Request r : all.subList((page - 1) * PAGE, Math.min(all.size(), page * PAGE)))
            out.add(Social.text("\u00a7eFrom " + Social.name(r.from()) + " ").append(answers(Profiles.get(r.from()).name)));
        Social.framed(p, out.toArray(Component[]::new));
    }
}
