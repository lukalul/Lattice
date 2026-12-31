package net.h2020.minestom;

import net.minestom.server.coordinate.Pos;
import net.minestom.server.coordinate.Vec;
import net.minestom.server.entity.Entity;
import net.minestom.server.entity.EntityType;
import net.minestom.server.entity.Player;
import net.minestom.server.entity.damage.Damage;
import net.minestom.server.entity.damage.DamageType;
import net.minestom.server.instance.InstanceContainer;
import net.minestom.server.instance.block.Block;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Supplier;

/**
 * One ender dragon of the last minutes of a game. It circles the middle, dives at somebody after a while, tears up what
 * it flies through and throws back whom it touches. Minestom gives a dragon no behaviour of its own.
 */
public final class DragonFlight {

    private static final double RADIUS = 35, HEIGHT = 25, CIRCLING = 0.7, DIVING = 1.2, TURN = 0.12;
    private static final int DIVE_TICKS = 160, REACH = 3;

    private final Entity body;
    private final InstanceContainer world;
    private final Pos middle;
    private final Supplier<List<Player>> prey;
    private final Map<UUID, Integer> bitten = new HashMap<>();
    private Vec way = new Vec(1, 0, 0);
    private Player target;
    private int age, diveAt = 200 + ThreadLocalRandom.current().nextInt(200), diveEnd;

    /** @param prey those it may attack right now */
    public DragonFlight(InstanceContainer world, Pos middle, Supplier<List<Player>> prey) {
        this.world = world;
        this.middle = middle;
        this.prey = prey;
        body = new Entity(EntityType.ENDER_DRAGON);
        body.setNoGravity(true);
        double angle = ThreadLocalRandom.current().nextDouble() * Math.PI * 2;
        body.setInstance(world, middle.add(Math.cos(angle) * RADIUS, HEIGHT, Math.sin(angle) * RADIUS));
    }

    public Entity body() { return body; }
    public boolean gone() { return body.isRemoved(); }
    public void remove() { if (!body.isRemoved()) body.remove(); }

    /** Every tick. */
    public void tick() {
        if (gone() || body.getInstance() != world) return;
        age++;
        Pos at = body.getPosition();
        if (target == null && age >= diveAt) {
            List<Player> all = prey.get();
            if (!all.isEmpty()) {
                target = all.get(ThreadLocalRandom.current().nextInt(all.size()));
                diveEnd = age + DIVE_TICKS;
            }
        }
        if (target != null && (age >= diveEnd || !prey.get().contains(target) || at.distance(target.getPosition()) < 3)) {
            target = null;
            diveAt = age + 200 + ThreadLocalRandom.current().nextInt(300);
        }
        Pos to;
        if (target != null) to = target.getPosition().add(0, 1, 0);
        else {
            // a point on the circle a little ahead of where it is now
            double angle = Math.atan2(at.z() - middle.z(), at.x() - middle.x()) + 0.4;
            to = middle.add(Math.cos(angle) * RADIUS, HEIGHT, Math.sin(angle) * RADIUS);
        }
        Vec want = to.sub(at).asVec();
        if (want.lengthSquared() > 1e-6) {
            Vec turned = way.mul(1 - TURN).add(want.normalize().mul(TURN));
            way = turned.lengthSquared() < 1e-6 ? want.normalize() : turned.normalize();
        }
        Pos next = at.add(way.mul(target != null ? DIVING : CIRCLING));
        // a dragon's model looks backwards along its yaw
        float yaw = (float) (180 - Math.toDegrees(Math.atan2(way.x(), way.z())));
        if (!world.isChunkLoaded(next)) next = middle.add(0, HEIGHT, 0);
        body.teleport(next.withView(yaw, 0));
        if (age % 4 == 0) tear(next);
        bite(next);
    }

    private void bite(Pos at) {
        for (Player p : prey.get()) {
            if (p.getInstance() != world || p.getPosition().add(0, 1, 0).distance(at) > 4) continue;
            Integer last = bitten.get(p.getUuid());
            if (last != null && age - last < 20) continue;
            bitten.put(p.getUuid(), age);
            p.damage(new Damage(DamageType.MOB_ATTACK, body, body, at, 5f));
            Vec away = p.getPosition().sub(at).asVec().withY(0);
            if (away.lengthSquared() < 1e-6) away = way.withY(0);
            if (away.lengthSquared() > 1e-6) p.setVelocity(away.normalize().mul(16).withY(9));
        }
    }

    /** Blocks give way to it, all but the ones nothing blows up. */
    private void tear(Pos at) {
        for (int x = -REACH; x <= REACH; x++)
            for (int y = -REACH + 1; y <= REACH - 1; y++)
                for (int z = -REACH; z <= REACH; z++) {
                    if (x * x + y * y + z * z > REACH * REACH + 1) continue;
                    int bx = at.blockX() + x, by = at.blockY() + y, bz = at.blockZ() + z;
                    if (by < world.getCachedDimensionType().minY() || by >= world.getCachedDimensionType().maxY() || !world.isChunkLoaded(bx >> 4, bz >> 4)) continue;
                    Block b = world.getBlock(bx, by, bz);
                    if (b.air() || b.registry().explosionResistance() >= 1000) continue;
                    world.setBlock(bx, by, bz, Block.AIR);
                }
    }
}
