package io.github.brucespruce.pal;

import java.io.File;
import java.io.IOException;
import java.util.Base64;
import java.util.Locale;
import org.bukkit.Location;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

/** What survives a server restart: plugins/Pal/pal.yml. Bots replaced by another one wait in plugins/Pal/bots. */
final class Memory {
    private static final String[] BODY = {"items", "health", "hunger", "saturation", "experience"};

    private final File file;
    private final boolean fresh;
    private YamlConfiguration data;

    Memory(File folder) {
        file = new File(folder, "pal.yml");
        fresh = !file.exists();
        data = YamlConfiguration.loadConfiguration(file);
    }

    /** Whether pal.yml was missing when the plugin started; a broken file reads as empty, but is not a fresh installation. */
    boolean fresh() {
        return fresh;
    }

    /** Name of the bot that was on the server, or null. */
    String active() {
        return data.getBoolean("active") ? data.getString("name") : null;
    }

    /** Name of the saved bot, on the server or not; null when nothing was saved yet. */
    String name() {
        return data.getString("name");
    }

    /**
     * Call before spawning: puts another bot aside in its own file and takes out what is known about this one.
     * Returns the name as it was saved; upper and lower case do not make another bot.
     */
    String select(String name) throws IOException {
        String current = name();
        if (current == null) return name;
        if (current.equalsIgnoreCase(name)) return current;
        data.save(aside(current));
        boolean idle = idle();
        data = YamlConfiguration.loadConfiguration(aside(name));
        data.set("idle", idle);
        return data.getString("name", name);
    }

    private File aside(String name) {
        return new File(file.getParentFile(), "bots/" + name.toLowerCase(Locale.ROOT) + ".yml");
    }

    Location location() {
        return data.getLocation("location");
    }

    Pal.Order order() {
        try {
            return Pal.Order.valueOf(data.getString("order", "AUTO"));
        } catch (IllegalArgumentException e) {
            return Pal.Order.AUTO;
        }
    }

    /** The mine stays known after a death too, then the bot is not in it any more. */
    void restoreMine(Pal pal) {
        if (!pal.player().getName().equals(data.getString("name"))) return;
        pal.mine.load(data.getConfigurationSection("mine"));
        Location at = pal.player().getLocation();
        pal.mine.below &= data.contains("items")
            && pal.mine.cells.contains(new Navigation.Pos(at.getBlockX(), (int) Math.floor(at.getY() + 0.2), at.getBlockZ()));
    }

    boolean idle() {
        return data.getBoolean("idle", true);
    }

    /** Gives back items, health and hunger if they belong to this bot. */
    void restore(Pal pal) {
        Player p = pal.player();
        if (!p.getName().equals(data.getString("name")) || !data.contains("items")) return;
        p.getInventory().setContents(ItemStack.deserializeItemsFromBytes(Base64.getDecoder().decode(data.getString("items", ""))));
        p.setHealth(Math.clamp(data.getDouble("health", 20), 1, 20));
        p.setFoodLevel(data.getInt("hunger", 20));
        p.setSaturation((float) data.getDouble("saturation", 5));
        p.giveExp(data.getInt("experience"));
        pal.station(data.getLocation("station"));
    }

    void save(Pal pal, boolean active) throws IOException {
        Player p = pal.player();
        data.set("active", active);
        data.set("name", p.getName());
        data.set("order", pal.order().name());
        data.set("idle", pal.idle());
        pal.mine.save(data.createSection("mine"));
        data.set("station", pal.station());
        if (p.isDead()) {
            // the items lie where it died
            data.set("location", p.getServer().getWorlds().getFirst().getSpawnLocation());
            for (String key : BODY) data.set(key, null);
        } else {
            data.set("location", p.getLocation());
            data.set("items", Base64.getEncoder().encodeToString(ItemStack.serializeItemsAsBytes(p.getInventory().getContents())));
            data.set("health", p.getHealth());
            data.set("hunger", p.getFoodLevel());
            data.set("saturation", (double) p.getSaturation());
            data.set("experience", p.getTotalExperience());
        }
        data.save(file);
    }
}
