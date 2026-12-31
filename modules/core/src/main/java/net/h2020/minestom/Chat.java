package net.h2020.minestom;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.minestom.server.MinecraftServer;
import net.minestom.server.entity.Player;
import net.minestom.server.event.Event;
import net.minestom.server.event.EventNode;
import net.minestom.server.event.player.PlayerChatEvent;
import net.minestom.server.event.player.PlayerDisconnectEvent;
import net.minestom.server.event.player.PlayerPacketOutEvent;
import net.minestom.server.event.player.PlayerSpawnEvent;
import net.minestom.server.network.packet.server.play.ParticlePacket;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

/** Who hears what: private messages, the party channel, blocked players, chat switched off, and the commands for it. */
public final class Chat {

    private static final long TALK_MS = 300000L;
    private static final String BLOCKED = "social.blocked";
    /** The party channel instead of the public one. */
    private static final Set<UUID> IN_PARTY = ConcurrentHashMap.newKeySet();

    private record Talk(UUID with, long until) {
        boolean open() { return System.currentTimeMillis() < until; }
    }

    /** Who a player's messages go to while a conversation is open, and who wrote to them last. */
    private static final Map<UUID, Talk> TALKING = new ConcurrentHashMap<>(), LAST = new ConcurrentHashMap<>();

    private Chat() { }

    // ---------------------------------------------------------------- events and commands

    static void install(EventNode<Event> events) {
        events.addListener(PlayerChatEvent.class, Chat::onChat);
        events.addListener(PlayerSpawnEvent.class, e -> {
            Player p = e.getPlayer();
            if (!e.isFirstSpawn() || Lobby.isBot(p)) return;
            Party.back(p);
            // after the lines of the login itself
            MinecraftServer.getSchedulerManager().buildTask(() -> { if (p.isOnline()) FriendList.joined(p); })
                    .delay(net.minestom.server.timer.TaskSchedule.tick(10)).schedule();
        });
        events.addListener(PlayerDisconnectEvent.class, e -> {
            Player p = e.getPlayer();
            if (Lobby.isBot(p)) return;
            FriendList.left(p);
            Party.quit(p);
            TALKING.remove(p.getUuid());
            LAST.remove(p.getUuid());
        });
        events.addListener(PlayerPacketOutEvent.class, e -> {
            if (!(e.getPacket() instanceof ParticlePacket packet) || Lobby.isBot(e.getPlayer())) return;
            double share = Prefs.particles(e.getPlayer().getUuid()).share;
            if (share < 1 && !keep(packet, share)) e.setCancelled(true);
        });
        MinecraftServer.getCommandManager().setUnknownCommandCallback((sender, command) ->
                sender.sendMessage(Component.text("Unknown command. Type \"/help\" for help.")));
        MinecraftServer.getCommandManager().register(
                Social.command(Party::run, Party::tab, "party", "p"),
                Social.command((p, a) -> { if (a.length == 0) Social.framed(p, "\u00a7cUsage: /party chat <message>"); else party(p, Social.join(a, 0)); },
                        (p, a) -> List.of(), "pc", "pchat"),
                Social.command(FriendList::run, FriendList::tab, "friend", "f", "friends"),
                Social.command((p, a) -> FriendList.run(p, a.length == 0 ? new String[]{"list"} : new String[]{"list", a[0]}), (p, a) -> List.of("best"), "fl"),
                Social.command(Chat::message, (p, a) -> a.length < 2 ? Social.names(p) : List.of(), "msg", "tell", "w", "whisper", "message", "m"),
                Social.command(Chat::reply, (p, a) -> List.of(), "r", "reply"),
                Social.command((p, a) -> { if (a.length == 0) p.sendMessage(Component.text("\u00a7cUsage: /boop <player>")); else message(p, new String[]{a[0], "Boop!"}); },
                        (p, a) -> a.length < 2 ? Social.names(p) : List.of(), "boop"),
                Social.command(Chat::channel, (p, a) -> a.length < 2 ? List.of("all", "party") : List.of(), "chat", "ch"),
                Social.command(Chat::all, (p, a) -> List.of(), "ac", "achat"),
                Social.command(Chat::block, (p, a) -> a.length < 2 ? List.of("add", "remove", "list", "removeall", "help") : Social.names(p), "block", "ignore"),
                Social.command(Chat::status, (p, a) -> List.of("online", "away", "busy", "offline"), "status"));
    }

    private static boolean keep(ParticlePacket packet, double share) {
        // a cloud of many is thinned out by leaving whole packets away; the choice is random, so what is left stays even
        return share > 0 && ThreadLocalRandom.current().nextDouble() < share;
    }

    private static void onChat(PlayerChatEvent e) {
        Player p = e.getPlayer();
        UUID me = p.getUuid();
        if (Lobby.isBot(p)) { e.getRecipients().removeIf(r -> !Prefs.on(r.getUuid(), Prefs.Toggle.CHAT) || blocked(r.getUuid(), me)); return; }
        Talk talk = TALKING.get(me);
        if (talk != null) {
            if (talk.open()) {
                e.setCancelled(true);
                send(p, talk.with(), e.getRawMessage());
                return;
            }
            TALKING.remove(me);
        }
        if (IN_PARTY.contains(me)) {
            e.setCancelled(true);
            if (Party.of(p) != null) { party(p, e.getRawMessage()); return; }
            IN_PARTY.remove(me);
            p.sendMessage(Component.text("\u00a7cYou are not in a party and were moved to the ALL channel."));
            return;
        }
        e.getRecipients().removeIf(r -> r != p && (!Prefs.on(r.getUuid(), Prefs.Toggle.CHAT) || blocked(r.getUuid(), me)));
        alert(e);
    }

    /** Somebody named in a line hears a ding, if they want to. */
    private static void alert(PlayerChatEvent e) {
        String words = " " + e.getRawMessage().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_]+", " ") + " ";
        for (Player r : new ArrayList<>(e.getRecipients()))
            if (r != e.getPlayer() && r.getInstance() == e.getPlayer().getInstance() && !Lobby.isBot(r)
                    && words.contains(" " + r.getUsername().toLowerCase(Locale.ROOT) + " ") && Prefs.on(r.getUuid(), Prefs.Toggle.CHAT_ALERTS)) {
                Sounds.play(r, Sounds.NOTE_PLING);
                r.sendActionBar(Component.text(e.getPlayer().getUsername() + " mentioned you!", NamedTextColor.YELLOW));
            }
    }

    // ---------------------------------------------------------------- private messages

    private static void message(Player p, String[] a) {
        if (a.length == 0) { p.sendMessage(Component.text("\u00a7cUsage: /msg <player> [message]")); return; }
        Player to = Social.online(a[0]);
        if (to == null || to != p && !FriendList.shownOnline(to)) {
            p.sendMessage(Component.text(Profiles.findByName(a[0]) != null ? "\u00a7cThat player is not online!"
                    : "\u00a7cCan't find a player by the name of '" + a[0] + "'"));
            return;
        }
        if (to == p) { p.sendMessage(Component.text("\u00a7cYou cannot message yourself!")); return; }
        if (a.length == 1) { talkTo(p, to); return; }
        send(p, to.getUuid(), Social.join(a, 1));
    }

    private static void talkTo(Player p, Player to) {
        if (!mayWrite(p, to)) return;
        TALKING.put(p.getUuid(), new Talk(to.getUuid(), System.currentTimeMillis() + TALK_MS));
        p.sendMessage(Component.text("\u00a7aOpened a chat conversation with " + Social.name(to.getUuid())
                + "\u00a7a for the next 5 minutes. Use \u00a7b/chat a\u00a7a to leave"));
    }

    private static void reply(Player p, String[] a) {
        Talk last = LAST.get(p.getUuid());
        if (last == null || !last.open()) { p.sendMessage(Component.text("\u00a7cNobody has messaged you in the past 5 minutes!")); return; }
        if (a.length == 0) {
            Player to = Social.online(last.with());
            if (to == null) p.sendMessage(Component.text("\u00a7cThat player is not online!"));
            else talkTo(p, to);
            return;
        }
        send(p, last.with(), Social.join(a, 0));
    }

    private static boolean mayWrite(Player p, Player to) {
        if (blocked(to.getUuid(), p.getUuid())) { p.sendMessage(Component.text("\u00a7cThat player blocked you!")); return false; }
        if (blocked(p.getUuid(), to.getUuid())) { p.sendMessage(Component.text("\u00a7cYou have blocked that player!")); return false; }
        if (!Prefs.allows(to, Prefs.Privacy.MESSAGES, p)) { p.sendMessage(Component.text("\u00a7cYou cannot message this player.")); return false; }
        return true;
    }

    private static void send(Player p, UUID other, String said) {
        Player to = Social.online(other);
        if (to == null) {
            TALKING.remove(p.getUuid());
            p.sendMessage(Component.text("\u00a7cThat player is not online!"));
            return;
        }
        if (!mayWrite(p, to)) return;
        String text = LobbyCommands.stripColor(said);
        p.sendMessage(Component.text("\u00a7dTo " + Social.name(other) + "\u00a77: " + text));
        to.sendMessage(Component.text("\u00a7dFrom " + Social.name(p.getUuid()) + "\u00a77: " + text));
        if (Prefs.on(other, Prefs.Toggle.PM_SOUND)) Sounds.play(to, Sounds.NOTE_PLING);
        long until = System.currentTimeMillis() + TALK_MS;
        LAST.put(other, new Talk(p.getUuid(), until));
        TALKING.computeIfPresent(p.getUuid(), (id, t) -> new Talk(t.with(), until));
    }

    // ---------------------------------------------------------------- channels

    static void party(Player p, String said) {
        Party party = Party.of(p);
        if (party == null) { Social.framed(p, "\u00a7cYou are not in a party right now."); return; }
        if (!party.mayTalk(p)) { Social.framed(p, "\u00a7cThis party is currently muted."); return; }
        String line = "\u00a79Party \u00a78> " + Social.name(p.getUuid()) + "\u00a7f: " + LobbyCommands.stripColor(said);
        for (Player to : party.online()) {
            if (to != p && blocked(to.getUuid(), p.getUuid())) continue;
            to.sendMessage(Component.text(line));
            if (to != p && Prefs.on(to.getUuid(), Prefs.Toggle.PARTY_SOUND)) Sounds.play(to, Sounds.NOTE_PLING);
        }
    }

    /** A party is over for this player: back to the public channel. */
    static void partyGone(UUID player) {
        if (!IN_PARTY.remove(player)) return;
        Player p = Social.online(player);
        if (p != null) p.sendMessage(Component.text("\u00a7cYou are not in a party and were moved to the ALL channel."));
    }

    private static void channel(Player p, String[] a) {
        UUID me = p.getUuid();
        String to = a.length == 0 ? "" : a[0].toLowerCase(Locale.ROOT);
        boolean talking = TALKING.containsKey(me);
        switch (to) {
            case "a", "all" -> {
                TALKING.remove(me);
                if (!IN_PARTY.remove(me) && !talking) p.sendMessage(Component.text("\u00a7cYou're already in this channel!"));
                else p.sendMessage(Component.text("\u00a7aYou are now in the \u00a76ALL\u00a7a channel"));
            }
            case "p", "party" -> {
                if (Party.of(p) == null) { p.sendMessage(Component.text("\u00a7cYou must be in a party to join the party channel!")); return; }
                TALKING.remove(me);
                if (!IN_PARTY.add(me) && !talking) p.sendMessage(Component.text("\u00a7cYou're already in this channel!"));
                else p.sendMessage(Component.text("\u00a7aYou are now in the \u00a76PARTY\u00a7a channel"));
            }
            default -> p.sendMessage(Component.text("\u00a7cInvalid channel! Valid channels: all, party"));
        }
    }

    /** One line to everybody, whatever channel is open. */
    private static void all(Player p, String[] a) {
        if (a.length == 0) { p.sendMessage(Component.text("\u00a7cUsage: /ac <message>")); return; }
        UUID me = p.getUuid();
        boolean party = IN_PARTY.remove(me);
        Talk talk = TALKING.remove(me);
        try {
            var players = MinecraftServer.getConnectionManager().getOnlinePlayers();
            PlayerChatEvent e = new PlayerChatEvent(p, new ArrayList<>(players), Social.join(a, 0));
            net.minestom.server.event.EventDispatcher.callCancellable(e, () -> {
                for (Player to : e.getRecipients()) to.sendMessage(e.getFormattedMessage());
            });
        } finally {
            if (party) IN_PARTY.add(me);
            if (talk != null) TALKING.put(me, talk);
        }
    }

    // ---------------------------------------------------------------- blocked players

    private static Set<UUID> blockedBy(UUID owner) {
        Set<UUID> out = new LinkedHashSet<>();
        String raw = Profiles.playerData(owner, BLOCKED);
        if (raw != null) for (String s : raw.split("\n")) try { out.add(UUID.fromString(s)); } catch (IllegalArgumentException ignored) { }
        return out;
    }

    /** Has {@code owner} blocked {@code other}? */
    static boolean blocked(UUID owner, UUID other) {
        String raw = Profiles.playerData(owner, BLOCKED);
        return raw != null && raw.contains(other.toString());
    }

    private static void saveBlocked(Player p, Set<UUID> all) {
        Profiles.setPlayerData(p, BLOCKED, all.isEmpty() ? null : String.join("\n", all.stream().map(UUID::toString).toList()));
    }

    private static void block(Player p, String[] a) {
        String sub = a.length == 0 ? "help" : a[0].toLowerCase(Locale.ROOT);
        Set<UUID> all = blockedBy(p.getUuid());
        switch (sub) {
            case "list" -> {
                if (all.isEmpty()) { p.sendMessage(Component.text("\u00a7e------ No Blocked Users ------")); return; }
                int pages = (all.size() + 9) / 10, page = 1;
                if (a.length > 1) try { page = Integer.parseInt(a[1]); } catch (NumberFormatException e) { page = 0; }
                if (page < 1 || page > pages) { p.sendMessage(Component.text("\u00a7cInvalid page number!")); return; }
                p.sendMessage(Component.text("\u00a7e------ Blocked Users (Page " + page + " of " + pages + ") ------"));
                int n = 0;
                for (UUID id : all) if (n++ / 10 == page - 1) p.sendMessage(Component.text("\u00a7e" + n + ". " + Social.name(id)));
            }
            case "removeall" -> {
                saveBlocked(p, Set.of());
                p.sendMessage(Component.text("\u00a7aRemoved " + all.size() + " player" + (all.size() == 1 ? "" : "s") + " from your block list."));
            }
            case "help" -> {
                p.sendMessage(Component.text("\u00a7aBlock commands:"));
                String[][] help = {{"add <player>", "Block a player."}, {"help", "Prints this help message."}, {"list [page]", "List blocked players."},
                        {"remove <player>", "Unblock a player."}, {"removeall", "Unblock everybody."}};
                for (String[] h : help) p.sendMessage(Component.text("\u00a7e/block " + h[0] + "\u00a77 - \u00a7b" + h[1]));
            }
            default -> {
                boolean remove = sub.equals("remove");
                String name = remove || sub.equals("add") ? a.length > 1 ? a[1] : null : a[0];
                if (name == null) { p.sendMessage(Component.text("\u00a7cUsage: /block " + sub + " <player>")); return; }
                Player on = Social.online(name);
                Profiles.Profile pr = on != null ? Profiles.get(on) : Profiles.findByName(name);
                if (pr == null) { p.sendMessage(Component.text("\u00a7cCan't find a player by the name of '" + name + "'")); return; }
                if (pr.uuid.equals(p.getUuid())) { p.sendMessage(Component.text("\u00a7cYou cannot block yourself.")); return; }
                String who = Social.name(pr.uuid);
                if (remove) {
                    if (!all.remove(pr.uuid)) { p.sendMessage(Component.text("\u00a7cYou haven't blocked that player! \u00a7b/block add Player \u00a7cto block them!")); return; }
                    p.sendMessage(Component.text("\u00a7aUnblocked " + who + "\u00a7a."));
                } else {
                    if (!all.add(pr.uuid)) { p.sendMessage(Component.text("\u00a7cYou've already blocked that player! \u00a7b/block remove Player \u00a7cto unblock them!")); return; }
                    p.sendMessage(Component.text("\u00a7aBlocked " + who + "\u00a7a."));
                    FriendList.part(p.getUuid(), pr.uuid);
                }
                saveBlocked(p, all);
            }
        }
    }

    // ---------------------------------------------------------------- online status

    private static void status(Player p, String[] a) {
        Prefs.Status to = null;
        if (a.length > 0) for (Prefs.Status s : Prefs.Status.values())
            if (s.name().equalsIgnoreCase(a[0]) || s.title.toLowerCase(Locale.ROOT).startsWith(a[0].toLowerCase(Locale.ROOT))) { to = s; break; }
        if (to == null) { SettingsMenu.openStatus(p); return; }
        setStatus(p, to);
    }

    static void setStatus(Player p, Prefs.Status to) {
        boolean was = FriendList.shownOnline(p);
        Prefs.set(p, to);
        p.sendMessage(Component.text("\u00a7aYour online status has been set to " + to.color + to.title));
        if (was && to == Prefs.Status.OFFLINE) TALKING.remove(p.getUuid());
    }
}
