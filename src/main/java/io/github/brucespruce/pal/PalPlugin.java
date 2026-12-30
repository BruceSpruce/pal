package io.github.brucespruce.pal;

import io.papermc.paper.command.brigadier.BasicCommand;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import java.io.IOException;
import java.util.Collection;
import java.util.List;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

public final class PalPlugin extends JavaPlugin implements BasicCommand {
    private static final List<String> COMMANDS = List.of("spawn", "follow", "stay", "auto", "idle", "status", "remove");
    private static final String DEFAULT_NAME = "Jeff";
    private static final int RESPAWN_DELAY = 200;
    private static final int SAVE_INTERVAL = 20 * 60 * 2;

    private Memory memory;
    private Pal pal;
    private int deadFor;

    @Override
    public void onEnable() {
        memory = new Memory(getDataFolder());
        registerCommand("pal", "Controls your bot pal", this);
        Bukkit.getScheduler().runTaskTimer(this, this::tick, 1, 1);
        Bukkit.getScheduler().runTaskTimer(this, () -> save(true), SAVE_INTERVAL, SAVE_INTERVAL);
        Bukkit.getScheduler().runTask(this, this::comeBack);
    }

    @Override
    public void onDisable() {
        remove(true);
    }

    /** After a server restart: same place, same items, same order. On a fresh installation the default bot joins by itself. */
    private void comeBack() {
        if (memory.fresh()) {
            firstStart();
            return;
        }
        String name = memory.active();
        Location at = memory.location();
        if (name == null || pal != null) return;
        spawn(name, at != null && at.isWorldLoaded() ? at : worldSpawn());
        memory.restore(pal);
        pal.order(memory.order());
        getLogger().info("Back after restart: " + pal.status());
    }

    private void firstStart() {
        if (pal != null) return;
        if (Bukkit.getPlayerExact(DEFAULT_NAME) != null) {
            getLogger().warning("A player called " + DEFAULT_NAME + " is online, so the bot did not join. Use /pal spawn <name>");
            return;
        }
        spawn(DEFAULT_NAME, worldSpawn());
        save(true);
        getLogger().info("First start: " + pal.status());
    }

    private void tick() {
        if (pal == null) return;
        if (pal.body.disconnected()) {
            remove(false);
            return;
        }
        if (pal.player().isDead()) {
            if (++deadFor < RESPAWN_DELAY) return;
            // like any player: the items stay where it died, back to the world spawn
            String name = pal.player().getName();
            Pal.Order order = pal.order();
            remove(true);
            spawn(name, worldSpawn());
            pal.order(order);
            return;
        }
        pal.tick();
    }

    private static Location worldSpawn() {
        return Bukkit.getWorlds().getFirst().getSpawnLocation().toHighestLocation().add(0.5, 1, 0.5);
    }

    private void spawn(String name, Location at) {
        deadFor = 0;
        pal = new Pal(BotPlayer.create(name, at), Planner.RULES);
        pal.idle(memory.idle());
        memory.restoreMine(pal);
    }

    private void save(boolean active) {
        if (pal == null) return;
        try {
            memory.save(pal, active);
        } catch (IOException e) {
            getLogger().warning("Could not save the bot: " + e.getMessage());
        }
    }

    /** active: whether the bot should come back after a restart. */
    private void remove(boolean active) {
        if (pal == null) return;
        save(active);
        BotPlayer body = pal.body;
        pal = null;
        body.leave();
    }

    @Override
    public String permission() {
        return "pal.admin";
    }

    @Override
    public Collection<String> suggest(CommandSourceStack source, String[] args) {
        String typed = args.length == 0 ? "" : args[0].toLowerCase();
        if (args.length == 2 && args[0].equalsIgnoreCase("idle")) return List.of("on", "off");
        return args.length > 1 ? List.of() : COMMANDS.stream().filter(c -> c.startsWith(typed)).toList();
    }

    @Override
    public void execute(CommandSourceStack source, String[] args) {
        CommandSender sender = source.getSender();
        String command = args.length == 0 ? "" : args[0].toLowerCase();
        if (!COMMANDS.contains(command)) {
            sender.sendPlainMessage("Usage: /pal <" + String.join("|", COMMANDS) + ">, optional name after spawn");
            return;
        }
        if (command.equals("spawn")) {
            String name = args.length > 1 ? args[1] : memory.name() != null ? memory.name() : DEFAULT_NAME;
            if (pal != null) sender.sendPlainMessage(pal.player().getName() + " is already here.");
            else if (!name.matches("[A-Za-z0-9_]{3,16}")) sender.sendPlainMessage("Name: 3-16 characters, letters, digits and _.");
            else if (Bukkit.getPlayerExact(name) != null) sender.sendPlainMessage("That player is already online.");
            else {
                try {
                    name = memory.select(name);
                } catch (IOException e) {
                    getLogger().warning("Could not put the saved bot aside: " + e.getMessage());
                    sender.sendPlainMessage("Could not save " + memory.name() + ", so nobody was spawned. See the server log.");
                    return;
                }
                spawn(name, sender instanceof Player ? source.getLocation() : worldSpawn());
                memory.restore(pal);
                save(true);
                sender.sendPlainMessage(pal.status());
            }
            return;
        }
        if (pal == null) {
            sender.sendPlainMessage("No pal yet. Use /pal spawn");
            return;
        }
        switch (command) {
            case "follow" -> pal.order(Pal.Order.FOLLOW);
            case "stay" -> pal.order(Pal.Order.STAY);
            case "auto" -> pal.order(Pal.Order.AUTO);
            case "idle" -> {
                if (args.length > 1 && List.of("on", "off").contains(args[1].toLowerCase())) {
                    pal.idle(args[1].equalsIgnoreCase("on"));
                    save(true);
                }
                sender.sendPlainMessage("Idle when nobody is online: " + (pal.idle() ? "on" : "off") + ". Use /pal idle <on|off>");
                return;
            }
            case "remove" -> {
                String name = pal.player().getName();
                remove(false);
                sender.sendPlainMessage(name + " left and keeps the items for the next spawn.");
                return;
            }
            default -> { }
        }
        sender.sendPlainMessage(pal.status());
    }
}
