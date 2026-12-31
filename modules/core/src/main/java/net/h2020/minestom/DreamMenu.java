package net.h2020.minestom;

import net.minestom.server.entity.Player;
import net.minestom.server.inventory.Inventory;
import net.minestom.server.item.ItemStack;
import net.minestom.server.item.Material;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** The Dream mode of this week, which can be played, and those of the six weeks after it. */
public final class DreamMenu {

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d MMMM", Locale.ENGLISH);
    private static final int WIDTH = 34;
    private static Games games;
    private static MapCatalog catalog;

    private DreamMenu() { }

    public static void init(Games g, MapCatalog c) { games = g; catalog = c; }

    public static void open(Player p) { if (p != null) MenuStyle.open(p, "dream-modes", build()); }

    public static Inventory build() {
        Inventory inv = SettingsMenu.menu("Dream Calendar", 4);
        LocalDate today = LocalDate.now();
        int slot = 10;
        for (BedwarsDreamRotation.RotationEntry week : BedwarsDreamRotation.upcoming(today, 7))
            SettingsMenu.put(inv, slot++, icon(week, today), week.current() ? (p, click) -> play(p, week.mode()) : null);
        SettingsMenu.close(inv, 31);
        SettingsMenu.fill(inv, Material.GRAY_STAINED_GLASS_PANE);
        return inv;
    }

    private static ItemStack icon(BedwarsDreamRotation.RotationEntry week, LocalDate today) {
        List<String> lore = new ArrayList<>(wrapped(week.mode().description()));
        lore.add("");
        lore.add("\u00a77From \u00a7f" + DAY.format(week.startsAt()) + " \u00a77to \u00a7f" + DAY.format(week.endsAt().minusDays(1)));
        lore.add("");
        long days = ChronoUnit.DAYS.between(today, week.startsAt());
        if (week.current()) lore.addAll(List.of("\u00a7aThis week's Dream mode", "\u00a7eClick to play!"));
        else lore.add("\u00a7eStarts in " + days + (days == 1 ? " day" : " days"));
        return SettingsMenu.item(week.mode().icon(), (week.current() ? "\u00a76\u00a7l" : "\u00a7f\u00a7l") + week.mode().displayName(),
                lore.toArray(String[]::new));
    }

    private static List<String> wrapped(String text) {
        List<String> lines = new ArrayList<>();
        String rest = text;
        while (rest.length() > WIDTH) {
            int cut = rest.lastIndexOf(' ', WIDTH);
            if (cut <= 0) break;
            lines.add("\u00a77" + rest.substring(0, cut));
            rest = rest.substring(cut + 1);
        }
        lines.add("\u00a77" + rest);
        return lines;
    }

    private static void play(Player p, BedwarsDreamRotation.DreamMode dream) {
        GameModes.Mode mode = GameModes.byId(dream.modeId());
        p.closeInventory();
        if (mode == null || games == null) p.sendMessage("\u00a7cThis mode is not available right now.");
        else p.sendMessage(GameStart.byMode(games, catalog, p, mode));
    }
}
