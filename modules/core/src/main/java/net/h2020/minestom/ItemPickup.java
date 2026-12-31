package net.h2020.minestom;

import net.kyori.adventure.sound.Sound;
import net.minestom.server.entity.GameMode;
import net.minestom.server.entity.ItemEntity;
import net.minestom.server.entity.Player;
import net.minestom.server.event.Event;
import net.minestom.server.event.EventNode;
import net.minestom.server.event.item.PickupItemEvent;
import net.minestom.server.item.ItemStack;
import net.minestom.server.sound.SoundEvent;
import net.minestom.server.tag.Tag;

import java.util.concurrent.ThreadLocalRandom;

/**
 * Puts an item a player walks over into the inventory. Minestom finds it and takes it out of the world unless the event is
 * cancelled; the stack itself is ours to hand over. One that does not fit whole stays where it is.
 */
public final class ItemPickup {

    /** On what a team's forge made: the team, so that it can be shared out. */
    private static final Tag<String> FORGE = Tag.String("bw_forge");
    private static final double HEARD = 16;

    private ItemPickup() { }

    public static void install(EventNode<Event> events, Games games) {
        events.addListener(PickupItemEvent.class, event -> {
            if (!(event.getLivingEntity() instanceof Player p)) return;
            ItemEntity item = event.getItemEntity();
            LatticeGame game = games.gameAt(p.getInstance()) instanceof LatticeGame g ? g : null;
            if (!may(p, item, game) || !p.getInventory().addItemStack(event.getItemStack())) {
                event.setCancelled(true);
                return;
            }
            pop(item);
            if (game == null) return;
            String team = item.getTag(FORGE);
            if (team != null) game.onForgeItemPicked(p, event.getItemStack(), team);
            ItemPickupHook.fire(p, event.getItemStack().material(), game);
        });
    }

    private static boolean may(Player p, ItemEntity item, LatticeGame game) {
        ItemStack stack = item.getItemStack();
        return !p.isDead() && p.getGameMode() != GameMode.SPECTATOR
                && p.getInstance() != null && p.getInstance() == item.getInstance()
                && item.getTimeSinceSpawn() >= item.getPickupDelay()
                && !stack.isAir() && (game == null || game.canPickupItem(p));
    }

    private static void pop(ItemEntity item) {
        ThreadLocalRandom random = ThreadLocalRandom.current();
        float pitch = 2 + 1.4f * (random.nextFloat() - random.nextFloat());
        Sound sound = Sound.sound(SoundEvent.ENTITY_ITEM_PICKUP, Sound.Source.PLAYER, 0.2f, pitch);
        var at = item.getPosition();
        for (Player near : item.getInstance().getPlayers())
            if (near.getPosition().distanceSquared(at) <= HEARD * HEARD) near.playSound(sound, at.x(), at.y(), at.z());
    }
}
