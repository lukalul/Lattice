package net.h2020.minestom;

import net.minestom.server.coordinate.Pos;
import net.minestom.server.entity.Entity;
import net.minestom.server.entity.ItemEntity;
import net.minestom.server.instance.Instance;
import net.minestom.server.item.ItemStack;
import net.minestom.server.item.Material;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * A mid-map diamond or emerald generator, ported from the Bukkit {@code world.Generator}.
 *
 * <p>Diamond Tier I/II/III every 30/23/12 s, Emerald every 65/50/35 s, 55/40/27 in 3s and 4s; 4/8 and 2/6 items may lie
 * on the pad (solo/doubles vs 3s/4s). Drops real Minestom {@link ItemEntity}s with the forge's
 * pickup delay.
 */
public final class MidGenerator {

    public enum Kind {
        DIAMOND(Material.DIAMOND, new int[]{30, 23, 12}, new int[]{30, 23, 12}, 4, 8, "Diamond"),
        EMERALD(Material.EMERALD, new int[]{65, 50, 35}, new int[]{55, 40, 27}, 2, 6, "Emerald");

        public final Material drop;
        public final int[] intervals, bigIntervals;
        public final int cap, bigCap;
        public final String label;

        Kind(Material drop, int[] intervals, int[] bigIntervals, int cap, int bigCap, String label) {
            this.drop = drop;
            this.intervals = intervals;
            this.bigIntervals = bigIntervals;
            this.cap = cap;
            this.bigCap = bigCap;
            this.label = label;
        }
    }

    private final Kind kind;
    private final Pos at;
    private final int cap;
    private final int[] intervals;
    private int tier = 1;
    private int secondsLeft;
    /** The three floating lines over the pad: "Tier II", "Diamond", "Spawns in 12 seconds!" (Bukkit Generator). */
    private net.h2020.api.npc.Hologram holo;
    private final List<String> holoLines = new ArrayList<String>();
    /** The turning block over the pad. */
    private Entity display;

    public MidGenerator(Kind kind, Pos at, boolean bigMode) {
        this.kind = kind;
        this.at = at;
        this.cap = bigMode ? kind.bigCap : kind.cap;
        this.intervals = bigMode ? kind.bigIntervals : kind.intervals;
        this.secondsLeft = intervals[0];
    }

    public Kind kind() { return kind; }
    public Pos position() { return at; }
    public int tier() { return tier; }
    public int secondsLeft() { return secondsLeft; }
    public int cap() { return cap; }

    /** Put the 2020 display up over the generator pad (three hologram lines, top line first). */
    public void attach(Instance instance) {
        if (holo != null || instance == null) return;
        holoLines.clear();
        holoLines.add(tierText());
        holoLines.add(kind == Kind.DIAMOND ? "\u00a7b\u00a7lDiamond" : "\u00a72\u00a7lEmerald");
        holoLines.add(timerText());
        holo = new net.h2020.api.npc.Hologram(instance, at.add(0, TEXT, 0), holoLines);
        display = new Entity(net.minestom.server.entity.EntityType.BLOCK_DISPLAY);
        display.editEntityMeta(net.minestom.server.entity.metadata.display.BlockDisplayMeta.class, m -> {
            m.setBlockState(kind == Kind.DIAMOND ? net.minestom.server.instance.block.Block.DIAMOND_BLOCK
                    : net.minestom.server.instance.block.Block.EMERALD_BLOCK);
            m.setScale(new net.minestom.server.coordinate.Vec(SIZE, SIZE, SIZE));
            // it hangs from its corner: the middle belongs over the pad
            m.setTranslation(new net.minestom.server.coordinate.Vec(-SIZE / 2, 0, -SIZE / 2));
            m.setPosRotInterpolationDuration(1);
        });
        display.setNoGravity(true);
        display.setHasPhysics(false);
        display.setInstance(instance, floating(0));
    }

    private static final double SIZE = 0.6, HEIGHT = 3.45, TEXT = 4.4;

    /**
     * Where the block is after so many seconds: a quarter of a block up and down in four seconds, half a turn a
     * second, one way round on the way down and the other way round on the way up. At both ends the two ways meet.
     */
    private Pos floating(double seconds) {
        double wave = Math.PI * 2 * seconds / 4;
        float turned = (float) (seconds * 180 % 360);
        return at.add(0, HEIGHT + 0.25 * Math.sin(wave), 0).withView(Math.cos(wave) < 0 ? turned : -turned, 0f);
    }

    /** Once per playing tick; by the clock, so all blocks of a game move together. */
    public void animate() {
        if (display != null && !display.isRemoved()) display.teleport(floating(System.currentTimeMillis() % 4000 / 1000.0));
    }

    public List<String> holoLines() { return new ArrayList<String>(holoLines); }
    public net.h2020.api.npc.Hologram hologram() { return holo; }

    public void removeHologram() {
        if (holo != null) { holo.remove(); holo = null; }
        if (display != null) { if (!display.isRemoved()) display.remove(); display = null; }
    }

    private String tierText() {
        return "\u00a7eTier \u00a7c" + (tier == 1 ? "I" : tier == 2 ? "II" : "III");
    }

    private String timerText() {
        return "\u00a7eSpawns in \u00a7c" + secondsLeft + "\u00a7e"
                + (secondsLeft == 1 ? " second!" : " seconds!");
    }

    private void updateHolo(int line, String text) {
        if (line >= holoLines.size()) return;
        if (text.equals(holoLines.get(line))) return;
        holoLines.set(line, text);
        if (holo != null) holo.setLine(line, text);
    }

    public void setTier(int t) {
        tier = Math.max(1, Math.min(3, t));
        int interval = intervals[tier - 1];
        if (secondsLeft > interval) secondsLeft = interval;
        updateHolo(0, tierText());
        updateHolo(2, timerText());
    }

    /** Called once per playing second: count down, drop when it hits zero. */
    public void second(Instance instance) {
        secondsLeft--;
        if (secondsLeft <= 0) {
            spawn(instance);
            secondsLeft = intervals[tier - 1];
        }
        updateHolo(2, timerText());
    }

    /** How many of this generator's items are already lying on the pad. */
    public int present(Instance instance) {
        int present = 0;
        for (Entity e : instance.getNearbyEntities(at, 2.0)) {
            if (!(e instanceof ItemEntity item)) continue;
            ItemStack s = item.getItemStack();
            if (s.material() == kind.drop) present += s.amount();
        }
        return present;
    }

    private void spawn(Instance instance) {
        int present = present(instance);
        if (present >= cap) return;
        int give = Math.min(1, cap - present);
        ItemEntity item = new ItemEntity(ItemStack.of(kind.drop, give));
        item.setPickupDelay(Duration.ofMillis(500));
        item.setInstance(instance, at.add(0, 0.25, 0));
    }
}
