package net.h2020.minestom;

import net.kyori.adventure.text.Component;
import net.minestom.server.component.DataComponents;
import net.minestom.server.entity.Player;
import net.minestom.server.entity.PlayerSkin;
import net.minestom.server.inventory.Inventory;
import net.minestom.server.item.ItemStack;
import net.minestom.server.item.Material;
import net.minestom.server.network.player.ResolvableProfile;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Friends and party as chests, behind "Social" in the profile menu. Every button runs the command it stands for. */
final class SocialMenu {

    private static final int[] HEADS = {19, 20, 21, 22, 23, 24, 25, 28, 29, 30, 31, 32, 33, 34};

    private SocialMenu() { }

    private static ItemStack head(UUID id, String name, String... lore) {
        ItemStack head = SettingsMenu.item(Material.PLAYER_HEAD, name, lore);
        Player on = Social.online(id);
        PlayerSkin skin = on == null ? null : on.getSkin();
        return skin == null ? head : head.with(DataComponents.PROFILE, new ResolvableProfile(skin));
    }

    private static void tabs(Inventory inv, Player p, boolean friends) {
        int count = FriendList.of(p.getUuid()).size();
        SettingsMenu.put(inv, 3, SettingsMenu.item(Material.PLAYER_HEAD, "\u00a7aFriends", "\u00a77View your friends and add new ones.", "",
                "\u00a77Friends: \u00a7b" + count, "", friends ? "\u00a7aCurrently selected!" : "\u00a7eClick to view!"), (pl, t) -> openFriends(pl, 1));
        Party party = Party.of(p);
        SettingsMenu.put(inv, 5, SettingsMenu.item(Material.CAKE, "\u00a7aParty", "\u00a77Play together with your friends.", "",
                "\u00a77Members: \u00a7b" + (party == null ? 0 : party.size()), "", friends ? "\u00a7eClick to view!" : "\u00a7aCurrently selected!"), (pl, t) -> openParty(pl));
        for (int i = 9; i < 18; i++)
            inv.setItemStack(i, SettingsMenu.item(i == (friends ? 12 : 14) ? Material.LIME_STAINED_GLASS_PANE : Material.GRAY_STAINED_GLASS_PANE, " "));
    }

    private static void run(Player p, String command) {
        p.closeInventory();
        net.minestom.server.MinecraftServer.getCommandManager().execute(p, command);
    }

    static Inventory openFriends(Player p, int page) {
        Inventory inv = SettingsMenu.menu("Friends", 6);
        tabs(inv, p, true);
        List<FriendList.Friend> all = FriendList.sorted(p.getUuid(), false);
        int from = (page - 1) * HEADS.length;
        for (int i = 0; i < HEADS.length && from + i < all.size(); i++) {
            FriendList.Friend f = all.get(from + i);
            boolean on = FriendList.shownOnline(Social.online(f.id()));
            List<String> lore = new ArrayList<>(List.of("\u00a77This player " + FriendList.whereabouts(f.id()), "\u00a77Friends for \u00a7e" + FriendList.ago(f.since())));
            if (f.best()) lore.add("\u00a76Best friend");
            if (!f.nick().isEmpty()) lore.add("\u00a77Nickname: \u00a7f" + f.nick());
            lore.addAll(List.of("", "\u00a7eLeft-click to message", "\u00a7eRight-click to invite to your party", "\u00a7eShift-click to toggle best friend"));
            String name = Profiles.get(f.id()).name;
            SettingsMenu.put(inv, HEADS[i], on ? head(f.id(), Social.name(f.id()), lore.toArray(String[]::new))
                    : SettingsMenu.item(Material.SKELETON_SKULL, Social.name(f.id()), lore.toArray(String[]::new)), (pl, t) -> {
                switch (t) {
                    case RIGHT_CLICK -> run(pl, "party invite " + name);
                    case SHIFT_CLICK, START_SHIFT_CLICK -> { run(pl, "friend best " + name); openFriends(pl, page); }
                    default -> run(pl, "msg " + name);
                }
            });
        }
        if (all.isEmpty()) SettingsMenu.put(inv, 22, SettingsMenu.item(Material.PAPER, "\u00a7cYou don't have any friends yet!",
                "\u00a77Add some with \u00a7b/friend add player"), null);
        if (page > 1) SettingsMenu.put(inv, 45, SettingsMenu.item(Material.ARROW, "\u00a7aPrevious Page"), (pl, t) -> openFriends(pl, page - 1));
        if (from + HEADS.length < all.size()) SettingsMenu.put(inv, 53, SettingsMenu.item(Material.ARROW, "\u00a7aNext Page"), (pl, t) -> openFriends(pl, page + 1));
        SettingsMenu.put(inv, 48, SettingsMenu.item(Material.ARROW, "\u00a7aGo Back", "\u00a77To My Profile"), (pl, t) -> LobbyMenus.openProfile(pl));
        SettingsMenu.put(inv, 50, SettingsMenu.item(Material.BOOK, "\u00a7aFriend Requests", "\u00a77See who wants to be your friend.", "",
                "\u00a7eClick to view!"), (pl, t) -> run(pl, "friend requests"));
        SettingsMenu.show(p, inv);
        return inv;
    }

    static Inventory openParty(Player p) {
        Inventory inv = SettingsMenu.menu("Party", 6);
        tabs(inv, p, false);
        Party party = Party.of(p);
        if (party == null) {
            SettingsMenu.put(inv, 22, SettingsMenu.item(Material.PAPER, "\u00a7cYou are not currently in a party.", "\u00a77Invite somebody with \u00a7b/party <player>"), null);
        } else {
            boolean leads = party.isLeader(p.getUuid());
            List<UUID> all = party.members();
            for (int i = 0; i < HEADS.length && i < all.size(); i++) {
                UUID id = all.get(i);
                String name = Profiles.get(id).name;
                String role = party.isLeader(id) ? "Party Leader" : party.isModerator(id) ? "Party Moderator" : "Party Member";
                boolean on = Social.online(id) != null, mine = leads && !id.equals(p.getUuid());
                String[] lore = mine ? new String[]{"\u00a77" + role, on ? "\u00a7aOnline" : "\u00a7cOffline", "", "\u00a7eLeft-click to promote", "\u00a7eRight-click to kick"}
                        : new String[]{"\u00a77" + role, on ? "\u00a7aOnline" : "\u00a7cOffline"};
                ItemStack icon = on ? head(id, Social.name(id), lore) : SettingsMenu.item(Material.SKELETON_SKULL, Social.name(id), lore);
                SettingsMenu.put(inv, HEADS[i], icon, !mine ? null : (pl, t) -> {
                    run(pl, (t == net.minestom.server.inventory.click.ClickType.RIGHT_CLICK ? "party kick " : "party promote ") + name);
                    if (Party.of(pl) != null) openParty(pl);
                });
            }
            if (leads) {
                SettingsMenu.put(inv, 46, SettingsMenu.item(Material.ENDER_PEARL, "\u00a7aWarp Party", "\u00a77Brings your party to you.", "", "\u00a7eClick to warp!"), (pl, t) -> run(pl, "party warp"));
                SettingsMenu.put(inv, 52, SettingsMenu.item(Material.TNT, "\u00a7cDisband Party", "\u00a77Ends the party.", "", "\u00a7eClick to disband!"), (pl, t) -> run(pl, "party disband"));
                SettingsMenu.put(inv, 47, toggle("All Invite", "Lets every member invite others.", party.allInvite()), (pl, t) -> { run(pl, "party settings allinvite"); openParty(pl); });
                SettingsMenu.put(inv, 51, toggle("Private Game", "Games are played by your party alone.", party.privateGame()), (pl, t) -> { run(pl, "party private"); openParty(pl); });
            }
            SettingsMenu.put(inv, 50, SettingsMenu.item(Material.OAK_DOOR, "\u00a7cLeave Party", "", "\u00a7eClick to leave!"), (pl, t) -> run(pl, "party leave"));
        }
        SettingsMenu.put(inv, 48, SettingsMenu.item(Material.ARROW, "\u00a7aGo Back", "\u00a77To My Profile"), (pl, t) -> LobbyMenus.openProfile(pl));
        SettingsMenu.show(p, inv);
        return inv;
    }

    private static ItemStack toggle(String name, String about, boolean on) {
        return SettingsMenu.item(on ? Material.LIME_DYE : Material.GRAY_DYE, "\u00a7" + (on ? "a" : "c") + name, "\u00a77" + about, "",
                on ? "\u00a7eClick to disable!" : "\u00a7eClick to enable!");
    }
}
