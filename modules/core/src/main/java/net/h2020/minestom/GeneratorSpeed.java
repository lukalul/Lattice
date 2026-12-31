package net.h2020.minestom;

import java.util.Locale;

/**
 * How much a team's forge gives. A map is Fast, Medium or Slow Iron: three, two or one iron spawners, five on a fast map
 * with teams of three and four. All of them give at the same moment; the time between is the same on every map and gets
 * shorter with the forge upgrade. The first half minute of a game runs at the pace of the Golden Forge.
 */
public enum GeneratorSpeed {

    FAST(3, 5),
    MEDIUM(2, 2),
    SLOW(1, 1);

    /** Ticks between two drops by forge level: none, Iron, Golden, Emerald, Molten. */
    private static final int[] IRON = {51, 36, 21, 21, 21}, BIG_IRON = {61, 45, 31, 31, 31};
    private static final int[] GOLD = {276, 201, 126, 126, 126}, BIG_GOLD = {151, 113, 76, 76, 76};
    private static final int[] EMERALD = {0, 0, 0, 1300, 701}, BIG_EMERALD = {0, 0, 0, 1101, 541};
    /** Ticks at the start of a game with the pace of level 2. */
    public static final int BOOST = 600;

    private final int spawners, bigSpawners;

    GeneratorSpeed(int spawners, int bigSpawners) { this.spawners = spawners; this.bigSpawners = bigSpawners; }

    /** Ingots handed over at once; big: teams of three or four. */
    public int ironPerDrop(boolean big) { return big ? bigSpawners : spawners; }

    public static int ironTicks(boolean big, int level) { return (big ? BIG_IRON : IRON)[clamp(level)]; }
    public static int goldTicks(boolean big, int level) { return (big ? BIG_GOLD : GOLD)[clamp(level)]; }
    /** 0 when this level gives none. */
    public static int emeraldTicks(boolean big, int level) { return (big ? BIG_EMERALD : EMERALD)[clamp(level)]; }

    /** How much of it may lie on the forge before it stops. */
    public static int ironCap(int level, boolean boost) { return boost ? 64 : 48 + 8 * clamp(level); }
    public static int goldCap(int level) { return 16 + 2 * clamp(level); }
    public static int emeraldCap(boolean big, int level) { return big ? 7 : clamp(level) == 4 ? 3 : 2; }

    private static int clamp(int level) { return Math.max(0, Math.min(4, level)); }

    /** Parse a map.yml value; null when unreadable so a guess is never silently called fast. */
    public static GeneratorSpeed parse(String raw) {
        String v = raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
        if (v.startsWith("fast")) return FAST;
        if (v.startsWith("medium") || v.startsWith("normal")) return MEDIUM;
        return v.startsWith("slow") ? SLOW : null;
    }

    /** The value written in map.yml. */
    public String label() { return name().charAt(0) + name().substring(1).toLowerCase(Locale.ROOT) + " Iron"; }

    /** For a list of maps: what each kind means. */
    public static String rule() {
        return "every " + ironTicks(false, 0) + " ticks (" + ironTicks(true, 0) + " in 3s and 4s): fast " + FAST.spawners + " ("
                + FAST.bigSpawners + "), medium " + MEDIUM.spawners + ", slow " + SLOW.spawners;
    }
}
