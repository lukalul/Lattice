package net.h2020.minestom;

import net.minestom.server.item.Material;

import java.time.LocalDate;
import java.util.List;
import java.util.stream.IntStream;

/**
 * Which Dream mode is on this week. Nothing is stored: the mode follows from the date, so every server agrees.
 *
 * <p>Weeks are counted in fives. Within a five each mode has one week; the stride through the list changes from one five
 * to the next, and is never the one that would put the same mode at the end of a five and the start of the next.
 */
public final class BedwarsDreamRotation {

    public record DreamMode(String displayName, String modeId, int teamSize, int teams, String description, Material icon) { }

    /** One week of the calendar, from a Monday until the Monday after it. */
    public record RotationEntry(DreamMode mode, LocalDate startsAt, boolean current) {
        public LocalDate endsAt() { return startsAt.plusWeeks(1); }
    }

    private static final List<DreamMode> MODES = List.of(
            solo("Voidless", "voidless", "There is ground below: nobody falls out of this world.", Material.BEDROCK),
            solo("Lucky V2", "lucky", "Open Lucky Blocks and live with what comes out of them.", Material.GOLD_BLOCK),
            solo("One Block", "one_block", "A new item every few seconds and five minutes to win with them.", Material.STONE),
            solo("Rush V2", "rush", "All upgrades from the first second. Bridge and fight!", Material.ENDER_EYE),
            solo("Swappage", "swappage", "Now and then two teams trade places and everything they carry.", Material.ENDER_PEARL));

    private BedwarsDreamRotation() { }

    private static DreamMode solo(String name, String id, String about, Material icon) {
        return new DreamMode(name, "bedwars_dream_" + id, 1, 8, about, icon);
    }

    public static List<DreamMode> modes() { return MODES; }

    public static RotationEntry current(LocalDate day) { return upcoming(day, 1).getFirst(); }

    /** The week of this day and those after it. */
    public static List<RotationEntry> upcoming(LocalDate day, int weeks) {
        long now = week(day);
        return IntStream.range(0, weeks).mapToObj(i -> new RotationEntry(modeOf(now + i), monday(now + i), i == 0)).toList();
    }

    /** Day 0 of the epoch was a Thursday, three days after a Monday. */
    private static long week(LocalDate day) { return Math.floorDiv(day.toEpochDay() + 3, 7); }

    private static LocalDate monday(long week) { return LocalDate.ofEpochDay(week * 7 - 3); }

    private static DreamMode modeOf(long week) {
        int n = MODES.size();
        long round = Math.floorDiv(week, n);
        long stride = 1 + Math.floorMod(round, n - 2);
        return MODES.get((int) Math.floorMod(Math.floorMod(week, n) * stride + round, n));
    }
}
