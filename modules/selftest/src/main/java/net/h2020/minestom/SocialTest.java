package net.h2020.minestom;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.h2020.minestom.via.LegacyTestClient;
import net.minestom.server.coordinate.Pos;
import net.minestom.server.entity.Player;
import net.minestom.server.item.ItemStack;
import net.minestom.server.item.Material;

import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;

import static net.h2020.minestom.PlayTest.await;
import static net.h2020.minestom.PlayTest.check;
import static net.h2020.minestom.PlayTest.onTick;

/** Parties, friends, private messages and the settings, each through 1.8 connections that type what a player types. */
final class SocialTest {

    private SocialTest() { }

    /** What a chat line reads like: every text in it, without colours and without what only shows on hovering. */
    static String plain(String json) {
        StringBuilder out = new StringBuilder();
        read(JsonParser.parseString(json), out);
        return out.toString().replaceAll("\u00a7.", "").replaceAll("\\[(MVP|VIP)\\+*] ", "");
    }

    private static void read(JsonElement e, StringBuilder out) {
        if (e.isJsonPrimitive()) out.append(e.getAsString());
        else if (e.isJsonArray()) e.getAsJsonArray().forEach(x -> read(x, out));
        else if (e.isJsonObject()) {
            JsonObject o = e.getAsJsonObject();
            if (o.has("text")) out.append(o.get("text").getAsString());
            if (o.has("extra")) read(o.get("extra"), out);
        }
    }

    /** One connection and what was said to it since its last command. */
    static final class One implements AutoCloseable {
        LegacyTestClient c;
        Player p;
        final String name;
        int mark;

        One(String name) throws Exception {
            this.name = name;
            open();
        }

        void open() throws Exception { c = new LegacyTestClient(name); p = PlayTest.player(name); mark = 0; }

        LatticeGame game() { return Lobby.gameOf(p); }

        void say(String line) throws Exception { say(line, this); }

        /** Says something, and looks at what {@code others} hear from here on too. */
        void say(String line, One... others) throws Exception {
            mark = c.chat.size();
            for (One o : others) o.mark = o.c.chat.size();
            c.say(line);
        }

        String line(String part) {
            for (String raw : c.chat.subList(Math.min(mark, c.chat.size()), c.chat.size())) if (plain(raw).contains(part)) return raw;
            return null;
        }

        boolean hears(String part) { await(() -> line(part) != null, 3); return line(part) != null; }

        String last() { return c.chat.size() <= mark ? "-" : String.join(" | ", c.chat.subList(mark, c.chat.size()).stream().map(SocialTest::plain).filter(l -> !l.startsWith("---")).toList()); }

        /** Types a line and wants this answer to it. */
        void gets(String line, String answer) throws Exception {
            say(line);
            check(hears(answer), name + " " + line + " -> " + last());
        }

        void click(int slot, String title) throws Exception {
            await(() -> c.windowId != 0 && plain(c.windowTitle).contains(title), 3);
            check(c.windowId != 0 && plain(c.windowTitle).contains(title), "menu: " + plainOr(c.windowTitle) + ", wanted " + title);
            Thread.sleep(150);
            c.click(slot, 0, 0);
            Thread.sleep(250);
        }

        void lobby() throws Exception {
            c.closeWindow();
            c.say("/lobby"); Thread.sleep(250);
            if (!Lobby.isInLobby(p)) c.say("/lobby");
            await(() -> Lobby.isInLobby(p), 5);
            Thread.sleep(400);
        }

        @Override public void close() { c.close(); await(() -> !p.isOnline(), 5); }
    }

    private static String plainOr(String json) { return json.isEmpty() ? "none" : plain(json); }

    private static boolean both(BooleanSupplier... all) { boolean ok = true; for (BooleanSupplier b : all) ok &= b.getAsBoolean(); return ok; }

    private static void befriend(One a, One b) throws Exception {
        a.gets("/f add " + b.name, "You sent a friend request to " + b.name + "! They have 5 minutes to accept it!");
        b.gets("/f accept " + a.name, "You are now friends with " + a.name);
    }

    private static void party(One a, One... rest) throws Exception {
        for (One b : rest) {
            a.say("/p " + b.name, b);
            check(b.hears(a.name + " has invited you to join their party!"), "party: " + b.name + " is invited");
            b.say("/p accept " + a.name, a);
            check(b.hears("You have joined " + a.name + "'s party!"), "party: " + b.name + " joins");
        }
    }

    // ---------------------------------------------------------------- the party itself

    static void party() throws Exception {
        try (One a = new One("PlayOne"); One b = new One("PlayTwo"); One c = new One("PlayThree"); One d = new One("PlayFour")) {
            a.gets("/nosuchthing", "Unknown command. Type \"/help\" for help.");
            a.gets("/party", "Party Commands:");
            a.gets("/p list", "You are not currently in a party.");
            a.gets("/p leave", "You are not in a party.");
            a.gets("/p warp", "You are not in a party right now.");
            a.gets("/pc hi", "You are not in a party right now.");
            a.gets("/chat p", "You must be in a party to join the party channel!");
            a.gets("/p Nobody_1", "Couldn't find a player with that name!");
            a.gets("/p PlayOne", "You cannot party yourself!");
            a.gets("/p accept PlayTwo", "You don't have an invite to that player's party.");
            a.gets("/p accept", "Usage: /party accept <inviter>");

            a.say("/party invite PlayTwo", b);
            check(a.hears("PlayOne invited PlayTwo to the party! They have 60 seconds to accept."), "invite: " + a.last());
            check(b.hears("You have 60 seconds to accept. Click here to join!"), "invite: " + b.last());
            String raw = b.line("Click here to join!");
            check(raw != null && raw.contains("run_command") && raw.contains("/party accept PlayOne"), "invite: a click runs /party accept PlayOne");
            a.gets("/party invite PlayTwo", "PlayTwo has already been invited to the party.");
            b.say("/party accept PlayOne", a);
            check(both(() -> b.hears("You have joined PlayOne's party!"), () -> a.hears("PlayTwo joined the party.")), "accept: both are told");
            a.gets("/p PlayTwo", "PlayTwo is already in the party.");
            b.gets("/p PlayThree", "You are not allowed to invite players.");
            b.gets("/p kick PlayOne", "You are not this party's leader!");
            b.gets("/p disband", "You are not allowed to disband this party.");
            b.gets("/p promote PlayOne", "You are not this party's leader!");
            a.say("/p settings allinvite", b);
            check(b.hears("PlayOne enabled All Invite"), "all invite: " + b.last());
            b.say("/p PlayThree", c);
            check(c.hears("PlayTwo has invited you to join PlayOne's party!"), "all invite: " + c.last());
            c.gets("/p accept PlayTwo", "You'll be partying with: PlayTwo");
            a.say("/p list");
            check(both(() -> a.hears("Party Members (3)"), () -> a.hears("Party Leader: PlayOne \u25cf"), () -> a.hears("Party Members: PlayTwo \u25cf PlayThree \u25cf")), "list: " + a.last());

            // talking
            c.say("/pc hello all", a, b, d);
            check(both(() -> a.hears("Party > PlayThree: hello all"), () -> b.hears("Party > PlayThree: hello all")), "party chat: " + a.last());
            c.gets("/chat party", "You are now in the PARTY channel");
            c.say("still here", a, b, d);
            check(a.hears("Party > PlayThree: still here"), "party channel: " + a.last());
            Thread.sleep(300);
            check(d.line("still here") == null && d.line("hello all") == null, "party chat: nobody outside hears it, " + d.last());
            c.gets("/chat all", "You are now in the ALL channel");
            a.say("/p mute", b, c);
            check(c.hears("The party is now muted."), "mute: " + c.last());
            c.gets("/pc may I", "This party is currently muted.");
            a.say("/pc I may", c);
            check(c.hears("Party > PlayOne: I may"), "mute: the leader talks");
            a.say("/p mute", c);
            check(c.hears("The party is no longer muted."), "mute: over");

            // ranks in the party
            a.say("/p promote PlayTwo", b);
            check(b.hears("PlayOne has promoted PlayTwo to Party Moderator"), "promote: " + b.last());
            b.gets("/p kick PlayOne", "You are not this party's leader!");
            a.say("/p promote PlayTwo", b);
            check(b.hears("PlayOne has promoted PlayTwo to Party Leader") && Party.of(b.p).isLeader(b.p.getUuid()), "promote: again, " + b.last());
            b.say("/p transfer PlayOne", a);
            check(a.hears("The party was transferred to PlayOne by PlayTwo"), "transfer: " + a.last());
            a.gets("/p demote PlayTwo", "You can't demote a non-moderator!");
            a.gets("/p promote PlayFour", "That player is not in your party!");

            // a poll
            a.say("/p poll Which game?/Bed Wars/SkyWars", b, c);
            check(both(() -> b.hears("Question: Which game?"), () -> b.hears(" - 2. SkyWars"), () -> b.hears("The poll will end in 30 seconds!")), "poll: " + b.last());
            a.gets("/p poll Again?/a/b", "There is already an ongoing poll!");
            b.gets("/party answer 2", "Vote registered!");
            b.gets("/party answer 1", "You've already answered this poll!");
            a.gets("/party answer 2", "Vote registered!");
            c.say("/party answer 1", a);
            check(a.hears("SkyWars - 2 Votes (66%)") && a.line("Bed Wars - 1 Votes (33%)") != null, "poll: " + a.last());

            // warp
            b.lobby();
            b.c.say("/lobby skywars");
            await(() -> Lobby.SKYWARS.equals(Lobby.familyOf(b.p.getInstance())), 5);
            Thread.sleep(500);
            a.say("/p warp", b, c);
            check(b.hears("Party Leader, PlayOne, summoned you to their server.") && b.p.getInstance() == a.p.getInstance(), "warp: " + b.last());
            check(a.hears("You summoned your Party of 2 to your server."), "warp: " + a.last());

            // open to all, leaving, kicking
            a.gets("/p open 4", "up to 4 players");
            d.gets("/p join PlayOne", "You have joined PlayOne's party!");
            a.gets("/p open", "no longer open to everybody");
            a.say("/p kick PlayFour", b, d);
            check(both(() -> d.hears("You have been kicked from the party by PlayOne"), () -> b.hears("PlayFour has been removed from the party.")), "kick: " + d.last());
            d.gets("/p join PlayOne", "You don't have an invite to that player's party.");
            c.say("/p leave", a);
            check(both(() -> c.hears("You left the party."), () -> a.hears("PlayThree has left the party.")), "leave: " + a.last());
            a.gets("/p kickoffline", "No offline players to kick!");

            // gone and back, gone for good
            Party.awaySeconds = 4;
            try {
                a.mark = a.c.chat.size();
                b.close();
                check(a.hears("PlayTwo has disconnected, they have"), "away: " + a.last());
                b.open();
                Thread.sleep(5000);
                check(Party.together(a.p.getUuid(), b.p.getUuid()), "away: back in time, still in the party");
                party(a, c);
                a.mark = a.c.chat.size();
                b.close();
                await(() -> a.line("PlayTwo was removed from your party because they disconnected.") != null, 8);
                check(a.line("PlayTwo was removed from your party because they disconnected.") != null && Party.of(a.p).size() == 2, "away: too long, " + a.last());
                b.open();
                b.gets("/p list", "You are not currently in a party.");
                party(a, b);
                Party.awaySeconds = 300;
                b.close();
                a.gets("/p kickoffline", "Kicked PlayTwo because they were offline.");
                b.open();
            } finally { Party.awaySeconds = 300; }
            a.say("/p disband", c);
            check(c.hears("PlayOne has disbanded the party!") && Party.of(a.p) == null && Party.of(c.p) == null, "disband: " + c.last());

            // an invite nobody answers
            Party.inviteSeconds = 2;
            try {
                a.say("/p PlayTwo", b);
                await(() -> a.line("because all invites expired") != null, 5);
                check(b.line("The party invite from PlayOne has expired.") != null && a.line("The party invite to PlayTwo has expired") != null
                        && a.line("The party was disbanded because all invites expired and the party was empty.") != null && Party.of(a.p) == null, "expired: " + a.last());
            } finally { Party.inviteSeconds = 60; }
            check(a.c.malformed + b.c.malformed + c.c.malformed + d.c.malformed == 0, "party: no malformed packets");
        }
    }

    // ---------------------------------------------------------------- playing together

    static void partyPlay() throws Exception {
        try (One a = new One("PlayOne"); One b = new One("PlayTwo"); One c = new One("PlayThree")) {
            party(a, b, c);
            b.gets("/play bedwars_four_three", "Only the party leader can warp you into a game!");
            a.gets("/play bedwars_eight_one", "You cannot be in a party to play Bed Wars: ");
            a.gets("/play bedwars_eight_two", "Your party is too large to play Bed Wars: ");
            check(a.line("The maximum party size for this mode is 2 players.") != null && a.game() == null, "queue: " + a.last());
            a.gets("/play duels_sumo", "Your party is too large to play Duels: ");

            a.say("/play bedwars_four_three", b, c);
            await(() -> a.game() != null && b.game() == a.game() && c.game() == a.game(), 12);
            LatticeGame g = a.game();
            check(g != null && b.game() == g && c.game() == g, "queue: the leader takes both along, " + a.last());
            check(b.hears("Sending you to "), "queue: " + b.last());
            await(() -> g.gamePlayerCount() > 4, 20);
            Player bot = net.minestom.server.MinecraftServer.getConnectionManager().getOnlinePlayers().stream().filter(Lobby::isBot).findFirst().orElse(null);
            check(bot != null, "queue: bots fill the rest, " + g.gamePlayerCount() + " there");
            if (bot != null) {
                a.gets("/p " + bot.getUsername(), "You cannot invite that player.");
                a.gets("/f add " + bot.getUsername(), "friend request");
                check(!FriendList.areFriends(a.p.getUuid(), bot.getUuid()) && FriendList.requestsOpen(bot.getUuid()) == 0, "bots: no friend request reaches one");
            }
            await(() -> g.gameState().equals("PLAYING"), 60);
            Thread.sleep(1200);
            BedwarsGame bw = (BedwarsGame) g;
            String team = bw.teamOf(a.p.getUuid());
            check(team != null && team.equals(bw.teamOf(b.p.getUuid())) && team.equals(bw.teamOf(c.p.getUuid())), "queue: one team, " + team + " " + bw.teamOf(b.p.getUuid()) + " " + bw.teamOf(c.p.getUuid()));
            a.gets("/p warp", "You cannot warp your party into a running game!");
            c.gets("/lobby", "Are you sure?");
            for (One o : new One[]{a, b, c}) o.lobby();

            // two on one SkyWars team, two against each other in a duel
            c.say("/p leave", a);
            check(a.hears("PlayThree has left the party."), "leave: " + a.last());
            a.say("/play teams_normal", b);
            await(() -> a.game() != null && b.game() == a.game(), 12);
            SkywarsGame s = (SkywarsGame) a.game();
            check(s != null && b.game() == s && s.teamIndex(a.p.getUuid()) == s.teamIndex(b.p.getUuid()), "SkyWars: both on one team");
            c.say("/play teams_normal");
            await(() -> c.game() != null, 12);
            check(c.game() != s || s.teamIndex(c.p.getUuid()) != s.teamIndex(a.p.getUuid()), "SkyWars: somebody else is not on it");
            for (One o : new One[]{a, b, c}) o.lobby();
            a.say("/play duels_sumo", b);
            await(() -> a.game() != null && b.game() == a.game(), 12);
            check(a.game() instanceof DuelsGame && b.game() == a.game(), "duel: the two of them, " + a.last());
            await(() -> a.game() != null && a.game().gameState().equals("PLAYING"), 15);
            Thread.sleep(1200);
            check(plainBoard(a).size() > 5 && plainBoard(a).equals(plainBoard(b)) && plainBoard(a).stream().anyMatch(l -> l.contains("Fighting")),
                    "duel: both sidebars follow, " + plainBoard(a));
            for (One o : new One[]{a, b}) o.lobby();

            // a game of their own
            a.say("/p private", b);
            check(b.hears("PlayOne enabled Private Game"), "private: " + b.last());
            a.say("/play bedwars_eight_one", b);
            await(() -> a.game() != null && b.game() == a.game(), 12);
            LatticeGame own = a.game();
            check(own != null && b.game() == own && own.privateCode() != null, "private: a game of their own in a solo mode, " + a.last());
            c.say("/play bedwars_eight_one");
            await(() -> c.game() != null, 12);
            check(c.game() != own, "private: nobody else gets in");
            if (own != null) {
                await(() -> own.gameState().equals("PLAYING"), 40);
                Thread.sleep(800);
                BedwarsGame bo = (BedwarsGame) own;
                check(own.gameState().equals("PLAYING") && own.gamePlayerCount() == 2 && !bo.teamOf(a.p.getUuid()).equals(bo.teamOf(b.p.getUuid())),
                        "private: starts with the two, no bots, " + own.gamePlayerCount() + " there");
            }
            for (One o : new One[]{a, b, c}) o.lobby();
            check(a.c.malformed + b.c.malformed + c.c.malformed == 0, "party games: no malformed packets");
        }
    }

    // ---------------------------------------------------------------- friends, messages, blocking, status

    static void friends() throws Exception {
        try (One a = new One("PlayOne"); One b = new One("PlayTwo"); One c = new One("PlayThree"); One d = new One("PlayFour")) {
            a.gets("/f", "Friend Commands:");
            a.gets("/f list", "You don't have any friends yet! Add some with /friend add player");
            a.gets("/f add Nobody_1", "Can't find a player by that name!");
            a.gets("/f add PlayOne", "You can't add yourself as a friend!");
            a.gets("/f remove PlayTwo", "PlayTwo isn't on your friends list!");
            a.gets("/f accept PlayTwo", "That person hasn't invited you to be friends! Try /friend PlayTwo");
            a.say("/friend add PlayTwo", b);
            check(b.hears("Friend request from PlayOne") && b.hears("[ACCEPT] - [DENY] - [BLOCK]"), "request: " + b.last());
            String raw = b.line("[ACCEPT]");
            check(raw != null && raw.contains("/friend accept PlayOne") && raw.contains("/friend deny PlayOne"), "request: both answers can be clicked");
            a.gets("/f PlayTwo", "You've already sent a friend request to this person!");
            b.gets("/f requests", "Friend Requests (Page 1 of 1)");
            b.say("/friend accept PlayOne", a);
            check(both(() -> b.hears("You are now friends with PlayOne"), () -> a.hears("You are now friends with PlayTwo")), "accept: both are told");
            a.gets("/f add PlayTwo", "You're already friends with this person!");
            befriend(a, c);
            a.say("/f list");
            check(a.hears("Friends (Page 1 of 1)") && a.hears("PlayTwo is in the Main Lobby"), "list: " + a.last());
            a.gets("/f best PlayTwo", "PlayTwo is now a best friend!");
            a.gets("/f nickname PlayTwo Buddy", "PlayTwo now has the nickname Buddy!");
            a.say("/f list best");
            check(a.hears("PlayTwo*Buddy is in the Main Lobby") && a.line("PlayThree") == null, "best: " + a.last());
            b.c.say("/play duels_sumo");
            await(() -> b.game() != null, 10);
            a.gets("/f list", "PlayTwo*Buddy is in a Duels Game");
            b.lobby();

            // coming and going
            a.mark = a.c.chat.size();
            b.close();
            check(a.hears("Friend > PlayTwo left."), "notices: " + a.last());
            a.gets("/f list", "PlayTwo*Buddy is currently offline");
            a.mark = a.c.chat.size();
            b.open();
            check(a.hears("Friend > PlayTwo joined."), "notices: " + a.last());
            a.gets("/f notifications", "Disabled friend join and leave notifications.");
            b.close();
            Thread.sleep(700);
            check(a.line("Friend >") == null, "notices: off, " + a.last());
            b.open();
            a.gets("/f notifications", "Enabled friend join and leave notifications.");

            // to somebody who is not there, and to somebody who wants none
            d.close();
            a.gets("/f add PlayFour", "They will have 5 minutes to accept it once they come online!");
            d.open();
            check(d.hears("You have 1 pending friend request."), "request: waits for the login, " + d.last());
            d.gets("/f deny PlayOne", "Declined PlayOne's friend request!");
            a.gets("/f add PlayFour", "Please wait before sending this person another request!");
            d.gets("/f toggle", "Disabled other player's ability to send you friend requests.");
            b.gets("/f add PlayFour", "This person has friend requests disabled!");
            d.gets("/f toggle", "Enabled other player's ability to send you friend requests.");

            // a request that runs out
            FriendList.requestSeconds = 2;
            try {
                b.say("/f add PlayFour", d);
                await(() -> b.line("Your friend request to PlayFour has expired.") != null, 5);
                check(b.line("Your friend request to PlayFour has expired.") != null && d.line("The friend request from PlayTwo has expired.") != null, "request: runs out, " + b.last());
            } finally { FriendList.requestSeconds = 300; }

            // on disk
            Profiles.save();
            String file = Files.readString(Profiles.file());
            check(file.contains("social/friends") && file.contains(b.p.getUuid() + ";PlayTwo;") && file.contains(";1;Buddy"), "friends: in the profile file");

            // messages
            a.say("/msg PlayTwo hi there", b);
            check(both(() -> a.hears("To PlayTwo: hi there"), () -> b.hears("From PlayOne: hi there")), "message: " + b.last());
            b.say("/r hi back", a);
            check(a.hears("From PlayTwo: hi back"), "reply: " + a.last());
            c.gets("/r hello", "Nobody has messaged you in the past 5 minutes!");
            a.gets("/msg PlayOne me", "You cannot message yourself!");
            a.gets("/msg Nobody_1 x", "Can't find a player by the name of 'Nobody_1'");
            a.gets("/msg PlayTwo", "Opened a chat conversation with PlayTwo for the next 5 minutes. Use /chat a to leave");
            a.say("just talking", b, c);
            check(b.hears("From PlayOne: just talking"), "conversation: " + b.last());
            Thread.sleep(200);
            check(c.line("just talking") == null, "conversation: nobody else hears it");
            a.gets("/chat a", "You are now in the ALL channel");

            // blocked
            b.gets("/block PlayFour", "Blocked PlayFour.");
            d.gets("/msg PlayTwo hey", "That player blocked you!");
            d.gets("/f add PlayTwo", "This person has blocked you from sending friend requests to them!");
            d.gets("/p PlayTwo", "You cannot invite that player since they have blocked you.");
            d.say("does PlayTwo hear", a, b);
            check(a.hears("does PlayTwo hear"), "block: others hear it, " + a.last());
            Thread.sleep(200);
            check(b.line("does PlayTwo hear") == null, "block: the one who blocked does not, " + b.last());
            b.gets("/block list", "1. PlayFour");
            b.gets("/block remove PlayFour", "Unblocked PlayFour.");

            // status
            b.gets("/status busy", "Your online status has been set to Busy");
            a.gets("/f list", "PlayTwo*Buddy is currently Busy");
            b.gets("/status offline", "Your online status has been set to Appear Offline");
            a.gets("/f list", "PlayTwo*Buddy is currently offline");
            a.gets("/msg PlayTwo there", "That player is not online!");
            a.gets("/p PlayTwo", "You cannot invite that player since they're not online.");
            b.gets("/status online", "Your online status has been set to Online");

            a.say("/f removeall");
            check(a.hears("This removes 1 friend."), "remove all: asks first, " + a.last());
            a.gets("/f removeall confirm", "You removed 1 friend from your friends list!");
            check(FriendList.areFriends(a.p.getUuid(), b.p.getUuid()) && !FriendList.areFriends(c.p.getUuid(), a.p.getUuid()), "remove all: the best friend stays, the other is gone on both sides");
            b.gets("/f remove PlayOne", "You removed PlayOne from your friends list!");
            check(!FriendList.areFriends(a.p.getUuid(), b.p.getUuid()), "remove: gone on both sides");
            check(a.c.malformed + b.c.malformed + c.c.malformed + d.c.malformed == 0, "friends: no malformed packets");
        }
    }

    // ---------------------------------------------------------------- settings

    private static int dings(One o) { return o.c.sounds.getOrDefault("random.orb", 0); }

    private static void privacy(One a, Prefs.Privacy what, int slot, String... names) throws Exception {
        a.say("/settings");
        a.click(11, "Settings & Visibility");
        for (String name : names) {
            a.mark = a.c.chat.size();
            a.click(slot, "Privacy Settings");
            check(a.hears(what.title + " is now set to " + name + "!"), "privacy: " + a.last());
        }
        a.c.closeWindow();
    }

    /** Opens the page behind {@code icon} and presses the switch on it. */
    private static void flip(One a, int icon, String page, int slot, boolean on) throws Exception {
        a.say("/settings");
        a.click(icon, "Settings & Visibility");
        a.mark = a.c.chat.size();
        a.click(slot, page);
        check(a.hears(on ? "You have toggled the item on!" : "You have toggled the item off!"), page + ", slot " + slot + ": " + a.last());
        a.c.closeWindow();
    }

    static void settings() throws Exception {
        try (One a = new One("PlayOne"); One b = new One("PlayTwo")) {
            // chat
            b.say("one", a);
            check(a.hears("PlayTwo: one"), "chat: heard, " + a.last());
            flip(a, 13, "Chat Settings", 9, false);
            b.say("two", a);
            Thread.sleep(500);
            check(a.line("two") == null, "chat off: not heard, " + a.last());
            flip(a, 13, "Chat Settings", 9, true);
            int n = dings(a);
            b.say("PlayOne look", a);
            Thread.sleep(400);
            check(dings(a) == n, "chat alerts off: quiet");
            flip(a, 13, "Chat Settings", 15, true);
            b.say("PlayOne look", a);
            await(() -> dings(a) > n, 3);
            check(dings(a) == n + 1, "chat alerts on: a ding");
            b.say("/msg PlayOne hi", a);
            await(() -> dings(a) > n + 1, 3);
            check(dings(a) == n + 2, "message sound on: a ding");
            flip(a, 13, "Chat Settings", 11, false);
            b.say("/msg PlayOne hi", a);
            check(a.hears("From PlayTwo: hi") && dings(a) == n + 2, "message sound off: heard and quiet");
            party(a, b);
            b.say("/pc hi", a);
            check(a.hears("Party > PlayTwo: hi") && dings(a) == n + 2, "party sound off: quiet");
            flip(a, 13, "Chat Settings", 13, true);
            b.say("/pc hi", a);
            await(() -> dings(a) > n + 2, 3);
            check(dings(a) == n + 3, "party sound on: a ding");
            a.gets("/p disband", "has disbanded the party!");

            // privacy: from open to closed
            privacy(a, Prefs.Privacy.MESSAGES, 10, "Low", "High", "Max");
            b.gets("/msg PlayOne hi", "You cannot message this player.");
            befriend(b, a);
            b.gets("/msg PlayOne hi", "You cannot message this player.");
            a.gets("/f best PlayTwo", "is now a best friend!");
            b.gets("/msg PlayOne hi", "To PlayOne: hi");
            privacy(a, Prefs.Privacy.PARTY, 14, "Low", "High", "Max");
            b.gets("/p PlayOne", "You cannot invite that player.");
            privacy(a, Prefs.Privacy.PARTY, 14, "None");
            privacy(a, Prefs.Privacy.DUELS, 16, "Low", "High", "Max");
            b.say("/duel PlayOne sumo", a);
            Thread.sleep(600);
            check(a.line("invited you") == null && b.c.chat.size() > b.mark, "duel requests closed: " + b.last());
            privacy(a, Prefs.Privacy.DUELS, 16, "None");
            b.say("/duel PlayOne sumo", a);
            check(a.hears("has invited you to"), "duel requests open: " + a.last());
            a.gets("/duel deny PlayTwo", "");
            a.gets("/f remove PlayTwo", "You removed PlayTwo");
            privacy(a, Prefs.Privacy.FRIENDS, 12, "Medium", "Max");
            b.gets("/f add PlayOne", "This person has friend requests disabled!");

            // the lobby
            check((a.c.abilities & 4) == 0, "flight: nobody flies unasked");
            Profiles.get(a.p).rank = Rank.MVP_PLUS;
            flip(a, 29, "Lobby Settings", 13, true);
            await(() -> (a.c.abilities & 4) != 0, 3);
            check((a.c.abilities & 4) != 0, "flight on: the client may fly, " + a.c.abilities);
            b.say("/lobby skywars");
            await(() -> Lobby.SKYWARS.equals(Lobby.familyOf(b.p.getInstance())), 5);
            Thread.sleep(400);
            a.say("/lobby skywars", b);
            check(b.hears("PlayOne joined the lobby!"), "join line on: " + b.last());
            a.c.say("/lobby main");
            await(() -> Lobby.MAIN.equals(Lobby.familyOf(a.p.getInstance())), 5);
            Thread.sleep(500);
            check((a.c.abilities & 4) != 0, "flight on: in the next lobby too");
            flip(a, 13, "Chat Settings", 17, false);
            a.say("/lobby skywars", b);
            Thread.sleep(900);
            check(b.line("joined the lobby") == null, "join line off: " + b.last());
            flip(a, 29, "Lobby Settings", 13, false);
            await(() -> (a.c.abilities & 4) == 0, 3);
            check((a.c.abilities & 4) == 0, "flight off: the client walks");
            await(() -> a.c.players.containsKey(b.p.getEntityId()), 3);
            check(a.c.players.containsKey(b.p.getEntityId()), "players shown: the other one is there");
            String[] tag = a.c.tags.get("PlayTwo");
            check(tag != null && tag[2].startsWith("lb_") && tag[0].contains("MVP"), "name tag in the lobby: " + (tag == null ? "none" : String.join("|", tag)));
            flip(a, 29, "Lobby Settings", 9, false);
            await(() -> !a.c.players.containsKey(b.p.getEntityId()), 3);
            check(!a.c.players.containsKey(b.p.getEntityId()), "players hidden: gone from the client, for the server " + (b.p.isViewer(a.p) ? "seen" : "not seen") + ", setting " + LobbyVisibility.isHidden(a.p.getUuid())
                    + ", worlds " + Lobby.familyOf(a.p.getInstance()) + " " + (a.p.getInstance() == b.p.getInstance()));
            Thread.sleep(3100);
            flip(a, 29, "Lobby Settings", 9, true);
            await(() -> a.c.players.containsKey(b.p.getEntityId()), 3);
            check(a.c.players.containsKey(b.p.getEntityId()), "players shown again");

            // games: hits, particles, leaving, the next game
            a.say("/duel PlayTwo sumo", b);
            check(b.hears("has invited you to"), "duel: " + b.last());
            b.c.say("/duel accept PlayOne");
            await(() -> a.game() instanceof DuelsGame && b.game() == a.game() && a.game().gameState().equals("PLAYING"), 20);
            Thread.sleep(500);
            int blood = bleeds(a, b);
            flip(a, 31, "Game Settings", 14, true);
            int more = bleeds(a, b);
            check(blood == 0 && more > 0, "blood: " + blood + " particle packets on a hit when off, " + more + " when on");
            a.say("/settings");
            a.click(31, "Settings & Visibility");
            a.mark = a.c.chat.size();
            a.click(16, "Game Settings");
            check(a.hears("Disabled particles!"), "particles: " + a.last());
            a.c.closeWindow();
            Thread.sleep(300);
            check(bleeds(a, b) == 0, "particles none: none arrive");

            flip(a, 31, "Game Settings", 10, true);
            LatticeGame old = a.game();
            a.mark = a.c.chat.size();
            onTick(() -> { ((DuelsGame) old).playerDied(b.p.getUuid(), a.p.getUuid()); return null; });
            check(a.hears("Auto Queue: the next game starts for you in 3 seconds."), "auto queue: " + a.last());
            await(() -> a.game() != null && a.game() != old, 12);
            check(a.game() instanceof DuelsGame && a.game() != old, "auto queue: in the next duel");
            flip(a, 31, "Game Settings", 10, false);
            await(() -> a.game() != null && a.game().gameState().equals("PLAYING"), 40);
            a.gets("/lobby", "Are you sure?");
            check(!Lobby.isInLobby(a.p), "lobby protection on: once is not enough");
            Thread.sleep(3500);
            flip(a, 29, "Lobby Settings", 15, false);
            a.say("/lobby");
            await(() -> Lobby.isInLobby(a.p), 4);
            check(Lobby.isInLobby(a.p), "lobby protection off: once is enough");

            Profiles.save();
            String file = Files.readString(Profiles.file());
            check(file.contains("settings/blood") && file.contains("settings/privacy/friends") && !file.contains("settings/auto-queue"), "settings: what differs from the default is in the file");
            check(a.c.malformed + b.c.malformed == 0, "settings: no malformed packets");
        }
    }

    /** How many particle packets come with a hit on the other one. */
    private static int bleeds(One a, One b) throws Exception {
        Thread.sleep(1100);
        onTick(() -> { a.p.teleport(b.p.getPosition().add(1.5, 0, 0)); b.p.setHealth(20); return null; });
        Thread.sleep(400);
        int before = a.c.particles;
        onTick(() -> b.p.damage(new net.minestom.server.entity.damage.Damage(net.minestom.server.entity.damage.DamageType.GENERIC, null, null, null, 1f)));
        Thread.sleep(400);
        return a.c.particles - before;
    }

    // ---------------------------------------------------------------- SkyWars from start to end

    private static List<String> plainBoard(One o) { return o.c.sidebar().stream().map(l -> l.replaceAll("\u00a7.", "")).toList(); }

    private static void ticks(SkywarsGame g, int second) { onTick(() -> { while (g.state() == SkywarsGame.State.PLAYING && g.playingTicks() < second * 20) g.tick(); return null; }); }

    static void sky() throws Exception {
        try (One a = new One("PlayOne"); One b = new One("PlayTwo"); One c = new One("PlayThree")) {
            party(a, b, c);
            a.gets("/p private", "enabled Private Game");
            a.say("/play solo_normal", b, c);
            await(() -> a.game() != null && b.game() == a.game() && c.game() == a.game(), 12);
            SkywarsGame g = (SkywarsGame) a.game();
            check(g != null && b.game() == g && c.game() == g && g.privateCode() != null, "SkyWars: a private game for three");
            if (g == null) return;
            Thread.sleep(1200);
            check(plainBoard(a).size() > 5 && plainBoard(a).equals(plainBoard(b)) && plainBoard(a).toString().contains("3/"), "sidebar, waiting: the same for both, " + plainBoard(a));
            await(() -> g.state() == SkywarsGame.State.PLAYING, 45);
            Thread.sleep(1500);
            check(plainBoard(a).toString().contains("Refill 2:5") && plainBoard(b).toString().contains("Refill 2:5"), "sidebar, playing: " + plainBoard(a));

            // a chest somebody has looked into
            List<Pos> all = chests(g);
            Pos chest = all.getFirst();
            onTick(() -> a.p.teleport(chest.add(0.5, 1, 1.5)));
            Thread.sleep(600);
            a.c.useOn(chest.blockX(), chest.blockY(), chest.blockZ(), 1);
            await(() -> a.c.windowId != 0 && a.c.window.values().stream().anyMatch(i -> i > 0), 3);
            check(a.c.windowId != 0 && a.c.window.values().stream().anyMatch(i -> i > 0), "chest: opens with something in it");
            a.c.closeWindow();
            Thread.sleep(1500);
            check(timer(a, chest) != null, "chest: the time to the refill stands over it, " + timer(a, chest));

            // one that was broken
            Pos broken = all.get(1);
            onTick(() -> { g.instance().setBlock(broken, net.minestom.server.instance.block.Block.AIR); g.breakChest(broken); return null; });
            a.mark = a.c.chat.size();
            ticks(g, 180);
            check(a.hears("Chests have been refilled!") && g.refills() == 1, "refill: at 3:00, " + a.last());
            Thread.sleep(600);
            check(timer(a, chest) == null, "refill: the time is gone from the chest");
            check(g.instance().getBlock(broken).compare(net.minestom.server.instance.block.Block.CHEST) && g.chestAt(broken.blockX(), broken.blockY(), broken.blockZ()) != null, "refill: a broken chest is back");
            check(plainBoard(b).toString().contains("Refill 1:5") || plainBoard(b).toString().contains("Refill 2:00"), "sidebar: " + plainBoard(b));
            ticks(g, 300);
            long pearls = all.stream().filter(p -> java.util.Arrays.stream(g.chestAt(p.blockX(), p.blockY(), p.blockZ()).getItemStacks()).anyMatch(i -> i.material() == Material.ENDER_PEARL)).count();
            check(g.refills() == 2 && pearls == all.size(), "refill: at 5:00, a pearl in " + pearls + " of " + all.size() + " chests");

            // a kill with an assist
            onTick(() -> { a.p.getInventory().clear(); return null; });
            for (One o : new One[]{a, b, c}) o.mark = o.c.chat.size();
            onTick(() -> { g.recordDamage(c.p.getUuid(), b.p.getUuid(), false); g.recordDamage(c.p.getUuid(), a.p.getUuid(), false);
                return g.eliminate(c.p.getUuid(), DeathCause.VOID, a.p.getUuid(), false, false); });
            check(a.hears("+10 coins! (Kill)") && b.hears("PlayThree was thrown into the void by PlayOne."), "kill: " + b.last());
            check(b.hears("(Assist)"), "assist: " + b.last());
            Thread.sleep(1200);
            check(plainBoard(a).stream().anyMatch(l -> l.startsWith("Kills: 1")) && plainBoard(b).stream().anyMatch(l -> l.startsWith("Kills: 0")), "sidebar: each has their own kills, " + plainBoard(a) + " " + plainBoard(b));
            check(!a.p.getActiveEffects().isEmpty(), "kill: strength and regeneration, " + a.p.getActiveEffects().size() + " effects");

            // the dragons
            a.mark = a.c.chat.size();
            ticks(g, 480);
            check(a.hears("DOOM!") && g.doomDragonCount() == 1, "doom: at 8:00, " + a.last());
            onTick(() -> { for (One o : new One[]{a, b}) { o.p.teleport(g.midPoint().add(0, 1, 0)); o.p.setHealth(20); } return null; });
            Thread.sleep(1000);
            LegacyTestClient.Thing dragon = a.c.things.values().stream().filter(t -> t.kind == 63 && t.drawn()).findFirst().orElse(null);
            check(dragon != null, "doom: the client draws a dragon");
            if (dragon != null) {
                double x = dragon.x, z = dragon.z, far = 0;
                for (int i = 0; i < 40; i++) { Thread.sleep(100); far = Math.max(far, Math.hypot(dragon.x - x, dragon.z - z)); }
                check(far > 15, "doom: it flies, " + Math.round(far) + " blocks in 4 s");
            }
            // over
            a.mark = a.c.chat.size(); b.mark = b.c.chat.size();
            if (g.state() == SkywarsGame.State.PLAYING) onTick(() -> g.eliminate(b.p.getUuid(), DeathCause.VOID, null, false, false));
            check(a.hears("Winner: ") && a.hears("1st Killer") && a.hears("Reward Summary"), "end: " + a.last());
            check(b.hears("Winner: ") && g.doomDragonCount() == 0, "end: no dragon left, both see the result");
            check(a.c.malformed + b.c.malformed + c.c.malformed == 0, "SkyWars: no malformed packets");
            for (One o : new One[]{a, b, c}) o.lobby();
        }
    }

    private static List<Pos> chests(SkywarsGame g) {
        List<Pos> out = new ArrayList<>();
        for (int n = 0; ; n++) {
            List<double[]> at = g.arena().map().pointsOf("island." + n + ".chests");
            if (at.isEmpty()) break;
            for (double[] p : at) out.add(new Pos(Math.floor(p[0]), Math.floor(p[1]), Math.floor(p[2])));
        }
        return out;
    }

    private static String timer(One o, Pos chest) {
        for (LegacyTestClient.Thing t : o.c.things.values())
            if (t.drawn() && t.labelShown && Math.abs(t.x - chest.x() - 0.5) < 0.6 && Math.abs(t.z - chest.z() - 0.5) < 0.6 && Math.abs(t.y - chest.y()) < 4) return t.label.replaceAll("\u00a7.", "");
        return null;
    }
}
