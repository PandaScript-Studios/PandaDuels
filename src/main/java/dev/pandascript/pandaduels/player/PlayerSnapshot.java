package dev.pandascript.pandaduels.player;

import dev.pandascript.pandaduels.util.ItemCodec;
import dev.pandascript.pandaduels.util.LocCodec;
import org.bukkit.GameMode;
import org.bukkit.Location;
import dev.pandascript.pandaduels.util.Compat;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;

import java.util.ArrayList;
import java.util.List;

/** Everything a match changes about a player, so it can be put back exactly. Capture and apply on the player's thread. */
public final class PlayerSnapshot {

    public static final int INVENTORY_SIZE = 41;

    private ItemStack[] inventory;
    private ItemStack[] enderChest;
    private int level;
    private float exp;
    private double health;
    private double maxHealth;
    private int food;
    private float saturation;
    private GameMode gameMode;
    private String location;
    private boolean allowFlight;
    private boolean flying;
    private final List<PotionEffect> effects = new ArrayList<>();

    private PlayerSnapshot() {
    }

    public static PlayerSnapshot capture(Player p) {
        PlayerSnapshot s = new PlayerSnapshot();
        s.inventory = p.getInventory().getContents();
        s.enderChest = p.getEnderChest().getContents();
        s.level = p.getLevel();
        s.exp = p.getExp();
        s.health = p.getHealth();
        AttributeInstance max = Compat.maxHealth(p);
        s.maxHealth = max == null ? 20 : max.getBaseValue();
        s.food = p.getFoodLevel();
        s.saturation = p.getSaturation();
        s.gameMode = p.getGameMode();
        s.location = LocCodec.encode(p.getLocation());
        s.allowFlight = p.getAllowFlight();
        s.flying = p.isFlying();
        s.effects.addAll(p.getActivePotionEffects());
        return s;
    }

    /** A copy with a different inventory: used to hand out a match's winnings in an own-inventory duel. */
    public PlayerSnapshot withInventory(ItemStack[] items) {
        PlayerSnapshot s = copy();
        s.inventory = items;
        return s;
    }

    public ItemStack[] inventory() {
        ItemStack[] out = new ItemStack[INVENTORY_SIZE];
        for (int i = 0; i < Math.min(INVENTORY_SIZE, inventory.length); i++) {
            out[i] = inventory[i] == null ? null : inventory[i].clone();
        }
        return out;
    }

    public Location location() {
        return LocCodec.decode(location);
    }

    /** Puts everything back except the location (teleport separately, it is async). */
    public void apply(Player p, boolean restoreInventory) {
        // Closing first sends the cursor and the 2x2 crafting grid back into the inventory, so with
        // restoreInventory they are overwritten below and nothing from the match is left in a hidden slot.
        p.closeInventory();
        if (restoreInventory) {
            p.getInventory().setContents(inventory());
            p.setItemOnCursor(null);
            if (enderChest != null) {
                p.getEnderChest().setContents(enderChest);
            }
        }
        p.setGameMode(gameMode);
        AttributeInstance max = Compat.maxHealth(p);
        if (max != null) {
            max.setBaseValue(maxHealth);
        }
        p.setHealth(Math.min(Math.max(0.5, health), maxHealth));
        p.setFoodLevel(food);
        p.setSaturation(saturation);
        p.setLevel(level);
        p.setExp(exp);
        p.setFireTicks(0);
        p.setFallDistance(0);
        p.setMaximumNoDamageTicks(20);
        for (PotionEffect e : p.getActivePotionEffects()) {
            p.removePotionEffect(e.getType());
        }
        p.addPotionEffects(effects);
        p.setAllowFlight(allowFlight || gameMode == GameMode.CREATIVE || gameMode == GameMode.SPECTATOR);
        p.setFlying(flying && p.getAllowFlight());
    }

    public String encode() {
        YamlConfiguration y = new YamlConfiguration();
        y.set("inventory", ItemCodec.encode(inventory));
        y.set("ender", enderChest == null ? null : ItemCodec.encode(enderChest));
        y.set("level", level);
        y.set("exp", exp);
        y.set("health", health);
        y.set("max-health", maxHealth);
        y.set("food", food);
        y.set("saturation", saturation);
        y.set("gamemode", gameMode.name());
        y.set("location", location);
        y.set("allow-flight", allowFlight);
        y.set("flying", flying);
        List<String> fx = new ArrayList<>();
        for (PotionEffect e : effects) {
            fx.add(e.getType().getKey().getKey() + ":" + e.getAmplifier() + ":" + e.getDuration());
        }
        y.set("effects", fx);
        return y.saveToString();
    }

    public static PlayerSnapshot decode(String text) {
        YamlConfiguration y = new YamlConfiguration();
        try {
            y.loadFromString(text);
        } catch (InvalidConfigurationException e) {
            throw new IllegalArgumentException("corrupt snapshot", e);
        }
        PlayerSnapshot s = new PlayerSnapshot();
        s.inventory = ItemCodec.decode(y.getString("inventory", ""), INVENTORY_SIZE);
        String ender = y.getString("ender");
        s.enderChest = ender == null ? null : ItemCodec.decode(ender, 27);
        s.level = y.getInt("level");
        s.exp = (float) y.getDouble("exp");
        s.health = y.getDouble("health", 20);
        s.maxHealth = y.getDouble("max-health", 20);
        s.food = y.getInt("food", 20);
        s.saturation = (float) y.getDouble("saturation", 5);
        s.gameMode = GameMode.valueOf(y.getString("gamemode", "SURVIVAL"));
        s.location = y.getString("location");
        s.allowFlight = y.getBoolean("allow-flight");
        s.flying = y.getBoolean("flying");
        for (String e : y.getStringList("effects")) {
            String[] p = e.split(":");
            var type = org.bukkit.Registry.EFFECT.get(org.bukkit.NamespacedKey.minecraft(p[0]));
            if (type != null) {
                s.effects.add(new PotionEffect(type, Integer.parseInt(p[2]), Integer.parseInt(p[1])));
            }
        }
        return s;
    }

    private PlayerSnapshot copy() {
        return decode(encode());
    }
}
