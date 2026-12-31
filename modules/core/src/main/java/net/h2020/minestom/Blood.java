package net.h2020.minestom;

import net.minestom.server.coordinate.Pos;
import net.minestom.server.coordinate.Vec;
import net.minestom.server.entity.Player;
import net.minestom.server.event.Event;
import net.minestom.server.event.EventNode;
import net.minestom.server.event.entity.EntityDamageEvent;
import net.minestom.server.instance.block.Block;
import net.minestom.server.network.packet.server.play.ParticlePacket;
import net.minestom.server.particle.Particle;

/** Redstone splinters where a player is hit, for those who have "Blood & Gore" on. */
final class Blood {

    private static final int RANGE = 32;

    private Blood() { }

    static void install(EventNode<Event> events) {
        events.addListener(EntityDamageEvent.class, e -> {
            if (!(e.getEntity() instanceof Player hit)) return;
            // whether the hit counts is only known once every rule had its say
            hit.scheduleNextTick(entity -> { if (!e.isCancelled() && e.getDamage().getAmount() > 0) spray(hit); });
        });
    }

    private static void spray(Player hit) {
        if (hit.getInstance() == null) return;
        Pos at = hit.getPosition().add(0, 1, 0);
        ParticlePacket drops = null;
        for (Player near : hit.getInstance().getPlayers()) {
            if (Lobby.isBot(near) || near.getPosition().distanceSquared(at) > RANGE * RANGE || !Prefs.on(near.getUuid(), Prefs.Toggle.BLOOD)) continue;
            if (drops == null) drops = new ParticlePacket(Particle.BLOCK.withBlock(Block.REDSTONE_BLOCK), at, new Vec(0.2, 0.4, 0.2), 0.05f, 20);
            near.sendPacket(drops);
        }
    }
}
