package dev.pandascript.pandaduels.kit;

/** Toggles a kit can switch on. Numeric settings (rounds, hit goal, ...) live in {@link KitSettings}. */
public enum Rule {
    NO_HUNGER("Hunger never drops"),
    NO_NATURAL_REGEN("No natural health regeneration (UHC)"),
    NO_FALL_DAMAGE("No fall damage"),
    NO_DAMAGE("Hits do no damage (training)"),
    SUMO("Out when touching water or falling off"),
    BOXING("First to the hit goal wins, no damage"),
    BUILD("Players may place blocks"),
    BREAK_PLACED_ONLY("Only blocks placed in this match can be broken"),
    BREAK_ANY("Any block in the arena can be broken"),
    NO_ENDER_PEARLS("Ender pearls are disabled"),
    PEARL_COOLDOWN("Ender pearls have a cooldown"),
    NO_END_CRYSTALS("End crystals are disabled"),
    NO_ITEM_DROPS("Items can't be dropped"),
    COMBO("No hit delay"),
    SPLEEF("Only snow and sand break, falling is out"),
    TNT_RUN("Blocks vanish under players, falling is out"),
    GOLDEN_HEADS("Golden heads heal more"),
    NO_POTIONS("Potions can't be used"),
    NO_BOWS("Bows and crossbows can't be used"),
    HEALTH_SCALE("Players have custom max health"),
    VOID_OUT("Falling below the arena floor is out"),
    BUILD_HEIGHT_LIMIT("Blocks can't be placed above the build limit"),
    NO_FRIENDLY_FIRE("Teammates can't hurt each other"),
    INSTANT_RESPAWN_ROUNDS("Next round starts without a countdown"),
    OWN_INVENTORY("Fight with your own items instead of a kit");

    private final String description;

    Rule(String description) {
        this.description = description;
    }

    public String description() {
        return description;
    }
}
