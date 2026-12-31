package net.h2020.minestom;

import net.kyori.adventure.text.Component;
import net.minestom.server.component.DataComponents;
import net.minestom.server.item.ItemStack;
import net.minestom.server.item.Material;
import net.minestom.server.item.component.EnchantmentList;
import net.minestom.server.item.enchant.Enchantment;
import net.minestom.server.potion.PotionEffect;
import net.minestom.server.potion.PotionType;
import net.minestom.server.registry.RegistryKey;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

/** The SkyWars starter kits, each with its contents for normal and for insane. */
public enum SkywarsKits {

    DEFAULT("Default", Material.WOODEN_PICKAXE, "Common", insane -> insane
            ? List.of(of(Material.IRON_PICKAXE), of(Material.IRON_AXE), of(Material.IRON_SHOVEL), of(Material.IRON_SWORD), of(Material.IRON_CHESTPLATE))
            : List.of(of(Material.WOODEN_PICKAXE), of(Material.WOODEN_AXE), of(Material.WOODEN_SHOVEL), of(Material.WOODEN_SWORD), of(Material.LEATHER_CHESTPLATE))),
    CACTUS("Cactus", Material.CACTUS, "Common", insane -> insane
            ? List.of(of(Material.CACTUS, 16), of(Material.SAND, 32), of(Material.LEATHER_CHESTPLATE, Enchantment.THORNS, 5),
                    of(Material.LEATHER_HELMET, Enchantment.THORNS, 5), of(Material.LEATHER_LEGGINGS, Enchantment.THORNS, 5))
            : List.of(of(Material.CACTUS, 8), of(Material.SAND, 16), of(Material.LEATHER_CHESTPLATE, Enchantment.THORNS, 5),
                    of(Material.LEATHER_HELMET, Enchantment.THORNS, 5))),
    ECOLOGIST("Ecologist", Material.OAK_LOG, "Common", insane -> List.of(
            more(of(insane ? Material.IRON_AXE : Material.STONE_AXE, Enchantment.EFFICIENCY, 2), Enchantment.SHARPNESS, 1),
            of(Material.OAK_LOG, 24), of(Material.LEATHER_LEGGINGS, Enchantment.PROTECTION, insane ? 3 : 1))),
    ENCHANTER("Enchanter", Material.ENCHANTING_TABLE, "Common", insane -> insane
            ? List.of(of(Material.ENCHANTING_TABLE), of(Material.EXPERIENCE_BOTTLE, 64), of(Material.BOOKSHELF, 8),
                    of(Material.GOLDEN_HELMET), of(Material.GOLDEN_CHESTPLATE), of(Material.GOLDEN_LEGGINGS), of(Material.GOLDEN_BOOTS))
            : List.of(of(Material.ENCHANTING_TABLE), of(Material.EXPERIENCE_BOTTLE, 64), of(Material.BOOKSHELF, 8),
                    of(Material.GOLDEN_LEGGINGS), of(Material.GOLDEN_BOOTS))),
    ENERGIX("Energix", Material.BLAZE_POWDER, "Common", insane -> List.of(
            drink(PotionType.STRENGTH, PotionEffect.STRENGTH, 1, insane ? 7 : 5), of(Material.LEATHER_LEGGINGS, Enchantment.PROTECTION, insane ? 2 : 1))),
    FROG("Frog", Material.LILY_PAD, "Common", insane -> List.of(
            splash(PotionType.LEAPING, PotionEffect.JUMP_BOOST, 2, 45), splash(PotionType.SWIFTNESS, PotionEffect.SPEED, 1, 45),
            of(Material.LEATHER_CHESTPLATE), of(Material.LEATHER_LEGGINGS), of(Material.LEATHER_BOOTS), of(Material.LILY_PAD, 16))),
    HEALER("Healer", Material.POTION, "Common", insane -> List.of(
            splash(PotionType.HEALING, PotionEffect.INSTANT_HEALTH, 1, 0).withAmount(3),
            splash(PotionType.REGENERATION, PotionEffect.REGENERATION, insane ? 2 : 1, insane ? 16 : 33).withAmount(2),
            of(Material.GOLDEN_APPLE, insane ? 2 : 1))),
    ROOKIE("Rookie", Material.STONE_SWORD, "Common", insane -> List.of(
            of(Material.LEATHER_HELMET), of(Material.LEATHER_CHESTPLATE), of(Material.LEATHER_LEGGINGS), of(Material.LEATHER_BOOTS),
            of(Material.STONE_SWORD), of(Material.GLASS, 16))),
    SCOUT("Scout", Material.IRON_BOOTS, "Common", insane -> List.of(
            of(insane ? Material.DIAMOND_SWORD : Material.WOODEN_SWORD),
            drink(PotionType.SWIFTNESS, PotionEffect.SPEED, insane ? 2 : 1, 60).withAmount(2), of(insane ? Material.DIAMOND_BOOTS : Material.IRON_BOOTS))),
    PRO("Pro", Material.IRON_CHESTPLATE, "Common", insane -> List.of(
            of(Material.IRON_HELMET), of(Material.IRON_CHESTPLATE), of(Material.IRON_SWORD, Enchantment.SHARPNESS, 1), of(Material.GLASS, 16), of(Material.GOLDEN_APPLE))),
    ARMORER("Armorer", Material.GOLDEN_CHESTPLATE, "Rare", insane -> insane
            ? List.of(of(Material.IRON_CHESTPLATE), of(Material.IRON_LEGGINGS), of(Material.DIAMOND_BOOTS),
                    splash(PotionType.HEALING, PotionEffect.RESISTANCE, 1, 10))
            : List.of(of(Material.GOLDEN_HELMET), of(Material.GOLDEN_CHESTPLATE))),
    BASEBALL_PLAYER("Baseball Player", Material.WOODEN_SWORD, "Rare", insane -> List.of(
            of(Material.IRON_HELMET, Enchantment.PROTECTION, insane ? 4 : 1), of(insane ? Material.STONE_SWORD : Material.WOODEN_SWORD, Enchantment.KNOCKBACK, 1)
                    .withCustomName(Component.text("Baseball Bat")))),
    FARMER("Farmer", Material.EGG, "Rare", insane -> insane
            ? List.of(of(Material.DIAMOND_LEGGINGS, Enchantment.PROJECTILE_PROTECTION, 4), of(Material.EGG, 16), of(Material.GOLDEN_APPLE))
            : List.of(of(Material.IRON_LEGGINGS, Enchantment.PROJECTILE_PROTECTION, 3), of(Material.EGG, 16))),
    FISHERMAN("Fisherman", Material.FISHING_ROD, "Rare", insane -> insane
            ? List.of(of(Material.FISHING_ROD, Enchantment.UNBREAKING, 10), of(Material.CHAINMAIL_HELMET, Enchantment.PROTECTION, 1),
                    of(Material.IRON_BOOTS, Enchantment.PROTECTION, 1))
            : List.of(of(Material.FISHING_ROD, Enchantment.UNBREAKING, 10), of(Material.CHAINMAIL_HELMET), of(Material.CHAINMAIL_LEGGINGS))),
    HUNTER("Hunter", Material.BOW, "Rare", insane -> List.of(of(Material.BOW, Enchantment.POWER, insane ? 2 : 1), of(Material.ARROW, insane ? 16 : 8))),
    KNIGHT("Knight", Material.GOLDEN_SWORD, "Rare", insane -> List.of(
            of(insane ? Material.IRON_SWORD : Material.GOLDEN_SWORD, Enchantment.SHARPNESS, 2), of(Material.GOLDEN_HELMET, Enchantment.PROTECTION, insane ? 2 : 1))),
    PHARAOH("Pharaoh", Material.EMERALD_BLOCK, "Rare", insane -> insane
            ? List.of(of(Material.GOLDEN_HELMET, Enchantment.PROTECTION, 4), of(Material.LEATHER_CHESTPLATE), of(Material.LEATHER_LEGGINGS),
                    of(Material.GOLDEN_BOOTS, Enchantment.PROTECTION, 4), of(Material.EMERALD_BLOCK, 42), of(Material.IRON_BLOCK, 16), of(Material.GOLD_BLOCK, 16))
            : List.of(of(Material.GOLDEN_HELMET), of(Material.LEATHER_CHESTPLATE), of(Material.LEATHER_LEGGINGS), of(Material.EMERALD_BLOCK, 42))),
    SNOWMAN("Snowman", Material.SNOWBALL, "Rare", insane -> List.of(
            of(Material.SNOWBALL, 16), of(insane ? Material.SNOWBALL : Material.SNOW_BLOCK, insane ? 16 : 2),
            of(insane ? Material.DIAMOND_SHOVEL : Material.IRON_SHOVEL, Enchantment.SHARPNESS, insane ? 3 : 2), of(Material.CARVED_PUMPKIN), of(Material.COAL_BLOCK, 16))),
    SPELEOLOGIST("Speleologist", Material.IRON_PICKAXE, "Rare", insane -> insane
            ? List.of(more(more(of(Material.DIAMOND_PICKAXE, Enchantment.EFFICIENCY, 3), Enchantment.SHARPNESS, 2), Enchantment.FORTUNE, 2),
                    of(Material.STONE, 24), of(Material.DIAMOND_HELMET))
            : List.of(more(of(Material.IRON_PICKAXE, Enchantment.EFFICIENCY, 3), Enchantment.SHARPNESS, 1), of(Material.STONE, 24), of(Material.GOLDEN_HELMET))),
    WARLOCK("Warlock", Material.SPLASH_POTION, "Rare", insane -> List.of(
            splash(PotionType.HARMING, PotionEffect.INSTANT_DAMAGE, 1, 0).withAmount(2), splash(PotionType.WEAKNESS, PotionEffect.WEAKNESS, 1, 15).withAmount(2),
            splash(PotionType.POISON, PotionEffect.POISON, 1, 8), of(Material.LEATHER_CHESTPLATE, Enchantment.PROTECTION, 2),
            of(Material.CHAINMAIL_BOOTS), of(Material.GOLDEN_APPLE, insane ? 2 : 1))),
    CANNONEER("Cannoneer", Material.TNT, "Legendary", insane -> List.of(
            of(Material.TNT, insane ? 24 : 16), of(Material.REDSTONE_BLOCK, insane ? 10 : 4),
            more(of(insane ? Material.DIAMOND_BOOTS : Material.IRON_BOOTS, Enchantment.FEATHER_FALLING, insane ? 4 : 3), Enchantment.BLAST_PROTECTION, insane ? 4 : 3),
            of(Material.WATER_BUCKET), of(Material.STONE_PRESSURE_PLATE, 4))),
    ENDERMAN("Enderman", Material.ENDER_PEARL, "Legendary", insane -> List.of(
            of(Material.ENDER_PEARL), of(Material.IRON_HELMET, Enchantment.PROTECTION, insane ? 2 : 1), of(Material.IRON_BOOTS, Enchantment.PROTECTION, insane ? 2 : 1))),
    JESTER("Jester", Material.GOLDEN_APPLE, "Legendary", insane -> {
        Material[] swords = {Material.WOODEN_SWORD, Material.STONE_SWORD, Material.GOLDEN_SWORD, Material.IRON_SWORD, Material.DIAMOND_SWORD};
        ItemStack sword = of(swords[java.util.concurrent.ThreadLocalRandom.current().nextInt(swords.length)]);
        return insane ? List.of(sword, of(Material.GOLDEN_APPLE, 2), splash(PotionType.REGENERATION, PotionEffect.REGENERATION, 2, 16).withAmount(2))
                : List.of(sword, of(Material.GOLDEN_APPLE, 2));
    }),
    PYRO("Pyro", Material.FLINT_AND_STEEL, "Legendary", insane -> {
        java.util.ArrayList<ItemStack> l = new java.util.ArrayList<>(List.of(of(Material.FLINT_AND_STEEL)));
        for (int i = insane ? 5 : 2; i > 0; i--) l.add(of(Material.LAVA_BUCKET));
        l.add(of(insane ? Material.DIAMOND_CHESTPLATE : Material.CHAINMAIL_CHESTPLATE));
        l.add(of(Material.CHAINMAIL_BOOTS));
        l.add(drink(PotionType.FIRE_RESISTANCE, PotionEffect.FIRE_RESISTANCE, 1, 120));
        return l;
    }),
    SALMON("Salmon", Material.SALMON, "Legendary", insane -> List.of(
            more(of(Material.SALMON, Enchantment.SHARPNESS, 2), Enchantment.KNOCKBACK, 1), of(Material.SPONGE, 16),
            of(Material.LEATHER_LEGGINGS, Enchantment.PROTECTION, insane ? 2 : 0), of(Material.LEATHER_BOOTS, Enchantment.PROTECTION, insane ? 2 : 0))),
    SLIME("Slime", Material.SLIME_BLOCK, "Legendary", insane -> insane
            ? List.of(more(of(Material.DIAMOND_BOOTS, Enchantment.FEATHER_FALLING, 10), Enchantment.PROTECTION, 3), of(Material.SLIME_BLOCK, 64))
            : List.of(of(Material.IRON_BOOTS, Enchantment.FEATHER_FALLING, 4), of(Material.SLIME_BLOCK, 32)));

    public final String displayName;
    public final Material icon;
    public final String rarity;
    private final Function<Boolean, List<ItemStack>> items;

    SkywarsKits(String displayName, Material icon, String rarity, Function<Boolean, List<ItemStack>> items) {
        this.displayName = displayName; this.icon = icon; this.rarity = rarity; this.items = items;
    }

    public List<ItemStack> contents(boolean insane) { return items.apply(insane); }

    /** Put the kit into an inventory - a player's on cage open, or a test chest to count it. */
    public void apply(net.minestom.server.inventory.AbstractInventory inventory, boolean insane) {
        for (ItemStack s : contents(insane)) inventory.addItemStack(s);
    }

    private static ItemStack of(Material m) { return ItemStack.of(m); }
    private static ItemStack of(Material m, int amount) { return ItemStack.of(m, amount); }
    private static ItemStack of(Material m, RegistryKey<Enchantment> enchantment, int level) { return more(ItemStack.of(m), enchantment, level); }

    private static ItemStack more(ItemStack stack, RegistryKey<Enchantment> enchantment, int level) {
        if (level <= 0) return stack;
        EnchantmentList current = stack.get(DataComponents.ENCHANTMENTS);
        return stack.with(DataComponents.ENCHANTMENTS, (current == null ? EnchantmentList.EMPTY : current).with(enchantment, level));
    }

    private static ItemStack drink(PotionType look, PotionEffect effect, int level, int seconds) { return SkywarsPotions.effect(look, effect, level, seconds, false); }
    private static ItemStack splash(PotionType look, PotionEffect effect, int level, int seconds) { return SkywarsPotions.effect(look, effect, level, seconds, true); }

    public static SkywarsKits byName(String s) {
        for (SkywarsKits k : values()) if (k.name().equalsIgnoreCase(s) || k.displayName.equalsIgnoreCase(s)) return k;
        // its name in the shop before it had the contents it has now
        return "ARCHER".equalsIgnoreCase(s) ? HUNTER : null;
    }

    /** Kit choice per player since the server started. */
    private static final Map<UUID, SkywarsKits> SELECTED = new ConcurrentHashMap<>();

    public static SkywarsKits selected(UUID player) {
        String choice = Cosmetics.skywarsKitChoice(player);
        if (choice != null) {
            SkywarsKits shop = byName(choice);
            if (shop != null) return shop;
        }
        return SELECTED.getOrDefault(player, DEFAULT);
    }

    public static void select(UUID player, SkywarsKits kit) {
        if (player != null && kit != null) SELECTED.put(player, kit);
    }
}
