package dev.pandascript.pandaduels.kit;

import dev.pandascript.pandaduels.util.ItemCodec;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Logger;

public final class KitManager {

    private final File file;
    private final Logger log;
    private final Map<String, Kit> kits = new ConcurrentHashMap<>();
    /** Version 2 added no_friendly_fire and build_height_limit; older files get them on every kit that relied on the old behaviour. */
    private static final int RULES_VERSION = 2;
    /** Kits that failed to load, kept as read so save() doesn't delete them from kits.yml. */
    private final Map<String, Object> unreadable = new ConcurrentHashMap<>();

    public KitManager(File dataFolder, Logger log) {
        this.file = new File(dataFolder, "kits.yml");
        this.log = log;
    }

    public Collection<Kit> all() {
        return Collections.unmodifiableCollection(kits.values());
    }

    public List<Kit> enabled() {
        List<Kit> out = new ArrayList<>();
        for (Kit k : kits.values()) {
            if (k.enabled()) {
                out.add(k);
            }
        }
        out.sort((a, b) -> a.id().compareTo(b.id()));
        return out;
    }

    public Kit get(String id) {
        if (id == null) {
            return null;
        }
        Kit k = kits.get(id.toLowerCase(Locale.ROOT));
        return k != null || !id.equalsIgnoreCase(OWN) ? k : own;
    }

    /** "own": fight with your own items. Built in, used by /duel <player> own; a saved kit called "own" replaces it. */
    public static final String OWN = "own";
    private final Kit own = ownKit();

    private static Kit ownKit() {
        Kit k = new Kit(OWN);
        k.displayName("Own items");
        k.rules().add(Rule.OWN_INVENTORY);
        k.rules().add(Rule.NO_ITEM_DROPS);
        k.rules().add(Rule.NO_FRIENDLY_FIRE);
        return k;
    }

    public Kit create(String id) {
        String key = id.toLowerCase(Locale.ROOT);
        if (kits.containsKey(key)) {
            throw new IllegalArgumentException("kit '" + id + "' already exists");
        }
        Kit k = new Kit(key);
        k.rules().add(Rule.NO_FRIENDLY_FIRE);
        unreadable.remove(key);
        kits.put(key, k);
        return k;
    }

    public boolean delete(String id) {
        return kits.remove(id.toLowerCase(Locale.ROOT)) != null;
    }

    public void load() {
        kits.clear();
        unreadable.clear();
        if (!file.exists()) {
            return;
        }
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file);
        ConfigurationSection root = yaml.getConfigurationSection("kits");
        if (root == null) {
            return;
        }
        boolean migrate = yaml.getInt("rules-version", 1) < RULES_VERSION;
        int migrated = 0;
        for (String id : root.getKeys(false)) {
            Object raw = root.get(id);
            try {
                if (!(raw instanceof ConfigurationSection s)) {
                    throw new IllegalArgumentException("not a section");
                }
                if (migrate) {
                    addOldBehaviour(s);
                    migrated++;
                }
                Kit k = read(id, s);
                kits.put(k.id(), k);
            } catch (Exception ex) {
                unreadable.put(id, raw);
                log.severe("Kit " + id + " could not be loaded and is skipped (it stays in kits.yml): " + ex);
            }
        }
        if (migrated > 0) {
            log.info("Added no_friendly_fire (and build_height_limit on building kits) to " + migrated
                    + " kits to keep their old behaviour; kits.yml is rewritten on the next kit change.");
        }
    }

    /**
     * Done on the entry before it is read, so a kit whose items can't be read is still saved with these rules and
     * has them when it loads again; the file's rules-version says nothing about a single kit.
     */
    private static void addOldBehaviour(ConfigurationSection s) {
        List<String> rules = new ArrayList<>(s.getStringList("rules"));
        // The rules that let a kit place blocks in 1.0.0, which always applied the build height.
        boolean built = rules.stream().anyMatch(r -> r.equalsIgnoreCase("build") || r.equalsIgnoreCase("spleef")
                || r.equalsIgnoreCase("break_any"));
        rules.add("no_friendly_fire");
        if (built) {
            rules.add("build_height_limit");
        }
        s.set("rules", rules);
    }

    private Kit read(String id, ConfigurationSection s) {
        Kit k = new Kit(id.toLowerCase(Locale.ROOT));
        k.displayName(s.getString("name", id));
        String icon = s.getString("icon");
        if (icon != null && !icon.isBlank()) {
            k.icon(ItemCodec.decodeOne(icon));
        }
        k.contents(ItemCodec.decode(s.getString("contents", ""), Kit.SIZE));
        for (String e : s.getStringList("effects")) {
            PotionEffect pe = parseEffect(e);
            if (pe == null) {
                log.warning("Kit " + id + ": unknown effect '" + e + "', skipped");
            } else {
                k.effects().add(pe);
            }
        }
        for (String r : s.getStringList("rules")) {
            try {
                k.rules().add(Rule.valueOf(r.toUpperCase(Locale.ROOT)));
            } catch (IllegalArgumentException ex) {
                log.warning("Kit " + id + ": unknown rule '" + r + "', skipped");
            }
        }
        KitSettings st = new KitSettings();
        ConfigurationSection ss = s.getConfigurationSection("settings");
        if (ss != null) {
            st.roundsToWin = Math.max(1, ss.getInt("rounds-to-win", st.roundsToWin));
            st.timeLimitSeconds = Math.max(0, ss.getInt("time-limit-seconds", st.timeLimitSeconds));
            st.boxingHits = Math.max(1, ss.getInt("boxing-hits", st.boxingHits));
            st.pearlCooldownSeconds = Math.max(0, ss.getInt("pearl-cooldown-seconds", st.pearlCooldownSeconds));
            st.buildHeight = Math.max(1, ss.getInt("build-height", st.buildHeight));
            st.maxHealth = Math.max(1, ss.getDouble("max-health", st.maxHealth));
            st.countdownSeconds = Math.max(0, ss.getInt("countdown-seconds", st.countdownSeconds));
        }
        k.settings(st);
        k.ranked(s.getBoolean("ranked", false));
        k.enabled(s.getBoolean("enabled", true));
        return k;
    }

    public synchronized void save() {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("rules-version", RULES_VERSION);
        unreadable.forEach((id, s) -> yaml.set("kits." + id, s));
        for (Kit k : kits.values()) {
            String p = "kits." + k.id() + ".";
            yaml.set(p + "name", k.displayName());
            yaml.set(p + "icon", ItemCodec.encodeOne(k.icon()));
            yaml.set(p + "contents", ItemCodec.encode(k.contents()));
            List<String> effects = new ArrayList<>();
            for (PotionEffect e : k.effects()) {
                effects.add(e.getType().getKey().getKey() + ":" + e.getAmplifier() + ":" + e.getDuration());
            }
            yaml.set(p + "effects", effects);
            List<String> rules = new ArrayList<>();
            for (Rule r : k.rules()) {
                rules.add(r.name().toLowerCase(Locale.ROOT));
            }
            yaml.set(p + "rules", rules);
            KitSettings st = k.settings();
            yaml.set(p + "settings.rounds-to-win", st.roundsToWin);
            yaml.set(p + "settings.time-limit-seconds", st.timeLimitSeconds);
            yaml.set(p + "settings.boxing-hits", st.boxingHits);
            yaml.set(p + "settings.pearl-cooldown-seconds", st.pearlCooldownSeconds);
            yaml.set(p + "settings.build-height", st.buildHeight);
            yaml.set(p + "settings.max-health", st.maxHealth);
            yaml.set(p + "settings.countdown-seconds", st.countdownSeconds);
            yaml.set(p + "ranked", k.ranked());
            yaml.set(p + "enabled", k.enabled());
        }
        try {
            yaml.save(file);
        } catch (IOException e) {
            throw new IllegalStateException("could not save " + file, e);
        }
    }

    /**
     * The player's saved layout if it still holds exactly the kit's items (same items, same amounts, any order);
     * otherwise the kit as saved. So an old layout can never give items the kit no longer has.
     */
    public ItemStack[] layoutFor(dev.pandascript.pandaduels.player.Profile profile, Kit kit) {
        ItemStack[] base = kit.contents();
        if (profile == null) {
            return base;
        }
        ItemStack[] layout = profile.layouts().get(kit.id());
        if (layout == null || !sameItems(base, layout)) {
            return base;
        }
        ItemStack[] out = new ItemStack[Kit.SIZE];
        for (int i = 0; i < Kit.SIZE && i < layout.length; i++) {
            out[i] = layout[i] == null ? null : layout[i].clone();
        }
        return out;
    }

    /** True when both hold the same items in the same total amounts, ignoring slots. */
    public static boolean sameItems(ItemStack[] a, ItemStack[] b) {
        java.util.List<ItemStack> left = new java.util.ArrayList<>();
        for (ItemStack it : a) {
            if (it != null && !it.getType().isAir()) {
                left.add(it.clone());
            }
        }
        for (ItemStack it : b) {
            if (it == null || it.getType().isAir()) {
                continue;
            }
            int need = it.getAmount();
            for (ItemStack l : left) {
                if (need == 0) {
                    break;
                }
                if (l.getAmount() > 0 && l.isSimilar(it)) {
                    int take = Math.min(need, l.getAmount());
                    l.setAmount(l.getAmount() - take);
                    need -= take;
                }
            }
            if (need > 0) {
                return false;
            }
        }
        for (ItemStack l : left) {
            if (l.getAmount() > 0) {
                return false;
            }
        }
        return true;
    }

    /** "speed:1:600" = Speed II for 30 s. Duration -1 = for the whole match. */
    static PotionEffect parseEffect(String text) {
        String[] p = text.split(":");
        PotionEffectType type = Registry.EFFECT.get(NamespacedKey.minecraft(p[0].toLowerCase(Locale.ROOT)));
        if (type == null) {
            return null;
        }
        int amp = p.length > 1 ? Integer.parseInt(p[1]) : 0;
        int dur = p.length > 2 ? Integer.parseInt(p[2]) : -1;
        return new PotionEffect(type, dur < 0 ? PotionEffect.INFINITE_DURATION : dur, amp);
    }
}
