package net.h2020.minestom;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.minestom.server.MinecraftServer;
import net.minestom.server.command.builder.Command;
import net.minestom.server.command.builder.arguments.ArgumentType;
import net.minestom.server.command.builder.arguments.ArgumentStringArray;
import net.minestom.server.command.builder.suggestion.SuggestionEntry;
import net.minestom.server.entity.Player;
import net.minestom.server.timer.TaskSchedule;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;

/** What parties, friends, private messages and blocking share: names, framed lines, clickable text and commands. */
final class Social {

    static final String LINE = "\u00a79\u00a7m-----------------------------------------------------";

    private Social() { }

    static Player online(UUID id) {
        return id == null ? null : MinecraftServer.getConnectionManager().getOnlinePlayerByUuid(id);
    }

    /** Anybody on the server by that name, a bot included. */
    static Player online(String name) {
        if (name == null) return null;
        for (Player p : MinecraftServer.getConnectionManager().getOnlinePlayers())
            if (p.getUsername().equalsIgnoreCase(name)) return p;
        return null;
    }

    /** Rank, colour and name as chat lines show them. */
    static String name(UUID id) {
        Player p = online(id);
        Profiles.Profile pr = p != null ? Profiles.get(p) : Profiles.get(id);
        String name = p != null ? p.getUsername() : pr.name == null || pr.name.isEmpty() ? "?" : pr.name;
        return pr.rank == null || pr.rank == Rank.NONE ? "\u00a77" + name : pr.prefix() + name;
    }

    /** The name in the colour of its rank, without the rank. */
    static String shortName(UUID id) {
        Player p = online(id);
        Profiles.Profile pr = p != null ? Profiles.get(p) : Profiles.get(id);
        String name = p != null ? p.getUsername() : pr.name == null || pr.name.isEmpty() ? "?" : pr.name;
        return (pr.rank == null ? "\u00a77" : pr.rank.color) + name;
    }

    /** "name: " as public, party and private lines write the speaker. */
    static String speaker(Player p) {
        Profiles.Profile pr = Profiles.get(p);
        return pr.rank == null || pr.rank == Rank.NONE ? "\u00a77" + p.getUsername() + "\u00a77: "
                : pr.prefix() + p.getUsername() + "\u00a7f: ";
    }

    static Component text(String legacy) { return Component.text(legacy); }

    static Component button(String text, String command, String hover) {
        return Component.text(text).clickEvent(ClickEvent.runCommand(command)).hoverEvent(HoverEvent.showText(Component.text(hover)));
    }

    /** One message between two lines. */
    static void framed(Player to, Component... lines) {
        if (to == null || Lobby.isBot(to)) return;
        to.sendMessage(text(LINE));
        for (Component c : lines) to.sendMessage(c);
        to.sendMessage(text(LINE));
    }

    static void framed(Player to, String... lines) {
        framed(to, Arrays.stream(lines).map(Social::text).toArray(Component[]::new));
    }

    static net.minestom.server.timer.Task later(int seconds, Runnable run) {
        return MinecraftServer.getSchedulerManager().buildTask(run).delay(TaskSchedule.seconds(seconds)).schedule();
    }

    /** "Bed Wars" for BEDWARS and so on. */
    static String game(String family) {
        return switch (family == null ? "" : family.toUpperCase(Locale.ROOT)) {
            case "BEDWARS" -> "Bed Wars";
            case "SKYWARS" -> "SkyWars";
            case "DUELS" -> "Duels";
            case "PRACTICE" -> "Practice";
            default -> "Main";
        };
    }

    /** Names of the players on the server, without {@code me} and without bots, for tab completion. */
    static List<String> names(Player me) {
        return MinecraftServer.getConnectionManager().getOnlinePlayers().stream()
                .filter(p -> p != me && !Lobby.isBot(p) && FriendList.shownOnline(p)).map(Player::getUsername).sorted().toList();
    }

    /**
     * A command for players that takes any words. {@code tab} gets the words typed so far, the last one unfinished, and
     * gives what may stand in its place.
     */
    static Command command(BiConsumer<Player, String[]> run, BiFunction<Player, String[], List<String>> tab, String name, String... aliases) {
        Command cmd = new Command(name, aliases);
        cmd.setDefaultExecutor((sender, context) -> {
            if (!(sender instanceof Player p)) { sender.sendMessage("Run this in game."); return; }
            run.accept(p, words(context.getInput()));
        });
        ArgumentStringArray args = ArgumentType.StringArray("args");
        args.setSuggestionCallback((sender, context, suggestion) -> {
            if (!(sender instanceof Player p)) return;
            String input = suggestion.getInput();
            int space = input.indexOf(' ');
            if (space < 0) return;
            String[] typed = input.substring(space + 1).split(" ", -1);
            String last = typed[typed.length - 1];
            suggestion.setStart(input.length() - last.length() + 1);
            suggestion.setLength(last.length());
            for (String s : tab.apply(p, typed))
                if (s.toLowerCase(Locale.ROOT).startsWith(last.toLowerCase(Locale.ROOT))) suggestion.addEntry(new SuggestionEntry(s));
        });
        cmd.addSyntax((sender, context) -> {
            if (!(sender instanceof Player p)) { sender.sendMessage("Run this in game."); return; }
            run.accept(p, words(context.getInput()));
        }, args);
        return cmd;
    }

    private static String[] words(String input) {
        String[] all = input == null ? new String[0] : input.trim().split("\\s+");
        return all.length < 2 ? new String[0] : Arrays.copyOfRange(all, 1, all.length);
    }

    static String join(String[] words, int from) {
        return from >= words.length ? "" : String.join(" ", Arrays.copyOfRange(words, from, words.length));
    }
}
