package dev.pandascript.pandaduels.kit;

import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/** A loadout plus the rules a match with it follows. Contents use the 41-slot player inventory layout. */
public final class Kit {

    public static final int SIZE = 41;

    private final String id;
    private String displayName;
    private ItemStack icon = new ItemStack(Material.IRON_SWORD);
    private ItemStack[] contents = new ItemStack[SIZE];
    private final List<PotionEffect> effects = new ArrayList<>();
    private final Set<Rule> rules = EnumSet.noneOf(Rule.class);
    private KitSettings settings = new KitSettings();
    private boolean ranked;
    private boolean enabled = true;

    public Kit(String id) {
        this.id = id;
        this.displayName = id;
    }

    public String id() {
        return id;
    }

    public String displayName() {
        return displayName;
    }

    public void displayName(String n) {
        this.displayName = n;
    }

    public ItemStack icon() {
        return icon.clone();
    }

    public void icon(ItemStack icon) {
        this.icon = icon.clone();
    }

    /** A copy, safe to hand to a player. */
    public ItemStack[] contents() {
        ItemStack[] out = new ItemStack[SIZE];
        for (int i = 0; i < SIZE; i++) {
            out[i] = contents[i] == null ? null : contents[i].clone();
        }
        return out;
    }

    public void contents(ItemStack[] items) {
        ItemStack[] copy = new ItemStack[SIZE];
        for (int i = 0; i < Math.min(SIZE, items.length); i++) {
            copy[i] = items[i] == null ? null : items[i].clone();
        }
        this.contents = copy;
    }

    public List<PotionEffect> effects() {
        return effects;
    }

    public Set<Rule> rules() {
        return rules;
    }

    public boolean has(Rule rule) {
        return rules.contains(rule);
    }

    public KitSettings settings() {
        return settings;
    }

    public void settings(KitSettings s) {
        this.settings = s;
    }

    public boolean ranked() {
        return ranked;
    }

    public void ranked(boolean r) {
        this.ranked = r;
    }

    public boolean enabled() {
        return enabled;
    }

    public void enabled(boolean e) {
        this.enabled = e;
    }

    public boolean allowsBuilding() {
        return has(Rule.BUILD) || has(Rule.SPLEEF) || has(Rule.BREAK_ANY);
    }
}
