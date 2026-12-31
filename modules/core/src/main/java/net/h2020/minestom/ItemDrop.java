package net.h2020.minestom;

import net.minestom.server.coordinate.Pos;
import net.minestom.server.coordinate.Vec;
import net.minestom.server.entity.Player;
import net.minestom.server.event.Event;
import net.minestom.server.event.EventNode;
import net.minestom.server.event.inventory.InventoryCloseEvent;
import net.minestom.server.event.item.ItemDropEvent;
import net.minestom.server.item.ItemStack;
import net.minestom.server.utils.time.TimeUnit;

import java.util.concurrent.ThreadLocalRandom;

/** Throws what a player drops into the world, as 1.8 does. Minestom only takes it out of the hand and asks. */
public final class ItemDrop {

    /** Ticks before anybody can pick up what was thrown. */
    private static final int DELAY = 40;

    private ItemDrop() { }

    public static void install(EventNode<Event> events, Games games) {
        events.addListener(ItemDropEvent.class, drop -> {
            Player p = drop.getPlayer();
            if (drop.isCancelled()) return;
            if (p.getInstance() == null || drop.getItemStack().isAir() || refused(p, drop.getItemStack(), games)) drop.setCancelled(true);
            else toss(p, drop.getItemStack());
        });
        events.addListener(InventoryCloseEvent.class, close -> {
            // a chest drops what the cursor held by itself, the player's own inventory keeps it
            var own = close.getPlayer().getInventory();
            ItemStack held = own.getCursorItem();
            if (close.getInventory() != own || held.isAir()) return;
            if (close.getPlayer().dropItem(held)) own.setCursorItem(ItemStack.AIR);
        });
    }

    private static boolean refused(Player p, ItemStack stack, Games games) {
        if (Lobby.isInLobby(p) && (LobbyItems.isLobbyItem(stack) || Cosmetics.isCosmeticItem(stack))) return true;
        Games running = games == null ? Games.current() : games;
        if (running == null || !(running.gameAt(p.getInstance()) instanceof LatticeGame game)) return false;
        String why = game.itemDropDenial(p, stack);
        if (why != null && !why.isEmpty()) p.sendMessage(why);
        return why != null;
    }

    /** From just below the eyes along the look, a little upwards, and never twice quite the same way. */
    private static void toss(Player p, ItemStack stack) {
        ThreadLocalRandom random = ThreadLocalRandom.current();
        Pos eyes = p.getPosition().add(0, p.getEyeHeight() - 0.3, 0);
        double turn = random.nextDouble(2 * Math.PI), aside = random.nextDouble(0.02);
        Vec perTick = eyes.direction().mul(0.3)
                .add(aside * Math.cos(turn), 0.1 + (random.nextDouble() - random.nextDouble()) * 0.1, aside * Math.sin(turn));
        DroppedItemEntity item = new DroppedItemEntity(stack);
        item.setPickupDelay(DELAY, TimeUnit.SERVER_TICK);
        item.setInstance(p.getInstance(), eyes);
        item.setVelocity(perTick.mul(20)); // blocks a second
    }
}
