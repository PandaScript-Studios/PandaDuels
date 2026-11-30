package dev.pandascript.pandaduels.util;

import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.LivingEntity;

/** Lookups whose names changed between 1.20.6 and 26.x, done through the registry so one jar runs on both. */
public final class Compat {

    private static final Attribute MAX_HEALTH = attribute("max_health", "generic.max_health");

    private Compat() {
    }

    public static AttributeInstance maxHealth(LivingEntity e) {
        return MAX_HEALTH == null ? null : e.getAttribute(MAX_HEALTH);
    }

    private static Attribute attribute(String... keys) {
        for (String k : keys) {
            Attribute a = Registry.ATTRIBUTE.get(NamespacedKey.minecraft(k));
            if (a != null) {
                return a;
            }
        }
        return null;
    }
}
