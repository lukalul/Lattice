package net.h2020.minestom;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.minestom.server.entity.Player;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

/** Challenges to a duel that wait for an answer. Nobody is taken out of what they are doing without saying yes. */
final class DuelRequests {

    static final long SECONDS = 60;

    private record Request(DuelsModes.Mode mode, long until) {
        boolean open() { return System.nanoTime() - until < 0; }
    }

    /** By the one who is asked, then by the one who asks. */
    private static final Map<UUID, Map<UUID, Request>> OPEN = new ConcurrentHashMap<>();

    private DuelRequests() { }

    static void ask(Player from, Player to, DuelsModes.Mode mode) {
        Map<UUID, Request> mine = OPEN.computeIfAbsent(to.getUuid(), id -> new ConcurrentHashMap<>());
        mine.values().removeIf(r -> !r.open());
        Request before = mine.get(from.getUuid());
        if (before != null && before.mode() == mode) {
            from.sendMessage(Component.text("\u00a7cYou have already invited " + Social.name(to.getUuid()) + "\u00a7c to a Duel! Wait for them to accept."));
            return;
        }
        Request made = new Request(mode, System.nanoTime() + TimeUnit.SECONDS.toNanos(SECONDS));
        mine.put(from.getUuid(), made);
        net.minestom.server.MinecraftServer.getSchedulerManager().buildTask(() -> {
            if (!mine.remove(from.getUuid(), made)) return;
            if (from.isOnline()) from.sendMessage(Component.text("\u00a7eThe Duel request to " + Social.name(to.getUuid()) + "\u00a7e has expired."));
            if (to.isOnline()) to.sendMessage(Component.text("\u00a7eThe Duel request from " + Social.name(from.getUuid()) + "\u00a7e has expired."));
        }).delay(net.minestom.server.timer.TaskSchedule.seconds(SECONDS)).schedule();
        from.sendMessage(Component.text("\u00a7eYou invited " + Social.name(to.getUuid()) + " \u00a7eto " + mode.display()
                + "! They have " + SECONDS + " seconds to accept."));
        String accept = "/duel accept " + from.getUsername();
        to.sendMessage(Component.text(Social.name(from.getUuid()) + " \u00a7bhas invited you to " + mode.display() + "!\n")
                .append(Component.text("\u00a76\u00a7lCLICK HERE \u00a7eto accept! You have " + SECONDS + " seconds to accept."))
                .clickEvent(ClickEvent.runCommand(accept)).hoverEvent(HoverEvent.showText(Component.text("Click to run\n" + accept))));
        Sounds.play(to, Sounds.NOTE_PLING);
    }

    /** The mode {@code from} asked {@code to} for, or null when there is no open challenge. */
    static DuelsModes.Mode open(UUID from, UUID to) {
        Request r = OPEN.getOrDefault(to, Map.of()).get(from);
        return r != null && r.open() ? r.mode() : null;
    }

    static void close(UUID from, UUID to) {
        Map<UUID, Request> all = OPEN.get(to);
        if (all != null) all.remove(from);
    }
}
