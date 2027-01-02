package net.h2020.minestom;

import net.minestom.server.entity.Player;
import net.minestom.server.event.Event;
import net.minestom.server.event.EventNode;
import net.minestom.server.event.item.ItemDropEvent;
import net.minestom.server.item.ItemStack;

/**
 * What a player may not throw away. The throw itself is Polyp's: it takes place at the end of the tick, unless the event was
 * cancelled, so nothing may put an item into the world from here. It would lie there and still be in the hand.
 */
public final class ItemDrop {

    private ItemDrop() { }

    public static void install(EventNode<Event> events, Games games) {
        events.addListener(ItemDropEvent.class, drop -> {
            if (refused(drop.getPlayer(), drop.getItemStack(), games)) drop.setCancelled(true);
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
}
