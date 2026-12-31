package net.h2020.minestom;

import java.text.DecimalFormat;

/** Bed Wars experience and stars. Every hundred stars the first four are cheap again. */
public final class BedwarsLevels {

    /** What the first four stars of a hundred cost; each one after them costs {@link #REST}. */
    private static final int[] FIRST = {500, 1000, 2000, 3500};
    private static final int REST = 5000;
    private static final int FIRST_SUM = 7000;
    private static final int HUNDRED = FIRST_SUM + (100 - FIRST.length) * REST;

    private BedwarsLevels() { }

    /** Experience from this star to the next. */
    public static int expForLevel(int star) {
        int within = Math.floorMod(star, 100);
        return within < FIRST.length ? FIRST[within] : REST;
    }

    /** Experience from nothing to this star. */
    public static long totalExpForLevel(int star) {
        if (star <= 0) return 0;
        long total = (long) (star / 100) * HUNDRED;
        int within = star % 100;
        if (within >= FIRST.length) return total + FIRST_SUM + (long) (within - FIRST.length) * REST;
        for (int i = 0; i < within; i++) total += FIRST[i];
        return total;
    }

    public static int levelForExp(long exp) {
        if (exp <= 0) return 0;
        int star = (int) (exp / HUNDRED) * 100;
        long left = exp % HUNDRED;
        if (left >= FIRST_SUM) return star + FIRST.length + (int) ((left - FIRST_SUM) / REST);
        for (int cost : FIRST) {
            if (left < cost) break;
            left -= cost;
            star++;
        }
        return star;
    }

    /** 999.5 stays as it is, 1234.5 becomes 1.2k. */
    public static String suffix(double amount) {
        DecimalFormat one = new DecimalFormat("#,##0.#");
        return amount < 1000 ? one.format(amount) : one.format(amount / 1000) + "k";
    }

    private static String star(int star) { return HypixelFormat.bedwarsStarColor(star) + star + "\u2735"; }

    /** In front of a name in chat, with a space after it. */
    public static String prefix(int star) { return "\u00a77[" + star(star) + "\u00a77] "; }

    /** The star and how far it is to the next one. */
    public static String progress(int star, int exp) {
        return star(star) + " \u00a77(" + exp + "/" + expForLevel(star) + ")";
    }
}
