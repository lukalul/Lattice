package net.h2020.minestom;

import net.minestom.server.coordinate.Pos;
import net.minestom.server.entity.ItemEntity;
import net.minestom.server.instance.Instance;
import net.minestom.server.item.ItemStack;
import net.minestom.server.item.Material;

import java.time.Duration;

/**
 * The forge on a team's island: iron, gold and, from the Emerald Forge on, emeralds, each on its own clock. What it gives
 * and how fast is in {@link GeneratorSpeed}. The items lie on the forge and can be picked up after half a second.
 */
public final class TeamForge {

    private final Instance instance;
    private final Pos at;
    private final String team;
    private final GeneratorSpeed speed;
    private final boolean big;

    /** bedwars.generator-rate: 1 is the original's pace, 2 twice as much. */
    private final double rate = BedwarsSettings.get().generatorRate;
    private double iron, gold, emerald;
    private int level, age;

    /** Ingots produced since the forge started, counted in ingots rather than drops. */
    public int ironProduced;

    public TeamForge(Instance instance, String team, Pos at, GeneratorSpeed speed, boolean big) {
        this.instance = instance;
        this.team = team;
        this.at = at;
        this.speed = speed == null ? GeneratorSpeed.FAST : speed;
        this.big = big;
    }

    public String team() { return team; }
    public int ironProduced() { return ironProduced; }
    public void setLevel(int level) { this.level = level; }

    private boolean boost() { return age < GeneratorSpeed.BOOST; }

    private int pace() { return boost() ? Math.max(2, level) : level; }

    /** Ticks between iron drops at the current level, once the start of the game is over. */
    public double ironIntervalTicks() { return GeneratorSpeed.ironTicks(big, level); }

    /** Called every server tick. */
    public void tick() {
        int pace = pace(), emeralds = GeneratorSpeed.emeraldTicks(big, level);
        if ((iron += rate) >= GeneratorSpeed.ironTicks(big, pace)) {
            iron = 0;
            int batch = speed.ironPerDrop(big);
            drop(Material.IRON_INGOT, batch, GeneratorSpeed.ironCap(level, boost()));
            ironProduced += batch;
        }
        if ((gold += rate) >= GeneratorSpeed.goldTicks(big, pace)) {
            gold = 0;
            drop(Material.GOLD_INGOT, 1, GeneratorSpeed.goldCap(level));
        }
        if (emeralds > 0 && (emerald += rate) >= emeralds) {
            emerald = 0;
            drop(Material.EMERALD, 1, GeneratorSpeed.emeraldCap(big, level));
        }
        age++;
    }

    /** Drop an item on the forge, up to the per-material cap that is already lying there. */
    private void drop(Material material, int amount, int cap) {
        int present = 0;
        for (net.minestom.server.entity.Entity e : instance.getNearbyEntities(at, 2.0)) {
            if (!(e instanceof ItemEntity item)) continue;
            ItemStack s = item.getItemStack();
            if (s.material() == material) present += s.amount();
        }
        if (present >= cap) return;
        int give = Math.min(amount, cap - present);
        ItemEntity item = new ItemEntity(ItemStack.of(material, give));
        item.setPickupDelay(Duration.ofMillis(500));
        item.setTag(net.minestom.server.tag.Tag.String("bw_forge"), team);
        item.setInstance(instance, at.add(0, 0.2, 0));
    }
}
