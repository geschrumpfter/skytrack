package de.eldin.skytrack.forge;

import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** Groups of forge recipes that can be hidden. */
public enum ForgeCategory {
    DRILLS("Drills", Items.PRISMARINE_SHARD),
    DRILL_PARTS("Drill Parts", Items.HOPPER),
    MATERIALS("Materials", Items.IRON_INGOT),
    GEMSTONES("Gems", Items.AMETHYST_SHARD),
    REFORGES("Reforges", Items.ANVIL),
    ARMOR("Armor", Items.DIAMOND_CHESTPLATE),
    ACCESSORIES("Accessories", Items.EMERALD),
    PETS("Pets", Items.BONE),
    OTHER("Other", Items.BEACON);

    public final String label;
    private final Item iconItem;
    private ItemStack icon;

    ForgeCategory(String label, Item iconItem) {
        this.label = label;
        this.iconItem = iconItem;
    }

    public ItemStack icon() {
        if (icon == null) icon = new ItemStack(iconItem);
        return icon;
    }
}
