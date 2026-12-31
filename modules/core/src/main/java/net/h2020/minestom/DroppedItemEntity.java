package net.h2020.minestom;

import net.minestom.server.entity.ItemEntity;
import net.minestom.server.event.EventDispatcher;
import net.minestom.server.event.entity.EntityItemMergeEvent;
import net.minestom.server.item.ItemStack;
import net.minestom.server.timer.TaskSchedule;

/**
 * An item on the ground with the two habits of 1.8 that Minestom's own lacks: it is gone after five minutes, and equal
 * stacks that lie together join at once, not only when they can be picked up.
 */
public final class DroppedItemEntity extends ItemEntity {

    private static final int LIFE = 5 * 60 * 20;
    private static final double REACH = 0.5;

    public DroppedItemEntity(ItemStack stack) {
        super(stack);
        setMergeable(false); // Minestom's own joining would wait for the delay; join() below does it
    }

    @Override
    public void spawn() {
        super.spawn();
        scheduler().buildTask(this::remove).delay(TaskSchedule.tick(LIFE)).schedule();
    }

    @Override
    public void update(long time) {
        super.update(time);
        if (getAliveTicks() % 10 == 0 && !isRemoved() && getInstance() != null) join();
    }

    /** Takes in the stacks around it that are the same and still fit. */
    private void join() {
        for (var near : getInstance().getNearbyEntities(getPosition(), REACH)) {
            if (near == this || near.isRemoved() || !(near instanceof ItemEntity other)) continue;
            if (!other.isMergeable() && !(other instanceof DroppedItemEntity)) continue;
            ItemStack mine = getItemStack(), theirs = other.getItemStack();
            int both = mine.amount() + theirs.amount();
            if (!mine.isSimilar(theirs) || both > mine.maxStackSize()) continue;
            EntityItemMergeEvent merge = new EntityItemMergeEvent(this, other, mine.withAmount(both));
            EventDispatcher.callCancellable(merge, () -> {
                setItemStack(merge.getResult());
                other.remove();
            });
        }
    }
}
