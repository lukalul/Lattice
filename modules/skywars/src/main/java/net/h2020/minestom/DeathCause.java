package net.h2020.minestom;

/** How a SkyWars player was eliminated; drives the 2020 default death messages. */
public enum DeathCause {
    MELEE, BOW, PROJECTILE, VOID, FALL, FIRE, EXPLOSION, DRAGON, DISCONNECT, OTHER;

    /** The default kill messages. v / k are already-coloured names. */
    public String message(String v, String k) {
        String e = "\u00a7e";
        if (k == null) return switch (this) {
            case VOID -> v + e + " fell into the void.";
            case DRAGON -> v + e + " was killed by an Ender Dragon.";
            case DISCONNECT -> null;
            default -> v + e + " died.";
        };
        return v + e + switch (this) {
            case BOW, PROJECTILE -> " was shot by ";
            case VOID -> " was thrown into the void by ";
            case FALL -> " was thrown off a cliff by ";
            default -> " was killed by ";
        } + k + e + ".";
    }
}
