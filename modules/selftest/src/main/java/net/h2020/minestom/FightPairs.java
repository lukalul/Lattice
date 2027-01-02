package net.h2020.minestom;

import net.h2020.minestom.ai.api.bot.BotSkill;
import net.h2020.minestom.ai.brain.ArenaBrain;
import net.minestom.server.MinecraftServer;
import net.minestom.server.coordinate.Pos;
import net.minestom.server.entity.Player;
import net.minestom.server.event.entity.EntityDamageEvent;
import net.minestom.server.instance.InstanceContainer;
import net.minestom.server.instance.block.Block;
import net.minestom.server.item.ItemStack;
import net.minestom.server.item.Material;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * How well bots fight: pairs of equally good ones on empty ground. {@code -Dlattice.fightpairs=24} pairs,
 * {@code .skill=0.7}, {@code .seconds=45}, {@code .from=100} for other bots, {@code .log=true} for a line per tick of
 * the first pair. Needs {@code -Dlattice.manualticks=true}; runs at the speed of a real server, because some of what the
 * bots do goes by the clock. Nobody dies: health is filled up every tick, only swings and hits are counted. The bots are
 * not in the registry, which would give them a lobby brain.
 */
final class FightPairs {
    private FightPairs() { }

    private static final int Y = 119, HALF = 24;

    private static final class Side {
        final Bot bot;
        int hits, run, best, combos, last = -100;
        Side(Bot bot) { this.bot = bot; }
    }

    static boolean run() {
        int pairs = Integer.getInteger("lattice.fightpairs", 0), from = Integer.getInteger("lattice.fightpairs.from", 0);
        if (pairs <= 0) return false;
        double of = Double.parseDouble(System.getProperty("lattice.fightpairs.skill", "0.7"));
        int ticks = 20 * Integer.getInteger("lattice.fightpairs.seconds", 45);
        boolean log = Boolean.getBoolean("lattice.fightpairs.log");
        LatticeGame rule = new LatticeGame() {
            @Override public String report() { return "fightpairs"; }
            @Override public void leave(java.util.UUID u) { }
        };
        List<Side[]> all = new ArrayList<>();
        BotSkill skill = new BotSkill(of, of, (int) Math.max(120, 300 - 120 * of), 6.5f + 5 * of, 0.6f, BotSkill.BridgeStyle.SHIFT, 1, 0.6, 0.3);
        for (int i = 0; i < pairs; i++) {
            InstanceContainer in = MinecraftServer.getInstanceManager().createInstanceContainer();
            in.setGenerator(unit -> unit.modifier().fillHeight(Y - 1, Y, Block.STONE));
            for (int x = -HALF; x <= HALF; x += 16) for (int z = -HALF; z <= HALF; z += 16) in.loadChunk(x >> 4, z >> 4).join();
            Games.current().add(in, rule);
            Side[] two = new Side[2];
            for (int k = 0; k < 2; k++) {
                Bot bot = new Bot("Pair" + (from + i) + (k == 0 ? "a" : "b"), skill);
                two[k] = new Side(bot);
                bot.spawn(in, start(k));
                bot.entity().teleport(start(k)).join();
                bot.entity().getInventory().setItemStack(0, ItemStack.of(Material.IRON_SWORD));
                bot.controller().selectHotbar(0);
            }
            all.add(two);
        }
        // joining a world gives a bot its usual brain a tick later; these get theirs after that
        for (int i = 0; i < 20; i++) BotGameTrace.step();
        for (Side[] two : all) for (Side s : two) s.bot.setBrain(new ArenaBrain().committed());
        int[] now = {0};
        MinecraftServer.getGlobalEventHandler().addListener(EntityDamageEvent.class, e -> {
            if (!(e.getEntity() instanceof Player victim) || !(e.getDamage().getAttacker() instanceof Player by) || e.isCancelled()) return;
            for (Side[] two : all) for (int k = 0; k < 2; k++) if (two[k].bot.entity() == by && two[1 - k].bot.entity() == victim) {
                Side s = two[k];
                s.hits++;
                s.run = now[0] - s.last <= 25 ? s.run + 1 : 1;
                s.last = now[0];
                two[1 - k].run = 0;
                if (s.run == 3) s.combos++;
                s.best = Math.max(s.best, s.run);
            }
        });
        double apart = 0;
        int near = 0, quiet = 0;
        int[][] swung = new int[pairs * 2][2];
        long next = System.nanoTime(), late = 0;
        for (; now[0] < ticks; now[0]++) {
            next += 50_000_000L;
            BotGameTrace.step();
            for (int i = 0; i < pairs; i++) {
                Side[] two = all.get(i);
                for (Side s : two) { s.bot.tickBrain(); s.bot.entity().setHealth(20f); }
                double d = two[0].bot.entity().getPosition().distance(two[1].bot.entity().getPosition());
                apart += d;
                for (int k = 0; k < 2; k++) {
                    int[] w = swung[i * 2 + k];
                    int swings = two[k].bot.controller().swings();
                    w[1] = d > 2.8 || swings != w[0] ? 0 : w[1] + 1;
                    w[0] = swings;
                    if (d <= 2.8) near++;
                    if (w[1] > 10) quiet++;     // in reach for longer than a hit keeps the other one safe
                    // out of the ground that was made: both back to the middle
                    Pos p = two[k].bot.entity().getPosition();
                    if (Math.abs(p.x()) > HALF - 2 || Math.abs(p.z()) > HALF - 2 || p.y() < Y - 2)
                        for (int j = 0; j < 2; j++) two[j].bot.entity().teleport(start(j));
                }
                if (log && i == 0) System.out.println(String.format(Locale.ROOT, "[pair] %d apart %.2f | %s | %s", now[0], d, line(two[0]), line(two[1])));
            }
            long left = next - System.nanoTime();
            if (left > 0) java.util.concurrent.locks.LockSupport.parkNanos(left);
            else late = Math.max(late, -left);
        }
        int hits = 0, swings = 0, combos = 0, best = 0;
        for (Side[] two : all) for (Side s : two) { hits += s.hits; swings += s.bot.controller().swings(); combos += s.combos; best += s.best; }
        double minutes = ticks / 1200.0 * pairs * 2;
        System.out.println(String.format(Locale.ROOT, "[fightpairs] skill %.2f: a bot lands %.1f hits a minute with %.1f swings | combos of 3 %d, longest %.1f on average"
                        + " | %.2f blocks apart | in reach %.0f%% of the time, without a swing for over half a second in %.0f%% of that | at most %d ms behind",
                of, hits / minutes, swings / minutes, combos, best / (2.0 * pairs), apart / ticks / pairs, 50.0 * near / ticks / pairs,
                100.0 * quiet / Math.max(1, near), late / 1_000_000));
        return true;
    }

    private static Pos start(int side) { return new Pos(side == 0 ? -4 : 4, Y, 0.5, side == 0 ? -90 : 90, 0); }

    private static String line(Side s) {
        if (!(s.bot.brain() instanceof ArenaBrain brain)) return String.valueOf(s.bot.brain());
        var motor = brain.context().motor;
        return String.format(Locale.ROOT, "y %.2f keys %+.0f/%+.0f%s %s hits %d swings %d", s.bot.entity().getPosition().y() - Y, motor.forward(),
                motor.strafe(), s.bot.entity().isSprinting() ? " sprint" : "", brain.context().combat.doing(), s.hits, s.bot.controller().swings());
    }
}
