package net.h2020.minestom;

import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Hypixel-style text helpers ported from main's {@code HypixelFormat}. */
public final class HypixelFormat {

    private static final ThreadLocal<DecimalFormat> COMMAS = ThreadLocal.withInitial(
            () -> new DecimalFormat("#,##0", DecimalFormatSymbols.getInstance(Locale.US)));
    private static final ThreadLocal<DecimalFormat> ONE_DECIMAL = ThreadLocal.withInitial(
            () -> new DecimalFormat("0.#", DecimalFormatSymbols.getInstance(Locale.US)));

    private HypixelFormat() { }

    public static String date() {
        String d = LatticeConfig.get().dateText();
        return d == null ? "" : d.trim();
    }

    public static String dateLine(String serverId) {
        return "\u00a77" + date() + "  \u00a78" + serverId;
    }

    public static String commas(long n) { return COMMAS.get().format(n); }

    public static String shortNumber(long n) {
        if (n < 1000) return Long.toString(n);
        if (n < 1000000) return ONE_DECIMAL.get().format(n / 1000.0) + "k";
        return ONE_DECIMAL.get().format(n / 1000000.0) + "M";
    }

    public static String progressBar(double fraction) {
        fraction = Math.max(0, Math.min(1, fraction));
        int full = (int) Math.floor(fraction * 10);
        StringBuilder sb = new StringBuilder();
        sb.append("\u00a78[\u00a7b");
        for (int i = 0; i < full; i++) sb.append('\u25a0');
        sb.append("\u00a77");
        for (int i = full; i < 10; i++) sb.append('\u25a0');
        sb.append("\u00a78]");
        return sb.toString();
    }

    /** Bed Wars prestige colour for a star level (main's 2020 bands). */
    public static String bedwarsStarColor(int star) {
        switch (Math.max(0, star) / 100) {
            case 0: return "\u00a77";
            case 1: return "\u00a7f";
            case 2: return "\u00a76";
            case 3: return "\u00a7b";
            case 4: return "\u00a72";
            case 5: return "\u00a73";
            case 6: return "\u00a74";
            case 7: return "\u00a7d";
            case 8: return "\u00a79";
            case 9: return "\u00a75";
            default: return "\u00a76";
        }
    }

    public static String bedwarsStar(int star) {
        if (star >= 1000) {
            String s = "[" + star + "\u2735]";
            String[] rb = {"\u00a7c", "\u00a76", "\u00a7e", "\u00a7a", "\u00a7b", "\u00a7d", "\u00a75"};
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < s.length(); i++) sb.append(rb[i % rb.length]).append(s.charAt(i));
            return sb.toString();
        }
        return bedwarsStarColor(star) + "[" + star + "\u2735]";
    }

    public static String skywarsLevelColor(int level) {
        if (level < 5) return "\u00a77";
        if (level < 10) return "\u00a7f";
        if (level < 15) return "\u00a76";
        if (level < 20) return "\u00a7b";
        if (level < 25) return "\u00a72";
        if (level < 30) return "\u00a73";
        if (level < 35) return "\u00a74";
        if (level < 40) return "\u00a7d";
        if (level < 45) return "\u00a79";
        if (level < 50) return "\u00a75";
        return "\u00a7c";
    }

    public static String skywarsLevel(int level) { return skywarsLevelColor(level) + level + "\u22c6"; }

    public static int networkExpForLevel(int level) { return 10000 + 2500 * Math.max(0, level - 1); }

    public static int bedwarsExpForStar(int star) {
        switch (Math.floorMod(star, 100)) {
            case 0: return 500;
            case 1: return 1000;
            case 2: return 2000;
            case 3: return 3500;
            default: return 5000;
        }
    }

    public static String resolveDate(String d) {
        if (d == null || d.trim().isEmpty() || d.trim().equalsIgnoreCase("today"))
            return new SimpleDateFormat("MM/dd/yy").format(new Date());
        return d.trim();
    }

    /** A line moved to the middle of the chat window. */
    public static String center(String msg) {
        int px = 0;
        boolean code = false, bold = false;
        for (char c : msg.toCharArray()) {
            if (c == '\u00a7') { code = true; continue; }
            if (code) {
                code = false;
                char l = Character.toLowerCase(c);
                if (l == 'l') bold = true;
                else if (l == 'r' || (l >= '0' && l <= '9') || (l >= 'a' && l <= 'f')) bold = false;
                continue;
            }
            int w = switch (c) {
                case 'i', '!', ',', '.', ':', ';', '|', '\'' -> 1;
                case 'l', '`' -> 2;
                case 'I', 't', '[', ']', ' ', '"' -> 3;
                case 'f', 'k', '(', ')', '{', '}', '<', '>', '*' -> 4;
                case '@', '~' -> 6;
                default -> c > 127 ? 7 : 5;
            };
            px += w + (bold ? 2 : 1);
        }
        return " ".repeat(Math.max(0, (154 - px / 2) / 4)) + msg;
    }

    /** The green frame around a game's first and last words: as wide as the chat, one more and it goes on in the next line. */
    public static final String BAR = "\u00a7a\u00a7l" + "\u25ac".repeat(64);
}
