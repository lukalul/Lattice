package net.h2020.minestom;

import io.github.term4.polyp.MechanicsKeys;
import io.github.term4.polyp.MechanicsProfile;
import io.github.term4.polyp.Polyp;
import io.github.term4.polyp.api.event.damage.DamageEvent;
import io.github.term4.polyp.api.event.explosion.TntPrimeEvent;
import io.github.term4.polyp.config.KeySet;
import io.github.term4.polyp.mechanics.attack.AttackSystem;
import io.github.term4.polyp.mechanics.attribute.AttributeSystem;
import io.github.term4.polyp.mechanics.blocking.BlockingSystem;
import io.github.term4.polyp.mechanics.consumable.ConsumableSystem;
import io.github.term4.polyp.mechanics.damage.DamageConfig;
import io.github.term4.polyp.mechanics.damage.DamageSystem;
import io.github.term4.polyp.mechanics.damage.types.fall.FallDamage;
import io.github.term4.polyp.mechanics.explosion.BlockBreaking;
import io.github.term4.polyp.mechanics.explosion.ExplosionConfig;
import io.github.term4.polyp.mechanics.explosion.ExplosionSystem;
import io.github.term4.polyp.mechanics.hunger.HungerSystem;
import io.github.term4.polyp.mechanics.knockback.KnockbackSystem;
import io.github.term4.polyp.mechanics.projectile.ProjectileSystem;
import io.github.term4.polyp.platform.compatibility.Compat18;
import io.github.term4.polyp.platform.fixes.FixesLegacy;
import io.github.term4.polyp.platform.fixes.FixesSystem;
import io.github.term4.polyp.presets.Preset;
import io.github.term4.polyp.util.HeldItems;
import io.github.term4.polyp.vri.Vri;
import io.github.term4.polyp.vri.VriConfig;
import net.kyori.adventure.text.Component;
import net.minestom.server.coordinate.BlockVec;
import net.minestom.server.coordinate.Point;
import net.minestom.server.entity.Entity;
import net.minestom.server.entity.Player;
import net.minestom.server.event.Event;
import net.minestom.server.event.EventNode;
import net.minestom.server.event.player.PlayerBlockPlaceEvent;
import net.minestom.server.instance.Instance;
import net.minestom.server.instance.block.Block;

/**
 * Fighting as in 1.8: hits, armour, bows, throws, knockback, hunger, falls and explosions come from the Polyp library with
 * its Hypixel numbers. What is set here is only where Lattice's games have a rule of their own.
 */
final class Pvp {

    private Pvp() { }

    static void install(EventNode<Event> events, Games games, Instance lobby) {
        Polyp polyp = Polyp.getInstance();
        // the players are Minestom's own: 1.8 clients are served by the via module, not by Polyp's packets
        polyp.installPlayerProvider = false;
        polyp.metaFix = false;
        polyp.installWorldSounds = false;
        polyp.init();

        MechanicsProfile hypixel = Preset.HYPIXEL_BEDWARS.profile();
        polyp.profiles().setGlobal(hypixel.toBuilder()
                .set(MechanicsKeys.COMPAT, Compat18.config())
                .set(MechanicsKeys.FIXES, FixesLegacy.config())
                .set(MechanicsKeys.PROJECTILES, ArrowDamage.in(hypixel.get(MechanicsKeys.PROJECTILES)))
                // a game lights its TNT itself when it is put down; pickups are ours (ItemPickup)
                .set(MechanicsKeys.TNT, hypixel.get(MechanicsKeys.TNT).toBuilder().igniteOnPlace(false).build())
                // without itemDrop Polyp does not leave a throw alone, it cancels it, and the item stays in the hand
                .set(MechanicsKeys.VRI, VriConfig.builder().tntIgnite(true).itemDrop(true).build())
                .set(MechanicsKeys.EXPLOSION, explosions(hypixel.get(MechanicsKeys.EXPLOSION), games))
                .build());
        polyp.profiles().setInstance(lobby, MechanicsKeys.DAMAGE,
                DamageConfig.builder(hypixel.get(MechanicsKeys.DAMAGE)).enabledTypes(KeySet.except(FallDamage.KEY)).build());

        AttackSystem.install(polyp);
        DamageSystem.install(polyp);
        KnockbackSystem.install(polyp);
        ProjectileSystem.install(polyp);
        AttributeSystem.install(polyp);
        ConsumableSystem.install(polyp);
        BlockingSystem.install(polyp);
        HungerSystem.install(polyp);
        FixesSystem.install(polyp);
        Vri.install(polyp);
        ExplosionSystem.install(polyp, polyp.profiles().resolve(null, MechanicsKeys.EXPLOSION));

        events.addListener(TntPrimeEvent.class, event -> {
            if (!(games.gameAt(event.world().instance()) instanceof LatticeGame game)) event.setCancelled(true);
            else if (event.cause() == TntPrimeEvent.Cause.PLACEMENT && event.igniter() instanceof Player p && event.blockPos() != null) {
                Point at = event.blockPos();
                String denied = game.placeDenial(p, new BlockVec(at.blockX(), at.blockY(), at.blockZ()), Block.TNT);
                if (denied == null) return;
                event.setCancelled(true);
                p.sendMessage(Component.text(denied));
            }
        });
        // who is out of the game does not get hurt by a fall
        events.addListener(DamageEvent.class, event -> {
            if (FallDamage.KEY.equals(event.type().key()) && ghost(games, event.target())) event.setCancelled(true);
        });
    }

    /** TNT put down in a game burns at once and is no block at all. */
    static void placeTnt(PlayerBlockPlaceEvent event) {
        ExplosionSystem explosions = Polyp.getInstance().module(ExplosionSystem.class);
        if (explosions.primeTnt(event.getInstance(), event.getBlockPosition(), event.getPlayer(), TntPrimeEvent.Cause.PLACEMENT) != null)
            HeldItems.consumeOne(event.getPlayer(), event.getHand());
    }

    private static boolean ghost(Games games, Entity entity) {
        return entity instanceof Player p && games.gameAt(p.getInstance()) instanceof LatticeGame game && game.isGhost(p);
    }

    /** Explosions take only the blocks the running game allows, those drop nothing, and what stands behind glass is safe. */
    private static ExplosionConfig explosions(ExplosionConfig base, Games games) {
        BlockBreaking glassProof = io.github.term4.polyp.presets.hypixel.Explosion.blockBreaking();
        return base.toBuilder().blockBreaking(io.github.term4.polyp.presets.vanilla18.Explosion.blockBreaking().toBuilder()
                .interaction(BlockBreaking.Interaction.DESTROY_NO_DROPS)
                .shielding((hit, world, centre, power, own, explosion) ->
                        BlockBreaking.Shielding.OCCLUSION.apply(hit, world, centre, power, glassProof, explosion))
                .breakRule((block, at, explosion) -> games.gameAt(explosion.instance()) instanceof LatticeGame game
                        && game.canExplosionBreak(at, block))
                .build()).build();
    }
}
