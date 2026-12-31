package net.h2020.minestom;

import net.kyori.adventure.text.Component;
import net.minestom.server.entity.Player;
import net.minestom.server.instance.InstanceContainer;
import net.minestom.server.timer.Task;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Parties: players who queue, warp and talk together. One leader, any number of moderators, the rest members. A party
 * lives in memory only. Everything that changes one runs under one lock, as commands come from several threads.
 */
public final class Party {

    /** How long an invite is good for, and how long somebody who lost the connection may take to come back. */
    static int inviteSeconds = 60, awaySeconds = 300, pollSeconds = 30;
    static final int MOST = 100, WARP_MOST = 10;

    private static final Object LOCK = new Object();
    private static final Map<UUID, Party> OF = new ConcurrentHashMap<>();
    /** Every party there is, those of one player with open invites too. */
    private static final Set<Party> ALL = ConcurrentHashMap.newKeySet();

    private record Invite(UUID by, Task end) { }

    private UUID leader;
    private final Set<UUID> mods = new LinkedHashSet<>();
    /** Everybody, the leader too, in the order they came. */
    private final Set<UUID> members = new LinkedHashSet<>();
    private final Map<UUID, Invite> invites = new LinkedHashMap<>();
    private final Map<UUID, Task> away = new LinkedHashMap<>();
    private boolean muted, allInvite, privateGame;
    /** Open to everybody up to this many, 0 for invited ones only. */
    private int openTo;
    private Poll poll;

    private static final class Poll {
        final String question;
        final String[] answers;
        final Map<UUID, Integer> votes = new LinkedHashMap<>();
        Task end;
        Poll(String question, String[] answers) { this.question = question; this.answers = answers; }
    }

    private Party(UUID leader) {
        this.leader = leader;
        members.add(leader);
        OF.put(leader, this);
        ALL.add(this);
    }

    // ---------------------------------------------------------------- what others ask

    public static Party of(UUID player) { return player == null ? null : OF.get(player); }

    public static Party of(Player player) { return player == null ? null : OF.get(player.getUuid()); }

    /** True for two different members of one party. */
    public static boolean together(UUID a, UUID b) {
        Party p = of(a);
        return p != null && !a.equals(b) && p == of(b);
    }

    public UUID leader() { return leader; }
    public boolean isLeader(UUID id) { return leader.equals(id); }
    public boolean isModerator(UUID id) { return mods.contains(id); }
    public int size() { synchronized (LOCK) { return members.size(); } }
    public List<UUID> members() { synchronized (LOCK) { return new ArrayList<>(members); } }
    public boolean privateGame() { return privateGame; }
    public boolean allInvite() { return allInvite; }
    public boolean muted() { return muted; }

    /** Those who are here right now, the leader first. */
    public List<Player> online() {
        List<Player> out = new ArrayList<>();
        Player first = Social.online(leader);
        if (first != null) out.add(first);
        for (UUID id : members()) {
            Player p = id.equals(leader) ? null : Social.online(id);
            if (p != null) out.add(p);
        }
        return out;
    }

    private void tell(String... lines) { for (Player p : online()) Social.framed(p, lines); }

    private void tellOthers(UUID not, String... lines) { for (Player p : online()) if (!p.getUuid().equals(not)) Social.framed(p, lines); }

    private static void no(Player p, String line) { Social.framed(p, "\u00a7c" + line); }

    // ---------------------------------------------------------------- queueing

    /** Why a party cannot play this, or null. {@code player} is the one who clicked. */
    /** Nobody else decides where this player goes. */
    public static boolean leads(Player player) {
        Party party = of(player);
        return party == null || party.size() < 2 || party.isLeader(player.getUuid());
    }

    static String denial(Player player, GameModes.Mode mode) {
        Party party = of(player);
        if (party == null) return null;
        int size = party.size();
        if (party.privateGame && size < 2 && party.isLeader(player.getUuid()))
            return "\u00a7cYou can't start a private game with only yourself in the party!";
        if (size < 2) return null;
        if (!party.isLeader(player.getUuid()))
            return "\u00a7cOnly the party leader can warp you into a game! Have them click an NPC or use \u00a7b/party leave";
        String game = "\u00a7b" + Social.game(mode.family()) + "\u00a7c: \u00a7b" + mode.displayName();
        for (UUID id : party.members())
            if (Social.online(id) == null)
                return "\u00a7cYour party can't queue for " + game + " \u00a7cbecause " + Social.name(id) + "\u00a7c isn't online!";
        int most = most(party, mode);
        if (most < 2) return "\u00a7cYou cannot be in a party to play \u00a7b" + Social.game(mode.family()) + ": " + mode.displayName() + "\u00a7c!";
        if (size > most) return "\u00a7cYour party is too large to play " + game + "\u00a7c!\n\u00a7cThe maximum party size for this mode is " + most + " players.";
        return null;
    }

    /** A party stays on one team; in a duel its two members face each other, and a private game is all theirs. */
    private static int most(Party party, GameModes.Mode mode) {
        if (mode.family().equals("PRACTICE")) return 1;
        if (mode.family().equals("DUELS") || mode.id().equals("bedwars_duel")) return 2;
        return party.privateGame ? mode.maxPlayers() : mode.teamSize();
    }

    // ---------------------------------------------------------------- coming and going

    static void quit(Player p) {
        synchronized (LOCK) {
            for (Party other : ALL) {
                Invite asked = other.invites.remove(p.getUuid());
                if (asked != null) { asked.end().cancel(); other.disbandIfEmpty(); }
            }
            Party party = of(p);
            if (party == null) return;
            UUID id = p.getUuid();
            if (party.members.size() < 2) { party.close(); return; }
            int minutes = Math.max(1, awaySeconds / 60);
            String who = Social.name(id);
            if (party.isLeader(id)) party.tellOthers(id, "\u00a7eThe party leader, " + who + " \u00a7ehas disconnected, they have \u00a7c" + minutes
                    + " \u00a7eminutes to rejoin before the party is disbanded.");
            else party.tellOthers(id, who + " \u00a7ehas disconnected, they have \u00a7c" + minutes
                    + " \u00a7eminutes to rejoin before they are removed from the party.");
            Task before = party.away.put(id, Social.later(awaySeconds, () -> party.stayedAway(id)));
            if (before != null) before.cancel();
            boolean nobody = party.members.stream().allMatch(m -> m.equals(id) || Social.online(m) == null);
            if (nobody) party.close();
        }
    }

    static void back(Player p) {
        synchronized (LOCK) {
            Party party = of(p);
            Task wait = party == null ? null : party.away.remove(p.getUuid());
            if (wait != null) wait.cancel();
        }
    }

    private void stayedAway(UUID id) {
        synchronized (LOCK) {
            if (away.remove(id) == null || of(id) != this) return;
            if (isLeader(id)) {
                tell("\u00a7cThe party was disbanded because the party leader disconnected.");
                close();
                return;
            }
            String who = Social.name(id);
            out(id);
            tell(who + " \u00a7ewas removed from your party because they disconnected.");
            disbandIfEmpty();
        }
    }

    private void out(UUID id) {
        members.remove(id);
        mods.remove(id);
        OF.remove(id, this);
        Task wait = away.remove(id);
        if (wait != null) wait.cancel();
        Chat.partyGone(id);
    }

    private void close() {
        for (UUID id : members()) out(id);
        for (Invite i : invites.values()) i.end().cancel();
        invites.clear();
        if (poll != null) poll.end.cancel();
        poll = null;
        ALL.remove(this);
    }

    private void disbandIfEmpty() {
        if (members.size() > 1 || !invites.isEmpty() || openTo > 0 || !ALL.contains(this)) return;
        tell("\u00a7cThe party was disbanded because all invites expired and the party was empty.");
        close();
    }

    // ---------------------------------------------------------------- the command

    private static final String[][] HELP = {
            {"accept <player>", "Accept a party invite"},
            {"chat <message>", "Talk to your party"},
            {"demote <player>", "Make a moderator a member again"},
            {"disband", "End the party"},
            {"invite <player>", "Invite somebody to your party"},
            {"join <player>", "Join the open party of a player"},
            {"kick <player>", "Remove somebody from the party"},
            {"kickoffline", "Remove those who are offline"},
            {"leave", "Leave your party"},
            {"list", "Who is in your party"},
            {"mute", "Only moderators and the leader can talk"},
            {"open [players]", "Let everybody join, up to that many"},
            {"poll <question>/<answer>/<answer>", "Ask your party something"},
            {"private", "Play only with your party"},
            {"promote <player>", "Make a member a moderator, a moderator the leader"},
            {"settings", "The settings of your party"},
            {"transfer <player>", "Make somebody else the leader"},
            {"warp", "Bring your party to you"},
    };

    static List<String> tab(Player p, String[] typed) {
        if (typed.length < 2) {
            List<String> out = new ArrayList<>(Arrays.stream(HELP).map(h -> h[0].split(" ")[0]).toList());
            out.addAll(Social.names(p));
            return out;
        }
        Party party = of(p);
        return switch (typed[0].toLowerCase(Locale.ROOT)) {
            case "kick", "remove", "promote", "demote", "transfer" -> party == null ? List.of()
                    : party.members().stream().filter(id -> !id.equals(p.getUuid())).map(id -> Profiles.get(id).name).toList();
            case "accept", "deny" -> ALL.stream().filter(o -> o.invites.containsKey(p.getUuid())).map(o -> Profiles.get(o.leader).name).toList();
            case "invite", "join" -> Social.names(p);
            case "settings", "setting" -> typed.length == 2 ? List.of("allinvite", "private", "mute") : List.of("true", "false");
            default -> List.of();
        };
    }

    static void run(Player p, String[] a) {
        synchronized (LOCK) {
            String sub = a.length == 0 ? "help" : a[0].toLowerCase(Locale.ROOT);
            String who = a.length > 1 ? a[1] : null;
            switch (sub) {
                case "help", "?" -> help(p);
                case "invite", "add" -> {
                    if (who == null) no(p, "Usage: /party invite <player>");
                    else invite(p, Arrays.copyOfRange(a, 1, a.length));
                }
                case "accept" -> accept(p, who, false);
                case "join" -> accept(p, who, true);
                case "deny", "decline" -> deny(p, who);
                case "leave", "quit" -> leave(p);
                case "list", "members" -> list(p);
                case "promote" -> promote(p, who);
                case "demote" -> demote(p, who);
                case "transfer" -> transfer(p, who);
                case "kick", "remove" -> kick(p, who);
                case "kickoffline", "removeoffline" -> kickOffline(p);
                case "warp" -> warp(p);
                case "disband" -> disband(p);
                case "mute" -> mute(p);
                case "poll" -> poll(p, Social.join(a, 1));
                case "answer" -> vote(p, who);
                case "private" -> option(p, "Private Game", null);
                case "open", "stream" -> open(p, who);
                case "settings", "setting" -> settings(p, who, a.length > 2 ? a[2] : null);
                case "chat", "c" -> {
                    if (who == null) no(p, "Usage: /party chat <message>");
                    else Chat.party(p, Social.join(a, 1));
                }
                default -> invite(p, a);
            }
        }
    }

    private static void help(Player p) {
        List<Component> out = new ArrayList<>();
        out.add(Social.text("\u00a7aParty Commands:"));
        for (String[] h : HELP) out.add(Social.text("\u00a7e/p " + h[0] + "\u00a77 - \u00a7b" + h[1]));
        Social.framed(p, out.toArray(Component[]::new));
    }

    private boolean mayInvite(UUID id) { return isLeader(id) || isModerator(id) || allInvite; }

    private static void invite(Player p, String[] names) {
        if (names.length > 10) { no(p, "You can only invite up to 10 people at once!"); return; }
        Party party = of(p);
        if (party != null && !party.mayInvite(p.getUuid())) { no(p, "You are not allowed to invite players."); return; }
        for (String name : names) {
            Player to = Social.online(name);
            if (to == null || to != p && !FriendList.shownOnline(to)) {
                no(p, Profiles.findByName(name) == null ? "Couldn't find a player with that name!"
                        : "You cannot invite that player since they're not online.");
                continue;
            }
            if (to == p) { no(p, "You cannot party yourself!"); continue; }
            party = of(p);
            UUID id = to.getUuid();
            if (party != null && party.members.contains(id)) { Social.framed(p, Social.name(id) + " \u00a7cis already in the party."); continue; }
            if (party != null && party.invites.containsKey(id)) { Social.framed(p, Social.name(id) + " \u00a7chas already been invited to the party."); continue; }
            if (Chat.blocked(id, p.getUuid())) { no(p, "You cannot invite that player since they have blocked you."); continue; }
            if (!Prefs.allows(to, Prefs.Privacy.PARTY, p)) { no(p, "You cannot invite that player."); continue; }
            if (party == null) party = new Party(p.getUuid());
            if (party.members.size() + party.invites.size() >= MOST) { no(p, "This party is full!"); return; }
            Party mine = party;
            mine.invites.put(id, new Invite(p.getUuid(), Social.later(inviteSeconds, () -> mine.expired(id))));
            String by = Social.name(p.getUuid());
            mine.tell(by + " \u00a7einvited " + Social.name(id) + " \u00a7eto the party! They have \u00a7c" + inviteSeconds + " \u00a7eseconds to accept.");
            String whose = mine.isLeader(p.getUuid()) ? " \u00a7ehas invited you to join their party!"
                    : " \u00a7ehas invited you to join " + Social.name(mine.leader) + "\u00a7e's party!";
            String run = "/party accept " + p.getUsername();
            Social.framed(to, Social.button(by + whose + "\n\u00a7eYou have \u00a7c" + inviteSeconds + " \u00a7eseconds to accept. \u00a76Click here to join!",
                    run, "Click to run\n" + run));
        }
    }

    private void expired(UUID to) {
        synchronized (LOCK) {
            Invite i = invites.remove(to);
            if (i == null) return;
            tell("\u00a7eThe party invite to " + Social.name(to) + " \u00a7ehas expired");
            Social.framed(Social.online(to), "\u00a7eThe party invite from " + Social.name(i.by()) + " \u00a7ehas expired.");
            disbandIfEmpty();
        }
    }

    /** The party that invited {@code p}, by the name of whoever asked or of its leader. */
    private static Party invitedBy(Player p, String name) {
        for (Party party : ALL) {
            Invite i = party.invites.get(p.getUuid());
            if (i != null && (Profiles.get(i.by()).name.equalsIgnoreCase(name) || Profiles.get(party.leader).name.equalsIgnoreCase(name))) return party;
        }
        return null;
    }

    private static void accept(Player p, String name, boolean join) {
        if (name == null) { no(p, join ? "Usage: /party join <player>" : "Usage: /party accept <inviter>"); return; }
        Party party = invitedBy(p, name);
        if (party == null) {
            Player host = Social.online(name);
            Party open = of(host);
            if (open != null && open.openTo > 0 && open != of(p)) party = open;
        }
        Party mine = of(p);
        if (mine != null && (mine == party || mine.members.size() > 1)) {
            no(p, "You're already in a party, leave it to accept this invite!");
            return;
        }
        if (party == null) { no(p, "You don't have an invite to that player's party."); return; }
        if (party.members.size() >= (party.openTo > 0 ? party.openTo : MOST)) { no(p, "This party is full!"); return; }
        if (mine != null) mine.close();
        Invite i = party.invites.remove(p.getUuid());
        if (i != null) i.end().cancel();
        party.tell(Social.name(p.getUuid()) + " \u00a7ejoined the party.");
        List<String> with = new ArrayList<>();
        for (UUID id : party.members()) if (!id.equals(party.leader)) with.add(Social.name(id));
        party.members.add(p.getUuid());
        OF.put(p.getUuid(), party);
        String joined = "\u00a7eYou have joined " + Social.name(party.leader) + "'s \u00a7eparty!";
        if (with.isEmpty()) Social.framed(p, joined);
        else Social.framed(p, joined, "", "\u00a7eYou'll be partying with: " + String.join("\u00a7e, ", with));
    }

    private static void deny(Player p, String name) {
        Party party = name == null ? null : invitedBy(p, name);
        if (party == null) { no(p, "You don't have an invite to that player's party."); return; }
        party.invites.remove(p.getUuid()).end().cancel();
        Social.framed(p, "\u00a7eYou declined the party invite from " + Social.name(party.leader) + "\u00a7e.");
        party.disbandIfEmpty();
    }

    private static void leave(Player p) {
        Party party = of(p);
        if (party == null) { no(p, "You are not in a party."); return; }
        UUID id = p.getUuid();
        boolean led = party.isLeader(id);
        party.out(id);
        Social.framed(p, "\u00a7eYou left the party.");
        if (party.members.isEmpty()) { party.close(); return; }
        if (led) {
            UUID next = party.members().stream().filter(m -> party.isModerator(m) && Social.online(m) != null).findFirst()
                    .orElseGet(() -> party.members().stream().filter(m -> Social.online(m) != null).findFirst().orElse(null));
            if (next == null) { party.close(); return; }
            party.leader = next;
            party.mods.remove(next);
            party.tell("\u00a7eThe party was transferred to " + Social.name(next) + " \u00a7ebecause " + Social.name(id) + " \u00a7eleft");
        } else party.tell(Social.name(id) + " \u00a7ehas left the party.");
        party.disbandIfEmpty();
    }

    private static void list(Player p) {
        Party party = of(p);
        if (party == null) { no(p, "You are not currently in a party."); return; }
        List<String> out = new ArrayList<>();
        out.add("\u00a76Party Members (" + party.members.size() + ")");
        out.add("\u00a7f");
        out.add("\u00a7eParty Leader: " + Social.name(party.leader) + " " + dot(party.leader));
        StringBuilder mods = new StringBuilder(), rest = new StringBuilder();
        for (UUID id : party.members)
            if (!party.isLeader(id)) (party.isModerator(id) ? mods : rest).append(Social.name(id)).append(dot(id).replace("\u25cf", " \u25cf "));
        if (!mods.isEmpty()) { out.add(""); out.add("\u00a7eParty Moderators: " + mods); }
        if (!rest.isEmpty()) { out.add(""); out.add("\u00a7eParty Members: " + rest); }
        Social.framed(p, out.toArray(String[]::new));
    }

    private static String dot(UUID id) { return (Social.online(id) != null ? "\u00a7a" : "\u00a7c") + "\u25cf"; }

    /** The party this player leads, or null after telling them why not. */
    private static Party led(Player p) {
        Party party = of(p);
        if (party == null) no(p, "You are not in a party right now.");
        else if (!party.isLeader(p.getUuid())) no(p, "You are not this party's leader!");
        else return party;
        return null;
    }

    /** The member of that name, or null after telling the asker that there is none. */
    private UUID member(Player p, String name) {
        for (UUID id : members) if (Profiles.get(id).name.equalsIgnoreCase(name)) return id;
        no(p, Social.online(name) == null && Profiles.findByName(name) == null ? "Couldn't find a player with that name!"
                : "That player is not in your party!");
        return null;
    }

    private static void promote(Player p, String name) {
        Party party = led(p);
        if (party == null) return;
        if (name == null) { no(p, "Usage: /party promote <user>"); return; }
        UUID id = party.member(p, name);
        if (id == null) return;
        if (party.isLeader(id)) { no(p, "You can't promote yourself!"); return; }
        String by = Social.name(p.getUuid()), who = Social.name(id);
        if (party.mods.add(id)) { party.tell(by + "\u00a7e has promoted " + who + " \u00a7eto Party Moderator"); return; }
        party.mods.remove(id);
        party.mods.add(p.getUuid());
        party.leader = id;
        party.tell(by + "\u00a7e has promoted " + who + " \u00a7eto Party Leader\n" + by + " \u00a7eis now a Party Moderator");
    }

    private static void demote(Player p, String name) {
        Party party = led(p);
        if (party == null) return;
        if (name == null) { no(p, "Usage: /party demote <user>"); return; }
        UUID id = party.member(p, name);
        if (id == null) return;
        if (!party.mods.remove(id)) { no(p, "You can't demote a non-moderator!"); return; }
        party.tell(Social.name(p.getUuid()) + "\u00a7e has demoted " + Social.name(id) + " \u00a7eto Party Member");
    }

    private static void transfer(Player p, String name) {
        Party party = led(p);
        if (party == null) return;
        if (name == null) { no(p, "Usage: /party transfer <player>"); return; }
        UUID id = party.member(p, name);
        if (id == null) return;
        if (party.isLeader(id)) { no(p, "You can't transfer the party to yourself!"); return; }
        party.leader = id;
        party.mods.remove(id);
        party.tell("\u00a7eThe party was transferred to " + Social.name(id) + " \u00a7eby " + Social.name(p.getUuid()));
    }

    private static void kick(Player p, String name) {
        Party party = of(p);
        if (party == null) { no(p, "You are not in a party right now."); return; }
        UUID me = p.getUuid();
        if (!party.isLeader(me) && !party.isModerator(me)) { no(p, "You are not this party's leader!"); return; }
        if (name == null) { no(p, "Usage: /party kick <member>"); return; }
        UUID id = party.member(p, name);
        if (id == null) return;
        if (id.equals(me)) { no(p, "You cannot kick yourself out of the party!"); return; }
        // a moderator removes members only
        if (!party.isLeader(me) && (party.isLeader(id) || party.isModerator(id))) { no(p, "You are not this party's leader!"); return; }
        String who = Social.name(id);
        party.out(id);
        Social.framed(Social.online(id), "\u00a7eYou have been kicked from the party by " + Social.name(me) + " \u00a7e");
        party.tell(who + " \u00a7ehas been removed from the party.");
        party.disbandIfEmpty();
    }

    private static void kickOffline(Player p) {
        Party party = led(p);
        if (party == null) return;
        List<String> gone = new ArrayList<>();
        for (UUID id : party.members()) if (Social.online(id) == null) { gone.add(Social.name(id)); party.out(id); }
        if (gone.isEmpty()) { no(p, "No offline players to kick!"); return; }
        party.tell("\u00a7eKicked " + String.join("\u00a7e, ", gone) + "\u00a7e because they were offline.");
        party.disbandIfEmpty();
    }

    private static void disband(Player p) {
        Party party = of(p);
        if (party == null) { no(p, "You are not in a party right now."); return; }
        if (!party.isLeader(p.getUuid())) { no(p, "You are not allowed to disband this party."); return; }
        party.tell(Social.name(p.getUuid()) + " \u00a7ehas disbanded the party!");
        party.close();
    }

    private static void mute(Player p) {
        Party party = led(p);
        if (party == null) return;
        party.muted = !party.muted;
        if (party.muted) party.tell("\u00a7cThe party is now muted. \n\u00a7eOnly Party Mods, Staff and the Leader will be able to chat.");
        else party.tell("\u00a7aThe party is no longer muted.");
    }

    /** May this member talk while the party is muted? */
    boolean mayTalk(Player p) {
        return !muted || isLeader(p.getUuid()) || isModerator(p.getUuid()) || Profiles.get(p).rank == Rank.ADMIN;
    }

    private static void option(Player p, String what, String value) {
        Party party = led(p);
        if (party == null) return;
        boolean invites = what.equals("All Invite"), now = invites ? party.allInvite : party.privateGame;
        boolean on = value == null ? !now : value.equalsIgnoreCase("true") || value.equalsIgnoreCase("on");
        if (invites) party.allInvite = on;
        else party.privateGame = on;
        party.tell(Social.name(p.getUuid()) + (on ? " \u00a7aenabled " : " \u00a7cdisabled ") + what);
    }

    private static void settings(Player p, String what, String value) {
        if (what == null) {
            Social.framed(p, "\u00a76Party Settings",
                    "\u00a7e/p settings allinvite \u00a78- \u00a77Lets every member invite others",
                    "\u00a7e/p private \u00a78- \u00a77Games are played by your party alone",
                    "\u00a7e/p mute \u00a78- \u00a77Only moderators and the leader can talk");
            return;
        }
        switch (what.toLowerCase(Locale.ROOT)) {
            case "allinvite" -> option(p, "All Invite", value);
            case "private", "privategame" -> option(p, "Private Game", value);
            case "mute" -> mute(p);
            default -> settings(p, null, null);
        }
    }

    private static void open(Player p, String count) {
        Party party = of(p);
        if (party != null && !party.isLeader(p.getUuid())) { no(p, "You are not this party's leader!"); return; }
        int most = 0;
        if (count == null) most = party != null && party.openTo > 0 ? 0 : MOST;
        else if (!count.equalsIgnoreCase("close")) {
            try { most = Integer.parseInt(count); } catch (NumberFormatException e) { most = -1; }
            if (most < 2 || most > MOST) { no(p, "Usage: /party open [2-" + MOST + "]"); return; }
        }
        if (party == null) party = new Party(p.getUuid());
        party.openTo = most;
        if (most > 0) party.tell("\u00a7eThe party is open to everybody, up to \u00a7b" + most + "\u00a7e players. They join with \u00a76/party join " + p.getUsername());
        else { party.tell("\u00a7eThe party is no longer open to everybody."); party.disbandIfEmpty(); }
    }

    // ---------------------------------------------------------------- polls

    private static void poll(Player p, String text) {
        Party party = led(p);
        if (party == null) return;
        String[] parts = Arrays.stream(text.split("/")).map(String::trim).filter(s -> !s.isEmpty()).toArray(String[]::new);
        if (parts.length < 3 || parts.length > 5) { no(p, "Usage: /party poll <question>/<answer>/<answer>[/<answer>/<answer>]"); return; }
        for (int i = 1; i < parts.length; i++)
            if (parts[i].length() > 20) { no(p, "Each answer can only be 20 characters long."); return; }
        if (party.poll != null) { no(p, "There is already an ongoing poll!"); return; }
        Poll poll = new Poll(parts[0], Arrays.copyOfRange(parts, 1, parts.length));
        party.poll = poll;
        poll.end = Social.later(pollSeconds, () -> { synchronized (LOCK) { party.result(poll, false); } });
        List<Component> out = new ArrayList<>();
        out.add(Social.text(Social.name(p.getUuid()) + "\u00a7e created a poll! Answer it below by clicking on an option"));
        out.add(Social.text("\u00a7eQuestion:\u00a7a " + poll.question));
        for (int i = 0; i < poll.answers.length; i++)
            out.add(Social.button("\u00a7e - " + (i + 1) + ". \u00a76" + poll.answers[i], "/party answer " + (i + 1), "\u00a7eClick to vote"));
        out.add(Social.text("\u00a7eThe poll will end in " + pollSeconds + " seconds!"));
        for (Player to : party.online()) Social.framed(to, out.toArray(Component[]::new));
    }

    private static void vote(Player p, String which) {
        Party party = of(p);
        if (party == null) { no(p, "You are not in a party right now."); return; }
        Poll poll = party.poll;
        if (poll == null) { no(p, "This poll has ended."); return; }
        int n;
        try { n = Integer.parseInt(which) - 1; } catch (NumberFormatException e) { n = -1; }
        if (n < 0 || n >= poll.answers.length) { no(p, "Unknown answer!"); return; }
        if (poll.votes.putIfAbsent(p.getUuid(), n) != null) { no(p, "You've already answered this poll!"); return; }
        Social.framed(p, "\u00a7eVote registered! The results will be shown shortly.");
        if (party.online().stream().allMatch(o -> poll.votes.containsKey(o.getUuid()))) party.result(poll, true);
    }

    private void result(Poll poll, boolean early) {
        if (this.poll != poll) return;
        this.poll = null;
        poll.end.cancel();
        List<String> out = new ArrayList<>();
        out.add(early ? "\u00a7eThe poll ended early so here are the results!" : "\u00a7eThe poll has ended! Here are the results:");
        out.add("\u00a7eQuestion:\u00a7a " + poll.question);
        int all = Math.max(1, poll.votes.size());
        for (int i = 0; i < poll.answers.length; i++) {
            int at = i, votes = (int) poll.votes.values().stream().filter(v -> v == at).count(), bars = votes * 10 / all;
            out.add("\u00a76" + poll.answers[i] + "\u00a78 - \u00a7e" + votes + " Votes (" + votes * 100 / all + "%) \u00a76[\u00a7a"
                    + "\u25a0".repeat(bars) + "\u00a77" + "\u25a0".repeat(10 - bars) + "\u00a76]");
        }
        tell(out.toArray(String[]::new));
    }

    // ---------------------------------------------------------------- warp

    private static void warp(Player p) {
        Party party = led(p);
        if (party == null) return;
        if (party.members.size() > WARP_MOST) { no(p, "You cannot warp a party larger than " + WARP_MOST + " players!"); return; }
        LatticeGame game = Lobby.gameOf(p);
        if (game != null && !game.gameState().equals("WAITING") && !game.gameState().equals("COUNTDOWN")) {
            no(p, "You cannot warp your party into a running game!");
            return;
        }
        List<String> problems = new ArrayList<>();
        List<Player> came = new ArrayList<>();
        for (UUID id : party.members()) {
            if (party.isLeader(id)) continue;
            Player m = Social.online(id);
            if (m == null) { problems.add("\u00a7c\u2716 " + Social.name(id) + "\u00a7c is offline"); continue; }
            if (m.getInstance() != p.getInstance()) {
                boolean fits = game == null || GameStart.enter(m, game);
                if (!fits) { problems.add("\u00a7c\u2716 " + Social.name(id) + "\u00a7c is unable to join because the game is full!"); continue; }
                if (game == null && !Lobby.follow(m, (InstanceContainer) p.getInstance())) continue;
                Social.framed(m, "\u00a7eParty Leader, " + Social.name(p.getUuid()) + "\u00a7e, summoned you to their server.");
            }
            came.add(m);
        }
        List<String> out = new ArrayList<>();
        if (came.size() == 1) out.add("\u00a7eYou summoned " + Social.name(came.getFirst().getUuid()) + " \u00a7eto your server.");
        else if (came.size() > 1) out.add("\u00a7eYou summoned your \u00a79Party of " + came.size() + " \u00a7eto your server.");
        else if (problems.isEmpty()) out.add("\u00a7eYou summoned your \u00a79empty party \u00a7eto your server. :(");
        out.addAll(problems);
        Social.framed(p, out.toArray(String[]::new));
    }
}
