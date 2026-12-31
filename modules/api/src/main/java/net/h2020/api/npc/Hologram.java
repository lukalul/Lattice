package net.h2020.api.npc;

import net.h2020.api.core.Messages;
import net.minestom.server.coordinate.Pos;
import net.minestom.server.entity.Entity;
import net.minestom.server.entity.EntityType;
import net.minestom.server.entity.metadata.other.ArmorStandMeta;
import net.minestom.server.instance.Instance;

import java.util.ArrayList;
import java.util.List;

/**
 * Floating text: one invisible marker armor stand per line. Whoever comes near sees it, as with any other entity: a
 * list of viewers of its own would miss everybody who comes later, and would leave the stands behind in a chunk the
 * client drops when somebody walks away.
 */
public final class Hologram {
    public static final double SPACING = 0.28;
    /** A marker armor stand renders its custom name ~0.5 above its feet (Bukkit world.Hologram). */
    private static final double MARKER_NAME_OFFSET = 0.5;

    private final List<Entity> stands = new ArrayList<>();
    private final List<String> lines = new ArrayList<>();
    private final Pos bottom;
    private final Instance instance;

    public Hologram(Instance instance, Pos bottom, List<String> initial) {
        this.instance = instance;
        this.bottom = bottom;
        int n = initial.size();
        for (int i = 0; i < n; i++) {
            Entity as = new Entity(EntityType.ARMOR_STAND);
            as.setNoGravity(true);
            as.setInvisible(true);
            as.setCustomName(Messages.component(initial.get(i)));
            as.setCustomNameVisible(true);
            try {
                as.editEntityMeta(ArmorStandMeta.class, m -> {
                    m.setMarker(true);
                    m.setSmall(true);
                    m.setHasNoBasePlate(true);
                });
            } catch (Throwable ignored) { }
            double y = bottom.y() + (n - 1 - i) * SPACING - MARKER_NAME_OFFSET;
            as.setInstance(instance, new Pos(bottom.x(), y, bottom.z(), 0f, 0f)).join();
            stands.add(as);
            lines.add(initial.get(i));
        }
    }

    public Pos bottom() { return bottom; }

    public List<String> lines() { return new ArrayList<String>(lines); }

    public List<Integer> entityIds() {
        List<Integer> ids = new ArrayList<>();
        for (Entity as : stands) ids.add(as.getEntityId());
        return ids;
    }

    /** Current position of each line's armor stand, top line first. */
    public List<Pos> standPositions() {
        List<Pos> out = new ArrayList<>();
        for (Entity as : stands) out.add(as.getPosition());
        return out;
    }

    public void setLine(int index, String text) {
        if (index < 0 || index >= stands.size() || text.equals(lines.get(index))) return;
        lines.set(index, text);
        stands.get(index).setCustomName(Messages.component(text));
    }

    public void remove() {
        for (Entity as : stands) as.remove();
        stands.clear();
    }
}
