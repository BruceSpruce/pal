package io.github.brucespruce.pal;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Predicate;
import net.kyori.adventure.text.Component;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.bukkit.Bukkit;
import org.bukkit.FluidCollisionMode;
import org.bukkit.GameMode;
import org.bukkit.HeightMap;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Statistic;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.Furnace;
import org.bukkit.block.data.type.Leaves;
import org.bukkit.craftbukkit.entity.CraftPlayer;
import org.bukkit.entity.Animals;
import org.bukkit.entity.CaveSpider;
import org.bukkit.entity.Chicken;
import org.bukkit.entity.Cow;
import org.bukkit.entity.Creeper;
import org.bukkit.entity.Enderman;
import org.bukkit.entity.Enemy;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Item;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Pig;
import org.bukkit.entity.PigZombie;
import org.bukkit.entity.Player;
import org.bukkit.entity.Rabbit;
import org.bukkit.entity.Sheep;
import org.bukkit.entity.Spider;
import org.bukkit.entity.Tameable;
import org.bukkit.generator.structure.GeneratedStructure;
import org.bukkit.generator.structure.Structure;
import org.bukkit.generator.structure.StructurePiece;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.FurnaceInventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;
import io.github.brucespruce.pal.Navigation.Pos;
import io.github.brucespruce.pal.Planner.Goal;

/** Behaviour of one bot; tick() runs once per server tick on the main thread. */
final class Pal {
    enum Order { AUTO, FOLLOW, STAY }

    private enum Dig { RUNNING, DONE, FAILED }

    private static final int WOOD_RANGE = 16;
    private static final double REACH = 4.3;
    private static final BlockFace[] SIDES = {BlockFace.NORTH, BlockFace.EAST, BlockFace.SOUTH, BlockFace.WEST};
    private static final Set<Material> SOIL = Set.of(Material.DIRT, Material.GRASS_BLOCK, Material.COARSE_DIRT,
        Material.PODZOL, Material.MYCELIUM);
    private static final Set<Material> FILLER = Set.of(Material.DIRT, Material.COARSE_DIRT, Material.COBBLESTONE,
        Material.COBBLED_DEEPSLATE, Material.ANDESITE, Material.DIORITE, Material.GRANITE, Material.TUFF);
    private static final Set<Material> ROCK = Set.of(Material.STONE, Material.DEEPSLATE);
    private static final Set<Material> COAL_ORE = Set.of(Material.COAL_ORE, Material.DEEPSLATE_COAL_ORE);
    private static final Set<Material> ORES = Set.of(Material.COAL_ORE, Material.DEEPSLATE_COAL_ORE, Material.IRON_ORE, Material.DEEPSLATE_IRON_ORE);
    private static final Set<Material> RAW_IRON = Set.of(Material.RAW_IRON);
    private static final Set<Material> IRON = Set.of(Material.IRON_INGOT);
    /** What a new staircase may go through. */
    private static final Set<Material> GROUND = Set.of(Material.DIRT, Material.GRASS_BLOCK, Material.COARSE_DIRT,
        Material.PODZOL, Material.MYCELIUM, Material.STONE, Material.DEEPSLATE, Material.ANDESITE, Material.DIORITE,
        Material.GRANITE, Material.TUFF, Material.SANDSTONE, Material.COAL_ORE, Material.DEEPSLATE_COAL_ORE);
    private static final Set<Material> SANDY = Set.of(Material.SAND, Material.RED_SAND, Material.SANDSTONE, Material.RED_SANDSTONE, Material.CLAY);
    private static final Set<Material> COBBLE = Set.of(Material.COBBLESTONE, Material.COBBLED_DEEPSLATE);
    private static final Set<Material> COAL = Set.of(Material.COAL, Material.CHARCOAL);
    private static final Set<Material> RAW = Set.of(Material.BEEF, Material.PORKCHOP, Material.MUTTON, Material.CHICKEN,
        Material.RABBIT, Material.COD, Material.SALMON, Material.POTATO);
    private static final EquipmentSlot[] ARMOUR = {EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.HEAD, EquipmentSlot.FEET};
    /** More cobblestone than this is thrown away. */
    private static final int STONE_LIMIT = 128;
    private static final int ARROW_STOCK = 16;
    private static final int STONE_STOCK = 32, LOWEST_Y = 8;
    private static final Set<Material> BAD_FOOD = Set.of(Material.ROTTEN_FLESH, Material.SPIDER_EYE,
        Material.POISONOUS_POTATO, Material.PUFFERFISH, Material.CHORUS_FRUIT, Material.SUSPICIOUS_STEW);
    /** Mark on a player who has been greeted; it stays there after a restart or the bot's death. */
    private static final NamespacedKey GREETED = new NamespacedKey("pal", "greeted");

    final BotPlayer body;
    private final Planner planner;
    private final Map<Pos, Integer> skipped = new HashMap<>();
    private Order order = Order.AUTO;
    private Goal goal = Goal.REST;
    private String doing = "looking around";
    private Deque<Pos> path = new ArrayDeque<>();
    private int tick, goalEnd, nextPath, stuck, fleeUntil, noFleeUntil, lastChat = -10000;
    private Location lastSpot;
    private Block digging;
    private float digProgress;
    private LivingEntity prey;
    /** Enemy the bow is drawn at. */
    private LivingEntity aim;
    private Pos burrow;
    /** Finished shelter: it stays there until morning, even when somebody opens it. */
    private Pos den;
    private boolean leaving;
    /** Hide and do nothing while no human is online. */
    private boolean idle = true;
    private int noShelter;
    /** Own crafting table or furnace standing in the world, picked up after use. */
    private Block station;
    /** Own station that had to stay in the spawn protection; it does not belong to somebody else. */
    private Block left;
    private boolean packing;
    private int noCraftUntil, noMineUntil;
    /** Bottom of the current staircase and its direction. */
    private Pos shaft;
    private int shaftSide;
    /** Block it is walking to in order to mine it. */
    private Block target;
    /** Where it digs at night. */
    final Mine mine = new Mine();
    private int noNightUntil, homeTries;
    /** Failed attempts to walk anywhere; after a few it digs its way up. */
    private int trapped;
    /** A higher place right next to it, climbed by putting blocks under the feet. */
    private Pos ledge;
    private int ledgeEnd, noLedgeUntil;
    /** Blocks that did not appear, in a row, and when the last one was counted. */
    private int refused, lastRefused;
    /** Where blocks were refused; no shelter is dug around it until the given tick. */
    private Pos noBlocksAt;
    private int noBlocksUntil;
    /** Leaving such a place by digging only; nothing else is done until it is out. */
    private boolean digOut;
    /** Look for a path out before digging on. */
    private boolean look;
    /** End of the path that leads out. */
    private Pos exit;
    private int nextDigOut;
    /** Walks to another place to dig from, in one attempt. */
    private int detours;
    /** No new search for a shelter until this tick, also after a reset. */
    private int noSearchUntil;
    /** What it says while it walks to a place where it may place blocks, null otherwise. */
    private String away;
    private int noLeaveUntil;
    /** Somebody's blocks are the reason why it cannot dig here. */
    private boolean guarded;
    /** Parts of old mineshafts by chunk. */
    private final Map<Long, List<BoundingBox>> mineshafts = new HashMap<>();
    /** Blocks that close the shelter in the mine. */
    private final List<Block> seal = new ArrayList<>();
    /** New player it is walking to in order to greet them. */
    private Player newcomer;
    private int newcomerEnd;
    /** Players it could not get to, left alone until the given tick. */
    private final Map<UUID, Integer> notNow = new HashMap<>();

    Pal(BotPlayer body, Planner planner) {
        this.body = body;
        this.planner = planner;
        // people can still skip the night by sleeping
        player().setSleepingIgnored(true);
        player().setGameMode(GameMode.SURVIVAL);
    }

    Player player() {
        return body.getBukkitEntity();
    }

    Order order() {
        return order;
    }

    void order(Order o) {
        order = o;
        trapped = 0;
        nextDigOut = 0;
        noLeaveUntil = 0;
        reset();
        goalEnd = 0;
    }

    boolean idle() {
        return idle;
    }

    void idle(boolean on) {
        idle = on;
    }

    private boolean alone() {
        return idle && Bukkit.getOnlinePlayers().stream().noneMatch(Pal::isHuman);
    }

    /** Bots, ours and from other plugins, use their own subclass. */
    private static boolean isHuman(Player p) {
        return ((CraftPlayer) p).getHandle().getClass() == ServerPlayer.class;
    }

    String status() {
        Location l = player().getLocation();
        return "%s: %s [%s], HP %.0f, hunger %d, wood %d, stone %d, coal %d, iron %d, meals %d (%d raw), %s, at %d %d %d".formatted(
            player().getName(), doing, order, player().getHealth(), player().getFoodLevel(), wood(), stone(), count(COAL), count(IRON) + count(RAW_IRON),
            meals(), count(RAW), tools(), l.getBlockX(), l.getBlockY(), l.getBlockZ());
    }

    private String tools() {
        List<String> names = new ArrayList<>();
        for (ItemStack i : player().getInventory().getStorageContents()) {
            if (i != null && (isTool(i.getType()) || i.getType() == Material.FURNACE)) names.add(i.getType().getKey().getKey());
        }
        if (hasBow()) names.add("bow with " + count(Set.of(Material.ARROW)) + " arrows");
        int worn = 0;
        for (EquipmentSlot slot : ARMOUR) if (!bare(slot)) worn++;
        if (worn > 0) names.add("armour " + worn + "/4");
        return names.isEmpty() ? "no tools" : String.join(", ", names);
    }

    Location station() {
        return station == null ? null : station.getLocation();
    }

    void station(Location at) {
        if (at != null && at.isWorldLoaded()) station = at.getBlock();
    }

    void tick() {
        tick++;
        if (player().isDead()) return;
        if (reflex()) return;
        if (eat()) return;
        if (order == Order.STAY) {
            doing = "staying";
            stop();
            return;
        }
        if (station != null && !mayUse(station)) {
            left = station;
            station = null;
        }
        // before the pit: after the first step up it does not stand in one any more
        if (digOut()) return;
        boolean alone = alone();
        boolean hide = alone || order == Order.AUTO && !player().getWorld().isDayTime();
        if (mine.below && !hide && station == null && !(order == Order.FOLLOW && guest(8) != null)) {
            goHome();
            return;
        }
        // stuck in a hole: climb out, unless it is the current shelter
        if (leaving || inPit()) {
            boolean closed = !feet().getRelative(0, 2, 0).isPassable();
            // in the spawn protection no hole can be closed; one that is closed already does until morning
            if (!mayBuild(here()) && (leaving || !hide || !mine.below && !closed)) {
                startDigOut();
                return;
            }
            if (hide && !leaving) burrow();
            else climbOut();
            return;
        }
        if (order == Order.FOLLOW && !alone) {
            if (trapped >= 3) escape(); else goToPlayer(3);
            return;
        }
        // wandering may go on in the dark: that is how it looks for a place to dig in
        boolean workshop = mine.below && (goal == Goal.CRAFT || goal == Goal.COOK);
        boolean change = hide ? goal != Goal.SHELTER && goal != Goal.WANDER && !workshop : goal == Goal.SHELTER;
        if (!hide && trapped >= 3) {
            escape();
            return;
        }
        // not hiding here means AUTO by day
        if (!hide && welcome()) return;
        if (tick >= goalEnd || change) nextGoal(hide);
        switch (goal) {
            case WOOD -> chop();
            case HUNT -> hunt();
            case VISIT -> { if (goToPlayer(3)) finish(); }
            case WANDER -> { doing = away != null ? away : "wandering"; if (walk()) finish(); }
            case REST -> { doing = guarded ? "resting, can't dig here: somebody's blocks nearby" : "resting"; stop(); }
            case SHELTER -> burrow();
            case CRAFT -> craft();
            case COOK -> cook();
            case MINE -> mine();
        }
    }

    // --- reflexes: always on, before the current goal

    private boolean reflex() {
        if (aim != null && shoot()) return true;
        if (tick < fleeUntil) {
            doing = "fleeing";
            if (walk()) fleeUntil = 0;
            return true;
        }
        if (inPit() && !feet().getRelative(0, 2, 0).isPassable()) return false;
        LivingEntity enemy = null;
        boolean archer = hasBow() && count(Set.of(Material.ARROW)) > 0;
        double min = archer ? 18 : 10;
        for (Entity e : player().getNearbyEntities(min, 6, min)) {
            double d = e.getLocation().distance(player().getLocation());
            // far away only those that are after it
            if (d < min && e instanceof Enemy m && hostile(m) && (d < 10 || player().equals(((Mob) m).getTarget()))
                && player().hasLineOfSight(m)) {
                enemy = m;
                min = d;
            }
        }
        if (enemy == null) return false;
        boolean danger = enemy instanceof Creeper ? min < 7 : player().getHealth() <= 8;
        if (danger && tick >= noFleeUntil && flee(enemy.getLocation())) return true;
        if (min > 4 && archer && clearShot(enemy)) {
            aim = enemy;
            hold(findSlot(i -> i.getType() == Material.BOW));
            player().clearActiveItem();
            stop();
            player().startUsingItem(EquipmentSlot.HAND);
            return true;
        }
        if (min > 3) return false;
        doing = "fighting";
        player().clearActiveItem();
        stop();
        hit(enemy);
        return true;
    }

    /** One tick of aiming, released when fully drawn; false when there is nothing to shoot at any more. */
    private boolean shoot() {
        Location to = aim.getLocation().add(0, aim.getHeight() * 0.6, 0);
        double d = aim.isValid() && !aim.isDead() ? to.distance(eyes()) : 0;
        if (d < (aim instanceof Creeper ? 7 : 3) || d > 24 || !player().hasActiveItem() || !player().hasLineOfSight(aim)) {
            player().clearActiveItem();
            aim = null;
            return false;
        }
        doing = "shooting";
        stop();
        // three blocks per tick, slowly falling
        double time = d / 2.9;
        lookAt(to.add(aim.getVelocity().setY(0).multiply(time)).add(0, 0.025 * time * time, 0));
        if (player().getActiveItemUsedTime() < 22) return true;
        if (clearShot(aim)) body.releaseUsingItem();
        else player().clearActiveItem();
        aim = null;
        return true;
    }

    /** No player, pet or named animal in the line of fire. */
    private boolean clearShot(LivingEntity at) {
        Vector v = at.getLocation().toVector().subtract(player().getLocation().toVector());
        return v.lengthSquared() > 0.01 && player().getWorld().rayTraceEntities(eyes(), v, v.length() + 6, 1.2,
            e -> e != player() && e != at && (e instanceof Player || e instanceof Tameable || e.customName() != null)) == null;
    }

    /** Endermen and zombified piglins are left alone unless they attack first. */
    private boolean hostile(Enemy e) {
        return !(e instanceof Enderman || e instanceof PigZombie) || player().equals(((Mob) e).getTarget());
    }

    private void hit(LivingEntity e) {
        int sword = findSlot(i -> Tag.ITEMS_SWORDS.isTagged(i.getType()));
        if (sword >= 0) hold(sword);
        lookAt(e.getEyeLocation());
        if (player().getAttackCooldown() < 1f) return;
        player().attack(e);
        player().swingMainHand();
    }

    private boolean flee(Location from) {
        Vector v = player().getLocation().toVector().subtract(from.toVector()).setY(0);
        if (v.lengthSquared() < 0.01) v = new Vector(1, 0, 0);
        double angle = Math.atan2(v.getZ(), v.getX());
        player().clearActiveItem();
        reset();
        // straight away first, then more and more sideways, then closer
        for (double distance : new double[] {14, 8}) {
            for (double turn : new double[] {0, 0.7, -0.7, 1.4, -1.4, 2, -2}) {
                if (!pathTowards(angle + turn, distance, p -> true)) continue;
                fleeUntil = tick + 100;
                say("Run!");
                return true;
            }
        }
        // cornered: fight for a second instead of searching every tick
        noFleeUntil = tick + 20;
        return false;
    }

    private boolean eat() {
        if (player().hasActiveItem()) {
            doing = "eating";
            stop();
            return true;
        }
        int hunger = player().getFoodLevel();
        if (hunger > 17 && (hunger == 20 || player().getHealth() > 14)) return false;
        int slot = findSlot(i -> isMeal(i) && !RAW.contains(i.getType()));
        // raw meat only when starving or without a furnace
        if (slot < 0 && (hunger <= 8 || !hasFurnace())) slot = findSlot(Pal::isMeal);
        if (slot < 0) return false;
        hold(slot);
        stop();
        player().startUsingItem(EquipmentSlot.HAND);
        return player().hasActiveItem();
    }

    // --- goals

    private void nextGoal(boolean hide) {
        skipped.values().removeIf(t -> t < tick);
        Player p = nearestHuman();
        double d = p == null ? -1 : p.getLocation().distance(player().getLocation());
        reset();
        if (!hide) den = null;
        wear();
        tidy();
        boolean pickaxe = findSlot(Pal::isPickaxe) >= 0;
        goal = planner.next(new Planner.State(wood(), stone(), meals(), count(RAW) + count(RAW_IRON), player().getHealth(),
            player().getFoodLevel(), d, !hide, pickaxe && tick >= noMineUntil, canCraft(), canCook(),
            needsLeather() || needsString() || needsFeathers(), pickaxe && needsFlint()));
        // underground the workshop is open at night too
        if (hide && mine.below && !alone() && mayBuild(mine.den)) {
            if (canCraft()) goal = Goal.CRAFT;
            else if (canCook() && worthCooking()) goal = Goal.COOK;
            if (station != null) goal = station.getType() == Material.FURNACE ? Goal.COOK : Goal.CRAFT;
        }
        // first finish what was left standing in the world
        if (station != null && goal != Goal.SHELTER) goal = station.getType() == Material.FURNACE ? Goal.COOK : Goal.CRAFT;
        goalEnd = tick + switch (goal) {
            case WOOD, SHELTER -> 1200;
            case HUNT -> 800;
            case MINE, COOK -> 2400;
            case CRAFT -> 600;
            case VISIT, WANDER -> 400;
            case REST -> 100;
        };
        if (goal == Goal.WANDER) startWander();
    }

    private boolean canCraft() {
        return tick >= noCraftUntil && nextTool() != null && enoughWood();
    }

    private boolean canCook() {
        return tick >= noCraftUntil && findSlot(Pal::isPickaxe) >= 0 && hasFurnace() && count(RAW) + count(RAW_IRON) > 0 && findFuel() >= 0;
    }

    private boolean worthCooking() {
        return count(RAW) + count(RAW_IRON) >= 3;
    }

    private void startWander() {
        // nothing to do in the spawn protection
        if (!mayBuild(here()) && leaveArea()) return;
        goal = Goal.WANDER;
        if (wayOut(4)) {
            goalEnd = tick + 400;
            trapped = 0;
            guarded = false;
            return;
        }
        trapped++;
        finish();
    }

    /** Finds a path to a random place under the open sky. */
    private boolean wayOut(int tries) {
        for (int i = 0; i < tries; i++) {
            double angle = ThreadLocalRandom.current().nextDouble(Math.PI * 2);
            // rather not to where it cannot place blocks
            for (int turn = 0; turn < 4 && blocked(ahead(angle, 14)); turn++) angle += Math.PI / 2;
            if (pathTowards(angle, 14, this::daylight)) return true;
        }
        return false;
    }

    /** Sets out for the nearest open ground where blocks can be placed, in a large area for the first leg; false when there is no way. */
    private boolean leaveArea() {
        if (tick < noLeaveUntil) return false;
        Pos from = here();
        World w = player().getWorld();
        boolean area = !mayBuild(from);
        Predicate<Pos> land = p -> daylight(p) && !w.getBlockAt(p.x(), p.y(), p.z()).isLiquid();
        Deque<Pos> found = Navigation.find(w, from, from, p -> !blocked(p) && land.test(p));
        if (found != null) path = found;
        else {
            Pos center = area ? pos(w.getSpawnLocation()) : noBlocksAt;
            double angle = Math.atan2(from.z() - center.z(), from.x() - center.x());
            boolean leg = false;
            for (double turn : new double[] {0, 0.7, -0.7, 1.4, -1.4}) {
                leg = pathTowards(angle + turn, 14, land);
                if (leg) break;
            }
            if (!leg) {
                noLeaveUntil = tick + 200;
                return false;
            }
        }
        away = area ? "leaving the spawn protection" : "leaving, can't place blocks here";
        goal = Goal.WANDER;
        goalEnd = tick + 400;
        trapped = 0;
        guarded = false;
        return true;
    }

    private void finish() {
        reset();
        goal = Goal.REST;
        goalEnd = tick + 20;
    }

    /** True when next to the player or when there is nobody to go to. */
    private boolean goToPlayer(double near) {
        Player p = nearestHuman();
        if (p == null) {
            doing = "waiting for a player";
            stop();
            return true;
        }
        doing = "going to " + p.getName();
        if (p.getLocation().distance(player().getLocation()) <= near) {
            stop();
            lookAt(p.getEyeLocation());
            if (order == Order.AUTO && !isNew(p)) say("Hi " + p.getName() + "! I've got " + wood() + " wood, " + stone() + " stone and " + meals() + " meals.");
            return true;
        }
        follow(p.getLocation(), 2);
        return false;
    }

    /** Walks up to a new player and greets them once; true while busy with it. */
    private boolean welcome() {
        if (newcomer == null) {
            // a station, or what is left of it on the ground, has to be packed first
            if (tick % 20 != 0 || station != null || packing) return false;
            Player p = nearestNewcomer();
            if (p == null) return false;
            reset();
            den = null;
            // whatever ends the approach, a new goal follows
            goal = Goal.REST;
            goalEnd = 0;
            newcomer = p;
            newcomerEnd = tick + 1200;
        }
        Player p = newcomer;
        doing = "going to greet " + p.getName();
        boolean there = canMeet(p);
        if (there && p.getLocation().distance(player().getLocation()) <= 3) {
            greet(p);
            finish();
        } else if (!there || tick >= newcomerEnd) {
            notNow.put(p.getUniqueId(), tick + 6000);
            finish();
        } else follow(p.getLocation(), 2);
        return true;
    }

    private Player nearestNewcomer() {
        notNow.values().removeIf(t -> t <= tick);
        List<Greeting.Seen<Player>> seen = new ArrayList<>();
        for (Player p : player().getWorld().getPlayers()) {
            // the line of sight is the expensive part, so it comes last
            if (!canMeet(p) || notNow.containsKey(p.getUniqueId()) || !isNew(p) || !player().hasLineOfSight(p)) continue;
            seen.add(new Greeting.Seen<>(p, played(p), greeted(p), p.getLocation().distance(player().getLocation())));
        }
        return Greeting.nearest(seen);
    }

    /** Somebody it may walk up to; whether something stands in between does not matter here. */
    private boolean canMeet(Player p) {
        return isHuman(p) && p.isConnected() && !p.isDead() && p.getGameMode() != GameMode.SPECTATOR
            && p.getWorld() == player().getWorld() && p.getLocation().distance(player().getLocation()) <= 64
            && player().canSee(p) && !p.hasPotionEffect(PotionEffectType.INVISIBILITY);
    }

    private static boolean isNew(Player p) {
        return Greeting.isNew(played(p), greeted(p));
    }

    /** Play time in ticks, despite the name of the statistic. */
    private static int played(Player p) {
        return p.getStatistic(Statistic.PLAY_ONE_MINUTE);
    }

    private static boolean greeted(Player p) {
        return p.getPersistentDataContainer().has(GREETED);
    }

    /** Only people nearby can read it; the next say() waits as usual. */
    private void greet(Player p) {
        stop();
        lookAt(p.getEyeLocation());
        lastChat = tick;
        Component text = line(Greeting.text(p.getName(), player().getName()));
        for (Player near : player().getWorld().getPlayers()) {
            if (near.getLocation().distance(player().getLocation()) <= 32) near.sendMessage(text);
        }
        p.getPersistentDataContainer().set(GREETED, PersistentDataType.BOOLEAN, true);
    }

    private void follow(Location target, double near) {
        if (tick >= nextPath) {
            nextPath = tick + 20;
            Pos t = pos(target);
            Deque<Pos> found = Navigation.find(player().getWorld(), here(), t, p -> p.distance(t) <= near);
            if (found != null) {
                path = found;
                trapped = 0;
            } else {
                nextPath = tick + 60;
                // no way to the player and none to the daylight: it sits in a hole
                if (order == Order.FOLLOW && path.isEmpty()) {
                    if (wayOut(2)) path.clear(); else trapped++;
                }
            }
        }
        walk();
    }

    private void chop() {
        if (digging != null) {
            doing = "chopping wood";
            stop();
            dig(digging);
            return;
        }
        if (!path.isEmpty()) {
            doing = "going for wood";
            walk();
            return;
        }
        if (tick < nextPath) {
            stop();
            return;
        }
        nextPath = tick + 20;
        if (collect()) return;
        Block b = nearestTrunk();
        if (b == null) {
            // no trees here, look elsewhere
            startWander();
            return;
        }
        if (eyes().distance(center(b)) <= REACH) {
            dig(b);
            return;
        }
        Pos t = pos(b.getLocation());
        Location c = center(b);
        Deque<Pos> found = Navigation.find(player().getWorld(), here(), t,
            p -> new Location(c.getWorld(), p.x() + 0.5, p.y() + 1.62, p.z() + 0.5).distance(c) <= REACH - 0.6);
        if (found == null || found.isEmpty()) skipped.put(t, tick + 1200); else path = found;
    }

    private void hunt() {
        if (prey == null || !prey.isValid() || prey.isDead()) {
            prey = null;
            if (!path.isEmpty()) {
                doing = "collecting food";
                walk();
                return;
            }
            if (tick < nextPath) {
                stop();
                return;
            }
            nextPath = tick + 20;
            if (collect()) return;
            prey = nearestPrey();
            nextPath = 0;
            if (prey != null) return;
            if (meals() >= 6) finish(); else startWander();
            return;
        }
        doing = "hunting " + prey.getType().getKey().getKey();
        if (prey.getLocation().distance(player().getLocation()) < 2.8 && player().hasLineOfSight(prey)) {
            stop();
            hit(prey);
            if (prey.isDead()) {
                path.clear();
                nextPath = tick + 25;
            }
            return;
        }
        follow(prey.getLocation(), 1.5);
    }

    /** Food while there is little of it, otherwise only what gives material for armour, a bow or arrows. */
    private LivingEntity nearestPrey() {
        boolean hungry = meals() < 6;
        List<LivingEntity> cows = new ArrayList<>(), chickens = new ArrayList<>(), others = new ArrayList<>(), spiders = new ArrayList<>();
        for (Entity e : player().getNearbyEntities(24, 8, 24)) {
            if (e instanceof Spider s && !(e instanceof CaveSpider) && s.customName() == null && s.getPassengers().isEmpty()) spiders.add(s);
            if (!(e instanceof Cow || e instanceof Pig || e instanceof Sheep || e instanceof Chicken || e instanceof Rabbit)) continue;
            Animals a = (Animals) e;
            // named and leashed animals belong to somebody
            if (!a.isAdult() || a.customName() != null || a.isLeashed() || !a.getPassengers().isEmpty()) continue;
            (a instanceof Cow ? cows : a instanceof Chicken ? chickens : others).add(a);
        }
        List<LivingEntity> wanted = new ArrayList<>();
        // a pair is always left, so the herd can grow back
        if (needsLeather() && cows.size() > 2) wanted.addAll(cows);
        if (needsFeathers() && chickens.size() > 2) wanted.addAll(chickens);
        if (needsString() && player().getHealth() >= 14 && findSlot(i -> Tag.ITEMS_SWORDS.isTagged(i.getType())) >= 0) wanted.addAll(spiders);
        if (wanted.isEmpty() && hungry) {
            wanted.addAll(cows);
            wanted.addAll(chickens);
            wanted.addAll(others);
        }
        LivingEntity best = null;
        double min = Double.MAX_VALUE;
        for (LivingEntity a : wanted) {
            double d = a.getLocation().distance(player().getLocation());
            if (d < min) {
                best = a;
                min = d;
            }
        }
        return best;
    }

    /** Heads for dropped useful things lying nearby. */
    private boolean collect() {
        for (Entity e : player().getNearbyEntities(7, 3, 7)) {
            if (!(e instanceof Item i) || !isUseful(i.getItemStack()) || i.getPickupDelay() > 100) continue;
            Pos t = pos(i.getLocation());
            if (skipped.containsKey(t)) continue;
            Deque<Pos> found = Navigation.find(player().getWorld(), here(), t, p -> p.distance(t) < 1.1);
            if (found != null && !found.isEmpty()) {
                path = found;
                return true;
            }
            skipped.put(t, tick + 600);
        }
        return false;
    }

    private Block nearestTrunk() {
        Location l = player().getLocation();
        World w = l.getWorld();
        Block best = null;
        double min = Double.MAX_VALUE;
        for (int x = -WOOD_RANGE; x <= WOOD_RANGE; x++) {
            for (int z = -WOOD_RANGE; z <= WOOD_RANGE; z++) {
                if (!w.isChunkLoaded((l.getBlockX() + x) >> 4, (l.getBlockZ() + z) >> 4)) continue;
                for (int y = -4; y <= 6; y++) {
                    double d = x * x + y * y * 2 + z * z;
                    if (d >= min) continue;
                    Block b = w.getBlockAt(l.getBlockX() + x, l.getBlockY() + y, l.getBlockZ() + z);
                    if (Tag.LOGS.isTagged(b.getType()) && !skipped.containsKey(pos(b.getLocation())) && mayUse(b) && isTree(b)) {
                        best = b;
                        min = d;
                    }
                }
            }
        }
        return best;
    }

    /** A trunk with natural leaves on top, so houses stay intact. */
    private static boolean isTree(Block b) {
        for (int i = 0; i < 20 && Tag.LOGS.isTagged(b.getType()); i++) b = b.getRelative(0, 1, 0);
        return b.getBlockData() instanceof Leaves leaves && !leaves.isPersistent();
    }

    // --- crafting: normal recipes, real ingredients, own table

    /** The next tool worth making with the stone at hand, null when nothing is missing. */
    private Material nextTool() {
        int stone = stone();
        if (findSlot(Pal::isPickaxe) < 0) return stone >= 3 ? Material.STONE_PICKAXE : Material.WOODEN_PICKAXE;
        if (stone >= 3 && findSlot(i -> isPickaxe(i) && i.getType() != Material.WOODEN_PICKAXE) < 0) return Material.STONE_PICKAXE;
        if (stone >= 8 && !hasFurnace()) return Material.FURNACE;
        if (stone >= 2 && findSlot(i -> Tag.ITEMS_SWORDS.isTagged(i.getType())) < 0) return Material.STONE_SWORD;
        if (stone >= 3 && findSlot(i -> Tag.ITEMS_AXES.isTagged(i.getType())) < 0) return Material.STONE_AXE;
        Material iron = nextIron();
        if (iron != null) return iron;
        Material armour = nextArmour();
        if (armour != null) return armour;
        if (!hasBow()) return count(Set.of(Material.STRING)) >= 3 ? Material.BOW : null;
        int arrows = count(Set.of(Material.ARROW)), sets = Math.min(count(Set.of(Material.FLINT)), count(Set.of(Material.FEATHER)));
        return arrows < ARROW_STOCK && sets >= (arrows == 0 ? 1 : 2) ? Material.ARROW : null;
    }

    /** Pickaxe and sword first, then armour better than the worn one. */
    private Material nextIron() {
        int iron = count(IRON);
        if (findSlot(i -> Set.of(Material.IRON_PICKAXE, Material.DIAMOND_PICKAXE, Material.NETHERITE_PICKAXE).contains(i.getType())) < 0) {
            return iron >= 3 ? Material.IRON_PICKAXE : null;
        }
        if (findSlot(i -> Set.of(Material.IRON_SWORD, Material.DIAMOND_SWORD, Material.NETHERITE_SWORD).contains(i.getType())) < 0) {
            return iron >= 2 ? Material.IRON_SWORD : null;
        }
        if (iron >= 8 && weaker(EquipmentSlot.CHEST, 6)) return Material.IRON_CHESTPLATE;
        if (iron >= 7 && weaker(EquipmentSlot.LEGS, 5)) return Material.IRON_LEGGINGS;
        if (iron >= 5 && weaker(EquipmentSlot.HEAD, 2)) return Material.IRON_HELMET;
        return iron >= 4 && weaker(EquipmentSlot.FEET, 2) ? Material.IRON_BOOTS : null;
    }

    private boolean weaker(EquipmentSlot slot, double than) {
        return bare(slot) || protection(player().getInventory().getItem(slot), slot) < than;
    }

    /** The best missing piece there is enough leather for. */
    private Material nextArmour() {
        int leather = count(Set.of(Material.LEATHER));
        if (leather >= 8 && bare(EquipmentSlot.CHEST)) return Material.LEATHER_CHESTPLATE;
        if (leather >= 7 && bare(EquipmentSlot.LEGS)) return Material.LEATHER_LEGGINGS;
        if (leather >= 5 && bare(EquipmentSlot.HEAD)) return Material.LEATHER_HELMET;
        return leather >= 4 && bare(EquipmentSlot.FEET) ? Material.LEATHER_BOOTS : null;
    }

    private boolean bare(EquipmentSlot slot) {
        return !filled(player().getInventory().getItem(slot));
    }

    private boolean hasBow() {
        return findSlot(i -> i.getType() == Material.BOW) >= 0;
    }

    private boolean needsLeather() {
        if (nextArmour() != null) return false;
        for (EquipmentSlot slot : ARMOUR) if (bare(slot)) return true;
        return false;
    }

    private boolean needsString() {
        return !hasBow() && count(Set.of(Material.STRING)) < 3;
    }

    private boolean needsFeathers() {
        return hasBow() && count(Set.of(Material.ARROW)) < ARROW_STOCK && count(Set.of(Material.FEATHER)) < 2;
    }

    private boolean needsFlint() {
        return hasBow() && count(Set.of(Material.ARROW)) < ARROW_STOCK && count(Set.of(Material.FLINT)) < 2;
    }

    /** Puts on better armour from the inventory, also armour it was given. */
    private void wear() {
        PlayerInventory inv = player().getInventory();
        for (int i = 0; i < 36; i++) {
            ItemStack item = inv.getItem(i);
            if (!filled(item)) continue;
            EquipmentSlot slot = item.getType().getEquipmentSlot();
            if (!List.of(ARMOUR).contains(slot)) continue;
            ItemStack worn = inv.getItem(slot);
            if (protection(item, slot) <= (filled(worn) ? protection(worn, slot) : 0)) continue;
            inv.setItem(slot, item);
            inv.setItem(i, filled(worn) ? worn : null);
        }
    }

    private static double protection(ItemStack item, EquipmentSlot slot) {
        return item.getType().getDefaultAttributeModifiers(slot).get(Attribute.ARMOR).stream().mapToDouble(AttributeModifier::getAmount).sum();
    }

    private static int sticksFor(Material tool) {
        return switch (tool) {
            case WOODEN_PICKAXE, STONE_PICKAXE, STONE_AXE, IRON_PICKAXE -> 2;
            case STONE_SWORD, IRON_SWORD, ARROW -> 1;
            case BOW -> 3;
            case null, default -> 0;
        };
    }

    /** Planks still needed for the next tool: table, sticks and the tool itself. */
    private int planksNeeded() {
        Material tool = nextTool();
        int n = station == null && count(Set.of(Material.CRAFTING_TABLE)) == 0 ? 4 : 0;
        if (tool == Material.WOODEN_PICKAXE) n += 3;
        if (count(Set.of(Material.STICK)) < sticksFor(tool)) n += 2;
        return n;
    }

    private boolean enoughWood() {
        return wood() * 4 + planks() >= planksNeeded();
    }

    private void craft() {
        doing = "crafting";
        if (pack() || noPlaceForStation()) return;
        if (!atStation(Material.CRAFTING_TABLE) || tick % 10 != 0) return;
        Material tool = nextTool();
        if (tool == null || !enoughWood()) {
            if (station == null) finish(); else packing = true;
            return;
        }
        Predicate<ItemStack> log = i -> Tag.LOGS.isTagged(i.getType());
        Predicate<ItemStack> plank = i -> Tag.PLANKS.isTagged(i.getType());
        Predicate<ItemStack> stick = i -> i.getType() == Material.STICK;
        Predicate<ItemStack> cobble = i -> COBBLE.contains(i.getType());
        Predicate<ItemStack> leather = i -> i.getType() == Material.LEATHER;
        Predicate<ItemStack> iron = i -> IRON.contains(i.getType());
        boolean ok;
        if (planks() < planksNeeded()) ok = make("L", log, null, null);
        else if (count(Set.of(Material.STICK)) < sticksFor(tool)) ok = make("P  P", plank, null, null);
        else if (station == null) {
            ok = count(Set.of(Material.CRAFTING_TABLE)) > 0 ? setUp(Material.CRAFTING_TABLE) : make("PP PP", plank, null, null);
        } else ok = switch (tool) {
            case WOODEN_PICKAXE -> make("PPP S  S", plank, stick, null);
            case STONE_PICKAXE -> make("CCC S  S", null, stick, cobble);
            case STONE_SWORD -> make("C  C  S", null, stick, cobble);
            case STONE_AXE -> make("CC CS  S", null, stick, cobble);
            case IRON_PICKAXE -> make("CCC S  S", null, stick, iron);
            case IRON_SWORD -> make("C  C  S", null, stick, iron);
            case IRON_CHESTPLATE -> make("L LLLLLLL", iron, null, null);
            case IRON_LEGGINGS -> make("LLLL LL L", iron, null, null);
            case IRON_HELMET -> make("LLLL L", iron, null, null);
            case IRON_BOOTS -> make("L LL L", iron, null, null);
            case LEATHER_CHESTPLATE -> make("L LLLLLLL", leather, null, null);
            case LEATHER_LEGGINGS -> make("LLLL LL L", leather, null, null);
            case LEATHER_HELMET -> make("LLLL L", leather, null, null);
            case LEATHER_BOOTS -> make("L LL L", leather, null, null);
            case BOW -> make(" STS T ST", i -> i.getType() == Material.STRING, stick, null);
            case ARROW -> make("F  S  C", i -> i.getType() == Material.FLINT, stick, i -> i.getType() == Material.FEATHER);
            default -> make("CCCC CCCC", null, null, cobble);
        };
        if (!ok) {
            noCraftUntil = tick + 1200;
            if (station == null) finish(); else packing = true;
        } else wear();
    }

    /** Crafts by a 3x3 pattern: S is a stick, C the third ingredient (cobble, feather), other letters the first one. */
    private boolean make(String pattern, Predicate<ItemStack> wood, Predicate<ItemStack> stick, Predicate<ItemStack> cobble) {
        ItemStack[] grid = new ItemStack[9];
        List<ItemStack> used = new ArrayList<>();
        boolean complete = true;
        for (int i = 0; i < pattern.length() && complete; i++) {
            char c = pattern.charAt(i);
            if (c == ' ') continue;
            ItemStack one = take(c == 'S' ? stick : c == 'C' ? cobble : wood, 1);
            complete = one != null;
            if (complete) {
                grid[i] = one;
                used.add(one.clone());
            }
        }
        ItemStack result = complete ? Bukkit.craftItem(grid, player().getWorld(), player()) : null;
        if (result == null || result.isEmpty()) {
            give(used);
            return false;
        }
        give(List.of(result));
        player().swingMainHand();
        return true;
    }

    /** True when the station stands within reach, or when there is none and it still has to be set up. */
    private boolean atStation(Material type) {
        if (station != null && station.getType() != type) station = null;
        if (station == null || eyes().distance(center(station)) <= REACH) {
            stop();
            return true;
        }
        if (!path.isEmpty()) {
            walk();
            return false;
        }
        if (tick < nextPath) return false;
        nextPath = tick + 20;
        Pos t = pos(station.getLocation());
        Deque<Pos> found = Navigation.find(player().getWorld(), here(), t, p -> p.distance(t) <= 2);
        if (found == null || found.isEmpty()) station = null; else path = found;
        return false;
    }

    /** In the spawn protection no station can be set up: leave it first; true when it cannot go on here. */
    private boolean noPlaceForStation() {
        if (station != null || mayUse(here())) return false;
        if (!leaveArea()) {
            noCraftUntil = tick + 1200;
            finish();
        }
        return true;
    }

    private boolean setUp(Material type) {
        for (int dy = 0; dy <= 1; dy++) {
            for (BlockFace side : SIDES) {
                Block spot = feet().getRelative(side).getRelative(0, dy, 0);
                Block below = spot.getRelative(BlockFace.DOWN);
                if (!spot.isPassable() || spot.isLiquid() || !below.getType().isOccluding() || below.equals(station) || !mayUse(spot)) continue;
                lookAt(center(below));
                place(below, BlockFace.UP, i -> i.getType() == type);
                if (spot.getType() != type) continue;
                station = spot;
                return true;
            }
        }
        return false;
    }

    /** Takes the station down and picks it up; true while busy. */
    private boolean pack() {
        if (!packing) return false;
        if (station != null) {
            stop();
            if (dig(station) != Dig.RUNNING) {
                station = null;
                nextPath = tick + 15;
            }
            return true;
        }
        if (!path.isEmpty()) {
            walk();
            return true;
        }
        if (tick < nextPath) return true;
        nextPath = tick + 15;
        if (!collect()) finish();
        return true;
    }

    // --- cooking

    private boolean hasFurnace() {
        return station != null && station.getType() == Material.FURNACE || count(Set.of(Material.FURNACE)) > 0;
    }

    private int findFuel() {
        int slot = findSlot(i -> COAL.contains(i.getType()));
        if (slot < 0) slot = findSlot(i -> Tag.PLANKS.isTagged(i.getType()));
        return slot >= 0 ? slot : findSlot(i -> Tag.LOGS_THAT_BURN.isTagged(i.getType()));
    }

    private void cook() {
        doing = "cooking";
        if (pack() || noPlaceForStation()) return;
        if (!atStation(Material.FURNACE) || tick % 10 != 0) return;
        if (station == null) {
            if (count(RAW) + count(RAW_IRON) == 0) finish();
            else if (!setUp(Material.FURNACE)) {
                noCraftUntil = tick + 1200;
                finish();
            }
            return;
        }
        lookAt(center(station));
        Furnace furnace = (Furnace) station.getState();
        FurnaceInventory inv = furnace.getInventory();
        if (filled(inv.getResult())) {
            give(List.of(inv.getResult()));
            inv.setResult(null);
        }
        if (!filled(inv.getSmelting())) {
            int slot = findSlot(i -> RAW.contains(i.getType()) || RAW_IRON.contains(i.getType()));
            if (slot >= 0) {
                ItemStack raw = player().getInventory().getItem(slot);
                inv.setSmelting(take(i -> i.isSimilar(raw), Math.min(8, raw.getAmount())));
            }
        }
        boolean burning = furnace.getBurnTime() > 0 || filled(inv.getFuel());
        if (filled(inv.getSmelting()) && !burning) {
            int slot = findFuel();
            if (slot >= 0) {
                ItemStack fuel = player().getInventory().getItem(slot);
                inv.setFuel(take(i -> i.isSimilar(fuel), 1));
                burning = true;
            }
        }
        if (filled(inv.getSmelting()) && burning) return;
        // done or out of fuel: the rest drops when the furnace is taken down
        packing = true;
    }

    private static boolean filled(ItemStack i) {
        return i != null && !i.isEmpty();
    }

    // --- mining: visible coal, then visible rock, then a staircase down

    private void mine() {
        if (digging != null) {
            doing = "mining";
            stop();
            dig(digging);
            return;
        }
        if (!path.isEmpty()) {
            doing = "going to mine";
            walk();
            return;
        }
        if (tick < nextPath) {
            stop();
            return;
        }
        if (target != null) {
            // arrived: stand in the middle, then dig it or forget it
            if (!centered(here())) return;
            Block b = target;
            target = null;
            if (eyes().distance(center(b)) <= REACH && sees(eyes(), b)) dig(b);
            else skipped.put(pos(b.getLocation()), tick + 1200);
            return;
        }
        nextPath = tick + 10;
        if (findSlot(Pal::isPickaxe) < 0) {
            finish();
            return;
        }
        if (collect()) return;
        if (needsFlint() && goTo(nearestExposed(Set.of(Material.GRAVEL)))) return;
        if (stone() >= STONE_STOCK || nextTool() == Material.STONE_PICKAXE && enoughWood()) {
            finish();
            return;
        }
        light();
        if (goTo(nearestExposed(ores()))) return;
        if (shaft == null && goTo(nearestExposed(ROCK))) return;
        stairs();
    }

    /** Ores the best pickaxe can mine. */
    private Set<Material> ores() {
        return findSlot(i -> isPickaxe(i) && i.getType() != Material.WOODEN_PICKAXE && i.getType() != Material.GOLDEN_PICKAXE) >= 0 ? ORES : COAL_ORE;
    }

    private boolean goTo(Block b) {
        if (b == null) return false;
        if (eyes().distance(center(b)) <= REACH && sees(eyes(), b)) {
            dig(b);
            return true;
        }
        World w = b.getWorld();
        Location c = center(b);
        Deque<Pos> found = Navigation.find(w, here(), pos(b.getLocation()), p -> {
            Location eye = new Location(w, p.x() + 0.5, p.y() + 1.62, p.z() + 0.5);
            return eye.distance(c) <= REACH - 0.6 && sees(eye, b);
        });
        if (found == null || found.isEmpty()) {
            skipped.put(pos(b.getLocation()), tick + 1200);
            return found != null;
        }
        path = found;
        target = b;
        return true;
    }

    private static boolean sees(Location eye, Block b) {
        Vector v = center(b).subtract(eye).toVector();
        RayTraceResult hit = eye.getWorld().rayTraceBlocks(eye, v, v.length(), FluidCollisionMode.ALWAYS, true);
        return hit != null && b.equals(hit.getHitBlock());
    }

    private Block nearestExposed(Set<Material> wanted) {
        Location l = player().getLocation();
        World w = l.getWorld();
        Block best = null;
        double min = Double.MAX_VALUE;
        for (int x = -12; x <= 12; x++) {
            for (int z = -12; z <= 12; z++) {
                if (!w.isChunkLoaded((l.getBlockX() + x) >> 4, (l.getBlockZ() + z) >> 4)) continue;
                for (int y = -6; y <= 5; y++) {
                    double d = x * x + y * y * 2 + z * z;
                    if (d >= min) continue;
                    Block b = w.getBlockAt(l.getBlockX() + x, l.getBlockY() + y, l.getBlockZ() + z);
                    // floors stay, so nobody finds holes in the ground; gravel lies flat, so it is an exception
                    if (!wanted.contains(b.getType()) || skipped.containsKey(pos(b.getLocation()))
                        || (b.getType() == Material.GRAVEL ? !b.getRelative(BlockFace.UP).isPassable()
                            : !open(b) || b.getRelative(BlockFace.UP).isPassable()) || !mayUse(b) || !safe(b) || inhabited(b)) continue;
                    best = b;
                    min = d;
                }
            }
        }
        return best;
    }

    private static boolean open(Block b) {
        for (BlockFace side : SIDES) if (b.getRelative(side).isPassable()) return true;
        return b.getRelative(BlockFace.DOWN).isPassable();
    }

    /** No water or lava behind the block and nothing that would fall down. */
    private static boolean safe(Block b) {
        for (BlockFace side : SIDES) if (b.getRelative(side).isLiquid()) return false;
        Block up = b.getRelative(BlockFace.UP);
        return !up.isLiquid() && !up.getType().hasGravity() && !b.getRelative(BlockFace.DOWN).isLiquid();
    }

    /** Somebody lives here: leave the rock alone. */
    private boolean inhabited(Block b) {
        for (int x = -4; x <= 4; x++) {
            for (int y = -3; y <= 3; y++) {
                for (int z = -4; z <= 4; z++) {
                    Block n = b.getRelative(x, y, z);
                    Material m = n.getType();
                    if (m.isAir() || n.equals(station) || n.equals(left)) continue;
                    if ((Tag.PLANKS.isTagged(m) || Tag.RAILS.isTagged(m)) && !mineshaft(n) || Tag.DOORS.isTagged(m) || Tag.BEDS.isTagged(m)
                        || m == Material.CHEST || m == Material.BARREL || m == Material.FURNACE || m == Material.CRAFTING_TABLE
                        || m == Material.LADDER || m == Material.GLASS || m == Material.GLASS_PANE) return true;
                }
            }
        }
        return false;
    }

    /** Planks and rails that belong to an old mineshaft; nobody lives there, but they stay where they are too. */
    private boolean mineshaft(Block b) {
        Material m = b.getType();
        if (m != Material.OAK_PLANKS && m != Material.DARK_OAK_PLANKS && m != Material.RAIL) return false;
        int cx = b.getX() >> 4, cz = b.getZ() >> 4;
        List<BoundingBox> parts = mineshafts.computeIfAbsent((long) cx << 32 | cz & 0xffffffffL, key -> {
            List<BoundingBox> boxes = new ArrayList<>();
            for (Structure type : new Structure[] {Structure.MINESHAFT, Structure.MINESHAFT_MESA}) {
                for (GeneratedStructure shaft : b.getWorld().getStructures(cx, cz, type)) {
                    for (StructurePiece part : shaft.getPieces()) boxes.add(part.getBoundingBox());
                }
            }
            return boxes;
        });
        for (BoundingBox part : parts) {
            if (b.getX() >= part.getMinX() && b.getX() <= part.getMaxX() && b.getY() >= part.getMinY() && b.getY() <= part.getMaxY()
                && b.getZ() >= part.getMinZ() && b.getZ() <= part.getMaxZ()) return true;
        }
        return false;
    }

    private void stairs() {
        doing = "digging stairs";
        if (shaft != null && !shaft.equals(here())) {
            Pos bottom = shaft;
            Deque<Pos> found = Navigation.find(player().getWorld(), here(), bottom, bottom::equals);
            if (found == null) shaft = null; else path = found;
            return;
        }
        if (!body.onGround()) return;
        for (int i = 0; i < 4 && here().y() > LOWEST_Y; i++) {
            BlockFace side = SIDES[(shaftSide + i) % 4];
            Block next = feet().getRelative(side).getRelative(BlockFace.DOWN);
            Block[] todo = {next.getRelative(0, 2, 0), next.getRelative(0, 1, 0), next};
            if (!next.getRelative(BlockFace.DOWN).getType().isOccluding() || !workable(todo)) continue;
            shaftSide = (shaftSide + i) % 4;
            shaft = here();
            for (Block b : todo) {
                if (b.isPassable()) continue;
                dig(b);
                nextPath = 0;
                return;
            }
            shaft = pos(next.getLocation());
            path.add(shaft);
            nextPath = 0;
            return;
        }
        // water, lava, a cave or somebody's house: try somewhere else later
        shaft = null;
        shaftSide = ThreadLocalRandom.current().nextInt(4);
        noMineUntil = tick + 1200;
        startWander();
    }

    /** Stairs up to the daylight, for when no path leads out. */
    private void escape() {
        doing = "digging a way out";
        if (!path.isEmpty()) {
            // one step higher: maybe there is a way now
            if (walk() && freeWay()) {
                trapped = 0;
                guarded = false;
                goal = Goal.WANDER;
                goalEnd = tick + 400;
            }
            return;
        }
        // in the spawn protection it only digs
        boolean build = mayBuild(here());
        if (ledge == null && build && body.onGround() && tick >= noLedgeUntil) {
            ledge = findLedge();
            ledgeEnd = tick + 200;
        }
        if (ledge != null) {
            doing = "climbing out";
            if (tick >= ledgeEnd) {
                ledge = null;
                noLedgeUntil = tick + 1200;
            } else if (body.onGround() && here().y() >= ledge.y() - 1) {
                path.add(ledge);
                ledge = null;
            } else rise();
            return;
        }
        if (!body.onGround() || digStep()) return;
        Block feet = feet();
        // open space around, but the walls are too high: build the step
        stop();
        if (tick % 5 != 0) return;
        for (int i = 0; i < 4 && build && count(FILLER) > 0; i++) {
            BlockFace side = SIDES[(shaftSide + i) % 4];
            Block floor = feet.getRelative(side);
            Block base = floor.getRelative(BlockFace.DOWN);
            Block[] todo = {feet.getRelative(0, 2, 0), floor.getRelative(0, 2, 0), floor.getRelative(0, 1, 0)};
            if (!floor.isPassable() || floor.isLiquid() || base.isLiquid() || !diggable(todo)) continue;
            boolean hanging = !base.getType().isOccluding();
            Block placed = hanging ? base : floor;
            if (hanging) place(feet.getRelative(BlockFace.DOWN), side);
            else place(base, BlockFace.UP);
            if (placed.getType().isOccluding()) {
                shaftSide = (shaftSide + i) % 4;
                return;
            }
        }
        if (goToStep()) return;
        // go back to normal life and try again later
        trapped = 0;
        guarded = inhabited(feet);
        shaftSide = ThreadLocalRandom.current().nextInt(4);
        finish();
    }

    /** Digs one step of stairs up and goes there; false when no side is safe. */
    private boolean digStep() {
        Block feet = feet();
        for (int i = 0; i < 4; i++) {
            BlockFace side = SIDES[(shaftSide + i) % 4];
            if (!stepUp(feet, side)) continue;
            Block floor = feet.getRelative(side);
            shaftSide = (shaftSide + i) % 4;
            for (Block b : new Block[] {feet.getRelative(0, 2, 0), floor.getRelative(0, 2, 0), floor.getRelative(0, 1, 0)}) {
                if (b.isPassable()) continue;
                stop();
                digAnywhere(b);
                return true;
            }
            path.add(pos(floor.getLocation().add(0, 1, 0)));
            return true;
        }
        return false;
    }

    /** No safe direction here: start from the nearest place that has one. */
    private boolean goToStep() {
        Pos from = here();
        Deque<Pos> found = Navigation.find(player().getWorld(), from, from, p -> !p.equals(from) && canStepUp(p));
        if (found == null) return false;
        path = found;
        return true;
    }

    /** Out of a hole where blocks are refused, by digging only; true while busy with it. */
    private boolean digOut() {
        if (refused >= 3) startDigOut();
        if (!digOut) return false;
        if (tick < nextDigOut) {
            doing = "stuck, can't place or dig here";
            stop();
            return true;
        }
        doing = "digging a way out, can't place blocks here";
        if (!path.isEmpty()) {
            if (!walk()) return true;
            if (exit != null && here().distance(exit) <= 2) {
                digOut = false;
                trapped = 0;
                guarded = false;
                finish();
            }
            exit = null;
            look = true;
            return true;
        }
        if (!body.onGround()) return true;
        if (look) {
            look = false;
            if (freeWay()) {
                exit = path.isEmpty() ? here() : path.peekLast();
                if (path.isEmpty()) path.add(exit);
                return true;
            }
        }
        seal.removeIf(b -> !removable(b));
        if (openSeal()) return true;
        Block roof = feet().getRelative(0, 2, 0);
        if (sameColumn(noBlocksAt) && !roof.isPassable() && (canBurrow(roof) || FILLER.contains(roof.getType())) && removable(roof)) {
            stop();
            dig(roof);
            return true;
        }
        if (digStep()) return true;
        if (++detours <= 8 && goToStep()) {
            // these stairs led nowhere: another side next time
            shaftSide = (shaftSide + 1) % 4;
            return true;
        }
        detours = 0;
        stopDigging();
        nextDigOut = tick + 1200;
        look = true;
        // the next attempt also tries what could not be broken now
        skipped.clear();
        return true;
    }

    private void startDigOut() {
        refused = 0;
        noBlocksAt = here();
        noBlocksUntil = tick + 6000;
        nextDigOut = 0;
        detours = 0;
        digOut = true;
        reset();
        den = null;
        if (mine.below && mine.spent) mine.den = null;
        mine.below = false;
    }

    /** The ground is higher on all four sides, too high for a jump. */
    private boolean sunk() {
        Pos h = here();
        World w = player().getWorld();
        for (BlockFace side : SIDES) {
            boolean higher = false;
            for (int i = 1; i <= 8 && !higher; i++) {
                int x = h.x() + side.getModX() * i, z = h.z() + side.getModZ() * i;
                higher = w.isChunkLoaded(x >> 4, z >> 4) && w.getHighestBlockYAt(x, z, HeightMap.MOTION_BLOCKING_NO_LEAVES) > h.y();
            }
            if (!higher) return false;
        }
        return true;
    }

    /** Close to a place where blocks were refused. */
    private boolean noBlocks(Pos p) {
        return noBlocksAt != null && tick < noBlocksUntil && noBlocksAt.distance(p) <= 16;
    }

    /** The server lets players break and place here: neither spawn protection nor beyond the world border. */
    private boolean mayUse(Pos p) {
        return body.level().mayInteract(body, new BlockPos(p.x(), p.y(), p.z()));
    }

    private boolean mayUse(Block b) {
        return mayUse(pos(b.getLocation()));
    }

    /** Also right around this place, so that a shelter can be closed from all sides. */
    private boolean mayBuild(Pos p) {
        if (!mayUse(p)) return false;
        for (BlockFace side : SIDES) if (!mayUse(new Pos(p.x() + side.getModX(), p.y(), p.z() + side.getModZ()))) return false;
        return true;
    }

    /** No place for a shelter: spawn protection, or blocks were refused close to it. */
    private boolean blocked(Pos p) {
        return !mayBuild(p) || noBlocks(p);
    }

    /** Own block that can be taken away under the same limits as natural ground. */
    private boolean removable(Block b) {
        return safe(b) && !skipped.containsKey(pos(b.getLocation())) && !inhabited(b);
    }

    private boolean freeWay() {
        Player p = order == Order.FOLLOW ? nearestHuman() : null;
        if (p != null) {
            Pos t = pos(p.getLocation());
            Deque<Pos> found = Navigation.find(player().getWorld(), here(), t, n -> n.distance(t) <= 2);
            if (found != null) {
                path = found;
                return true;
            }
        }
        return wayOut(2);
    }

    /** One step of stairs up can be dug to this side. */
    private boolean stepUp(Block feet, BlockFace side) {
        Block floor = feet.getRelative(side);
        return floor.getType().isOccluding()
            && diggable(new Block[] {feet.getRelative(0, 2, 0), floor.getRelative(0, 2, 0), floor.getRelative(0, 1, 0)});
    }

    private boolean canStepUp(Pos p) {
        Block feet = player().getWorld().getBlockAt(p.x(), p.y(), p.z());
        for (BlockFace side : SIDES) if (stepUp(feet, side)) return true;
        return false;
    }

    /** Ground 2 to 4 blocks higher right next to it, with free space above the head. */
    private Pos findLedge() {
        Pos h = here();
        World w = player().getWorld();
        int blocks = count(FILLER);
        for (int up = 2; up <= 4 && blocks >= up - 1; up++) {
            for (int y = 2; y <= up + 1; y++) {
                Block above = feet().getRelative(0, y, 0);
                if (!above.isPassable() || above.isLiquid()) return null;
            }
            for (BlockFace side : SIDES) {
                Pos t = new Pos(h.x() + side.getModX(), h.y() + up, h.z() + side.getModZ());
                if (Navigation.standable(w, t.x(), t.y(), t.z())) return t;
            }
        }
        return null;
    }

    private boolean diggable(Block[] blocks) {
        for (Block b : blocks) {
            // an empty block may be skipped only because of an item lying in it
            if (b.isLiquid() || !safe(b) || !b.isPassable() && skipped.containsKey(pos(b.getLocation()))) return false;
            if (!b.isPassable() && !GROUND.contains(b.getType()) && !ores().contains(b.getType())) return false;
        }
        return !inhabited(blocks[1]);
    }

    /** The same for normal work, which stays out of the spawn protection. */
    private boolean workable(Block[] blocks) {
        for (Block b : blocks) if (!mayUse(b)) return false;
        return diggable(blocks);
    }

    /** A torch in dark places, so that no monsters spawn on the stairs. */
    private void light() {
        Block feet = feet();
        if (feet.getLightLevel() > 5 || !feet.getType().isAir() || !body.onGround() || !mayUse(feet)) return;
        Predicate<ItemStack> torch = i -> i.getType() == Material.TORCH;
        if (findSlot(torch) < 0) {
            Predicate<ItemStack> stick = i -> i.getType() == Material.STICK;
            Predicate<ItemStack> coal = i -> COAL.contains(i.getType());
            // coal on top of a stick
            if (findSlot(stick) < 0 || findSlot(coal) < 0 || !make("L  S", coal, stick, null)) return;
        }
        place(feet.getRelative(BlockFace.DOWN), BlockFace.UP, torch);
    }

    // --- night: dig a three block deep hole, close it from below, climb out in the morning

    private void burrow() {
        if (mine.below) {
            digMine();
            return;
        }
        if (den != null && den.distance(here()) <= 2) {
            if (!mayBuild(here()) && !gaps().isEmpty()) {
                startDigOut();
                return;
            }
            if (readyToMine() && body.onGround() && gaps().isEmpty()) {
                if (!deepen()) descend();
            } else rest();
            return;
        }
        den = null;
        Block feet = feet();
        if (inPit()) {
            Block roof = feet.getRelative(0, 2, 0);
            if (!roof.isPassable()) {
                doing = alone() ? "sheltering, nobody online" : "sheltering";
                noShelter = 0;
                den = here();
                burrow = null;
                stop();
                player().setStatistic(Statistic.TIME_SINCE_REST, 0);
                return;
            }
            doing = "closing the shelter";
            for (BlockFace side : SIDES) {
                Block wall = roof.getRelative(side);
                if (!wall.getType().isOccluding()) continue;
                stop();
                if (tick % 10 == 0) place(wall, side.getOppositeFace());
                return;
            }
            if (noBlocks(here())) {
                startDigOut();
                return;
            }
            // too shallow, one block deeper
            Block below = feet.getRelative(BlockFace.DOWN);
            if (body.onGround() && canBurrow(below) && centered(here())) dig(below);
            return;
        }
        if (shaft != null && !blocked(shaft) && shelterInMine()) return;
        if (burrow == null) {
            if (tick < Math.max(nextPath, noSearchUntil)) {
                stop();
                return;
            }
            nextPath = tick + 40;
            doing = "looking for shelter";
            if (blocked(here())) {
                if (leaveArea()) return;
                // a wider hole, or stairs half way up
                if (body.onGround() && sunk()) {
                    startDigOut();
                    return;
                }
            }
            burrow = findBurrow();
            if (burrow == null) {
                // with nobody online do not travel far: a few tries, then wait on the spot
                if (alone() && ++noShelter > 5) {
                    doing = "waiting, nobody online";
                    nextPath = tick + 200;
                    stop();
                } else {
                    startWander();
                    if (goal != Goal.WANDER) noSearchUntil = tick + 40;
                }
                return;
            }
        }
        if (!path.isEmpty()) {
            doing = "going to shelter";
            if (walk() && !sameColumn(burrow)) burrow = null;
            return;
        }
        if (!sameColumn(burrow)) {
            burrow = null;
            return;
        }
        doing = "digging a shelter";
        if (!body.onGround() || !centered(burrow)) return;
        Block below = feet.getRelative(BlockFace.DOWN);
        if (!canBurrow(below) || dig(below) == Dig.FAILED) {
            skipped.put(burrow, tick + 6000);
            burrow = null;
            stopDigging();
        }
    }

    /** Sits in the shelter: calm with a visitor, otherwise only patches the holes, never digs. */
    private void rest() {
        stopDigging();
        stop();
        den = here();
        player().setStatistic(Statistic.TIME_SINCE_REST, 0);
        Player guest = guest(6);
        if (guest != null) {
            List<Block> open = gaps();
            doing = open.isEmpty() ? "sheltering" : "sheltering with " + guest.getName();
            if (!open.isEmpty()) lookAt(guest.getEyeLocation());
            return;
        }
        doing = alone() ? "sheltering, nobody online" : "sheltering";
        if (tick % 10 == 0 && body.onGround()) close(gaps());
    }

    private Player guest(double range) {
        Player p = nearestHuman();
        return p != null && p.getLocation().distance(player().getLocation()) <= range ? p : null;
    }

    // --- night mine: from the closed shelter down to the iron, never into a cave

    private boolean readyToMine() {
        return order == Order.AUTO && !alone() && mayBuild(here()) && tick >= noNightUntil && player().getHealth() >= 14 && guest(6) == null
            && findSlot(Pal::isPickaxe) >= 0 && count(FILLER) >= 4 && player().getWorld().getTime() < 21500;
    }

    /** One block deeper, down to the old mine or until stairs can start without opening the surface; true while busy. */
    private boolean deepen() {
        Pos at = here();
        Block below = feet().getRelative(BlockFace.DOWN);
        boolean reuse = mine.den != null && !mine.spent && mine.den.x() == at.x() && mine.den.z() == at.z();
        if (reuse && mine.den.y() == at.y()) return false;
        boolean needed = reuse && mine.den.y() < at.y();
        if (!needed) {
            boolean stairs = false;
            for (int side = 0; side < 4; side++) {
                // the block above the first step has to be covered
                Block top = feet().getRelative(SIDES[side]).getRelative(BlockFace.UP);
                stairs |= top.getType().isOccluding() && top.getRelative(BlockFace.UP).getType().isOccluding();
            }
            needed = !stairs || inhabited(feet());
        }
        if (!needed || skipped.containsKey(pos(below.getLocation())) || !canBurrow(below) || !safe(below) || !centered(at)) {
            return needed && !centered(at);
        }
        for (BlockFace face : new BlockFace[] {BlockFace.DOWN, BlockFace.NORTH, BlockFace.EAST, BlockFace.SOUTH, BlockFace.WEST}) {
            if (!below.getRelative(face).getType().isOccluding()) return false;
        }
        doing = "digging a deeper shelter";
        dig(below);
        return true;
    }

    /** Opens the shelter towards the stairs; the way up stays closed. */
    private void descend() {
        Pos at = here();
        if (!at.equals(mine.den) || mine.spent) mine.start(at, ThreadLocalRandom.current().nextInt(4));
        mine.cells.add(at);
        mine.cells.add(new Pos(at.x(), at.y() + 1, at.z()));
        reset();
        den = null;
        homeTries = 0;
        guarded = false;
        mine.below = true;
    }

    private void digMine() {
        Player guest = guest(6);
        if (alone() || guest != null || player().getHealth() < 14 || findSlot(Pal::isPickaxe) < 0 && !canCraft() || tick < noNightUntil
            || !mayBuild(mine.den)) {
            // the mine is closed, so any place in it is a shelter
            doing = alone() ? "sheltering, nobody online" : guest != null ? "taking a break with " + guest.getName() : guarded ? "resting, can't dig here: somebody's blocks nearby" : "resting in the mine";
            stopDigging();
            path.clear();
            target = null;
            stop();
            if (guest != null) lookAt(guest.getEyeLocation());
            return;
        }
        doing = "mining at night";
        if (digging != null) {
            stop();
            dig(digging);
            return;
        }
        if (!path.isEmpty()) {
            walk();
            return;
        }
        if (tick < nextPath || !body.onGround()) {
            stop();
            return;
        }
        if (target != null) {
            if (!centered(here())) return;
            Block b = target;
            target = null;
            if (eyes().distance(center(b)) <= REACH && sees(eyes(), b)) dig(b);
            else skipped.put(pos(b.getLocation()), tick + 6000);
            return;
        }
        nextPath = tick + 5;
        if (canCraft() || canCook() && worthCooking()) {
            // the workshop opens in nextGoal
            goalEnd = 0;
            return;
        }
        throwAwayStone();
        if (collect()) return;
        light();
        if (goTo(oreInWall())) return;
        if (here().equals(mine.den) && openDoor()) return;
        if (!here().equals(mine.end)) {
            Pos end = mine.end;
            Deque<Pos> found = Navigation.find(player().getWorld(), here(), end, end::equals);
            if (found != null) path = found;
            // the way is blocked: go on from here
            else if (mine.cells.contains(here())) mine.end = here();
            else mine.below = false;
            return;
        }
        if (here().y() > Mine.LEVEL && advance(true)) return;
        if (advance(false)) return;
        if (branch()) return;
        mine.spent = true;
        guarded = mine.end.equals(mine.den) && inhabited(feet());
        noNightUntil = tick + 12000;
    }

    /** Digs out what closes the stairs since the last morning; true while busy. */
    private boolean openDoor() {
        if (mine.end.equals(mine.den)) return false;
        Block side = feet().getRelative(SIDES[mine.door]);
        for (Block b : new Block[] {side.getRelative(BlockFace.UP), side}) {
            if (b.isPassable() || !FILLER.contains(b.getType()) || !mine.cells.contains(pos(b.getLocation()))) continue;
            dig(b);
            nextPath = 0;
            return digging != null;
        }
        return false;
    }

    /** One step of stairs or corridor: straight on, or to a side when that is not possible. */
    private boolean advance(boolean down) {
        // a spiral, so that the stairs stay in one place
        int first = down && mine.leg >= 5 ? 1 : 0;
        for (int turn : first == 1 ? new int[] {1, 0, 3} : new int[] {0, 1, 3}) {
            int side = (mine.side + turn) % 4;
            Block next = feet().getRelative(SIDES[side]).getRelative(0, down ? -1 : 0, 0);
            Block[] todo = down ? new Block[] {next.getRelative(0, 2, 0), next.getRelative(0, 1, 0), next}
                : new Block[] {next.getRelative(0, 1, 0), next};
            if (!allowed(next, todo, side)) continue;
            if (turn != 0) mine.leg = 0;
            if (mine.end.equals(mine.den)) mine.door = side;
            mine.side = side;
            for (Block b : todo) {
                if (b.isPassable()) continue;
                dig(b);
                nextPath = 0;
                return true;
            }
            mine.leg++;
            mine.end = pos(next.getLocation());
            path.add(mine.end);
            nextPath = 0;
            return true;
        }
        return false;
    }

    private boolean allowed(Block next, Block[] todo, int side) {
        if (!mine.inRange(pos(next.getLocation())) || !next.getRelative(BlockFace.DOWN).getType().isOccluding() || !workable(todo)) return false;
        // no parallel corridors wall to wall, no digging under the own stairs
        if (own(next.getRelative(SIDES[(side + 1) % 4])) || own(next.getRelative(SIDES[(side + 3) % 4]))) return false;
        if (own(next) && !next.isPassable() || own(todo[0].getRelative(BlockFace.UP))) return false;
        for (Block b : todo) if (cave(b)) return false;
        return true;
    }

    private boolean own(Block b) {
        return mine.cells.contains(pos(b.getLocation()));
    }

    /** Digging this block would open a cave, somebody's cellar or the surface. */
    private boolean cave(Block b) {
        if (b.isPassable() && !own(b)) return true;
        for (BlockFace face : new BlockFace[] {BlockFace.UP, BlockFace.DOWN, BlockFace.NORTH, BlockFace.EAST, BlockFace.SOUTH, BlockFace.WEST}) {
            Block n = b.getRelative(face);
            if (n.isPassable() && !own(n)) return true;
        }
        return false;
    }

    /** Picks another place in the corridors where digging can go on. */
    private boolean branch() {
        List<Pos> places = new ArrayList<>(mine.cells);
        Collections.shuffle(places);
        places.sort(Comparator.comparingInt(Pos::y));
        World w = player().getWorld();
        for (Pos p : places) {
            if (p.equals(here()) || !w.isChunkLoaded(p.x() >> 4, p.z() >> 4) || !Navigation.standable(w, p.x(), p.y(), p.z())) continue;
            for (int side = 0; side < 4; side++) {
                Block next = w.getBlockAt(p.x(), p.y(), p.z()).getRelative(SIDES[side]);
                if (own(next) || !allowed(next, new Block[] {next.getRelative(0, 1, 0), next}, side)) continue;
                Deque<Pos> found = Navigation.find(w, here(), p, p::equals);
                if (found == null) break;
                path = found;
                mine.end = p;
                mine.side = side;
                mine.leg = 0;
                return true;
            }
        }
        return false;
    }

    /** Ore visible in the walls of the mine. */
    private Block oreInWall() {
        Set<Material> ores = ores();
        Block best = null;
        double min = Double.MAX_VALUE;
        for (int x = -5; x <= 5; x++) {
            for (int y = -3; y <= 4; y++) {
                for (int z = -5; z <= 5; z++) {
                    Block b = feet().getRelative(x, y, z);
                    double d = x * x + y * y + z * z;
                    if (d >= min || !ores.contains(b.getType()) || skipped.containsKey(pos(b.getLocation())) || !mayUse(b)) continue;
                    // floors stay
                    if (own(b.getRelative(BlockFace.UP)) || !touchesMine(b) || !safe(b) || cave(b) || inhabited(b)) continue;
                    best = b;
                    min = d;
                }
            }
        }
        return best;
    }

    private boolean touchesMine(Block b) {
        for (BlockFace side : SIDES) if (own(b.getRelative(side)) && b.getRelative(side).isPassable()) return true;
        return own(b.getRelative(BlockFace.DOWN)) && b.getRelative(BlockFace.DOWN).isPassable();
    }

    private void throwAwayStone() {
        while (stone() > STONE_LIMIT) {
            ItemStack extra = take(i -> COBBLE.contains(i.getType()), 32);
            if (extra == null) return;
            // never to be picked up again, disappears after a while
            player().getWorld().dropItem(player().getLocation(), extra).setPickupDelay(32767);
        }
    }

    /** In the morning: back up, close the stairs and leave through the roof. */
    private void goHome() {
        doing = "leaving the mine";
        if (!path.isEmpty()) {
            walk();
            return;
        }
        stopDigging();
        stop();
        if (tick < nextPath || !body.onGround()) return;
        nextPath = tick + 10;
        Pos home = mine.den;
        if (!here().equals(home)) {
            Deque<Pos> found = Navigation.find(player().getWorld(), here(), home, home::equals);
            if (found != null) path = found;
            else if (++homeTries > 5) mine.below = false;
            return;
        }
        if (!centered(home)) {
            nextPath = 0;
            return;
        }
        if (!mayBuild(home)) {
            // the stairs cannot be closed here
            startDigOut();
            return;
        }
        for (Block gap : gaps()) if (fill(gap)) return;
        if (gaps().isEmpty() || ++homeTries > 5) {
            mine.below = false;
            if (mine.spent) mine.den = null;
        }
    }

    /** Open blocks around the body: four sides at both levels and the roof. */
    private List<Block> gaps() {
        List<Block> gaps = new ArrayList<>();
        Block head = feet().getRelative(BlockFace.UP);
        for (Block level : new Block[] {feet(), head}) {
            for (BlockFace side : SIDES) if (!level.getRelative(side).getType().isOccluding()) gaps.add(level.getRelative(side));
        }
        if (head.getRelative(BlockFace.UP).isPassable()) gaps.add(head.getRelative(BlockFace.UP));
        return gaps;
    }

    /** Fills the first gap that can be filled and remembers it as the way out. */
    private boolean close(List<Block> gaps) {
        for (Block gap : gaps) {
            if (!fill(gap)) continue;
            seal.add(gap);
            return true;
        }
        return false;
    }

    private boolean fill(Block gap) {
        for (BlockFace face : new BlockFace[] {BlockFace.DOWN, BlockFace.NORTH, BlockFace.EAST, BlockFace.SOUTH, BlockFace.WEST}) {
            Block wall = gap.getRelative(face);
            if (!wall.getType().isOccluding()) continue;
            place(wall, face.getOppositeFace());
            if (gap.getType().isOccluding()) return true;
        }
        return false;
    }

    /** Closes the bottom of the staircase from the inside; true while busy. */
    private boolean shelterInMine() {
        if (!path.isEmpty()) {
            doing = "going to shelter";
            walk();
            return true;
        }
        if (!shaft.equals(here())) {
            Pos bottom = shaft;
            Deque<Pos> found = here().distance(bottom) > 40 ? null : Navigation.find(player().getWorld(), here(), bottom, bottom::equals);
            if (found == null || found.isEmpty()) shaft = null; else path = found;
            return shaft != null;
        }
        List<Block> gaps = gaps();
        // the first step is not underground yet
        if (gaps.size() > 5 || count(FILLER) < gaps.size() || feet().getRelative(BlockFace.UP).getLightFromSky() > 13) {
            shaft = null;
            return false;
        }
        doing = "closing the shelter";
        if (!body.onGround() || !centered(shaft) || tick % 10 != 0) return true;
        if (close(gaps)) return true;
        shaft = null;
        return false;
    }

    private Pos findBurrow() {
        World w = player().getWorld();
        Pos h = here();
        if (mine.den != null && !mine.spent && mine.den.distance(h) <= Mine.RADIUS && mayBuild(mine.den)) {
            Pos top = mineEntrance(w);
            if (top != null && !skipped.containsKey(top) && !noBlocks(top)) {
                Deque<Pos> found = Navigation.find(w, h, top, top::equals);
                if (found != null) {
                    path = found;
                    return top;
                }
                skipped.put(top, tick + 1200);
            }
        }
        int tries = 0;
        for (int r = 0; r <= 10; r++) {
            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != r) continue;
                    for (int dy = 2; dy >= -2; dy--) {
                        Pos t = new Pos(h.x() + dx, h.y() + dy, h.z() + dz);
                        if (skipped.containsKey(t) || blocked(t) || !w.isChunkLoaded(t.x() >> 4, t.z() >> 4) || !burrowable(w, t)) continue;
                        Deque<Pos> found = Navigation.find(w, h, t, t::equals);
                        if (found != null) {
                            path = found;
                            return t;
                        }
                        skipped.put(t, tick + 600);
                        if (++tries >= 5) return null;
                    }
                }
            }
        }
        return null;
    }

    /** The ground right above the old mine, null when it cannot get in that way any more. */
    private Pos mineEntrance(World w) {
        Pos d = mine.den;
        if (!w.isChunkLoaded(d.x() >> 4, d.z() >> 4)) return null;
        for (int y = d.y() + 8; y >= d.y() + 2; y--) {
            if (!Navigation.standable(w, d.x(), y, d.z())) continue;
            boolean free = true;
            for (int under = y - 1; under >= d.y() && free; under--) {
                Block b = w.getBlockAt(d.x(), under, d.z());
                free = b.isPassable() || canBurrow(b);
            }
            // otherwise look lower: this may be the top of a tree
            if (free) return new Pos(d.x(), y, d.z());
        }
        return null;
    }

    /** With a pickaxe it can also dig in through rock. */
    private Set<Material> burrowGround() {
        return findSlot(Pal::isPickaxe) >= 0 ? GROUND : SOIL;
    }

    /** Above the old mine it also goes through the blocks it has put there. */
    private boolean canBurrow(Block b) {
        // sand cannot close the roof, so only with other blocks at hand
        return burrowGround().contains(b.getType()) || SANDY.contains(b.getType()) && count(FILLER) >= 8
            || mine.den != null && b.getX() == mine.den.x() && b.getZ() == mine.den.z() && FILLER.contains(b.getType());
    }

    private boolean burrowable(World w, Pos t) {
        Block b = w.getBlockAt(t.x(), t.y(), t.z());
        if (!Navigation.standable(w, t.x(), t.y(), t.z()) || b.isLiquid()) return false;
        for (int d = 1; d <= 3; d++) {
            Block x = b.getRelative(0, -d, 0);
            if (!canBurrow(x) || !walled(x)) return false;
        }
        return b.getRelative(0, -4, 0).getType().isOccluding();
    }

    private void climbOut() {
        doing = "climbing out";
        leaving = true;
        den = null;
        Block feet = feet();
        if (openSeal()) return;
        if (body.onGround()) {
            if (!walled(feet)) {
                reset();
                goalEnd = 0;
                return;
            }
            for (int up = 2; up <= 3; up++) {
                Block above = feet.getRelative(0, up, 0);
                if (above.isPassable()) continue;
                boolean allowed = canBurrow(above) || FILLER.contains(above.getType());
                // there is still room for a jump below the second one
                if (!allowed && up == 3) continue;
                stop();
                if (!allowed) doing = "stuck, somebody's blocks are above";
                else if (dig(above) == Dig.FAILED) startDigOut();
                return;
            }
            if (findSlot(i -> FILLER.contains(i.getType())) < 0) {
                // nothing to stand on: take it from the walls
                stop();
                for (BlockFace side : SIDES) {
                    if (!SOIL.contains(feet.getRelative(side).getType())) continue;
                    if (dig(feet.getRelative(side)) == Dig.FAILED) startDigOut();
                    return;
                }
                return;
            }
        }
        rise();
    }

    /** In the mine the way out is through the blocks placed in the evening; true while busy. */
    private boolean openSeal() {
        seal.removeIf(b -> b.isPassable() || eyes().distance(center(b)) > REACH || !digOut && !mayUse(b));
        if (seal.isEmpty()) return false;
        stop();
        if (dig(seal.getLast()) == Dig.FAILED && !digOut) {
            // refused here as well
            startDigOut();
            return true;
        }
        if (seal.stream().allMatch(Block::isPassable)) {
            seal.clear();
            reset();
            goalEnd = 0;
        }
        return true;
    }

    /** Jumps and puts a block under the feet. */
    private void rise() {
        if (body.onGround() && !centered(here())) return;
        // its own light stands where the block has to go
        if (body.onGround() && feet().getType() == Material.TORCH && mayUse(feet())) {
            player().breakBlock(feet());
            return;
        }
        body.steer(0f, true, false);
        Location l = player().getLocation();
        Block below = l.clone().subtract(0, 1, 0).getBlock();
        if (!body.onGround() && l.getY() - l.getBlockY() < 0.3 && below.isPassable()
            && !below.getRelative(BlockFace.DOWN).isPassable()) place(below.getRelative(BlockFace.DOWN), BlockFace.UP);
    }

    /** Solid walls on all four sides, at both feet and head level. */
    private boolean inPit() {
        Block feet = feet();
        return walled(feet) && walled(feet.getRelative(BlockFace.UP));
    }

    private static boolean walled(Block b) {
        for (BlockFace side : SIDES) if (!b.getRelative(side).getType().isOccluding()) return false;
        return true;
    }

    // --- hands

    /** One tick of digging; in the spawn protection only on the way out of a hole. */
    private Dig dig(Block b) {
        if (digOut || mayUse(b)) return digAnywhere(b);
        stopDigging();
        // so that it is not chosen again and again
        skipped.put(pos(b.getLocation()), tick + 6000);
        return Dig.FAILED;
    }

    /** Only for the way out of a hole, otherwise dig(). The final break is a normal player break, so land protection applies. */
    private Dig digAnywhere(Block b) {
        if (!b.equals(digging)) {
            stopDigging();
            digging = b;
        }
        if (b.isPassable() || eyes().distance(center(b)) > REACH + 1) {
            stopDigging();
            return Dig.FAILED;
        }
        equip(b);
        lookAt(center(b));
        if (tick % 5 == 0) player().swingMainHand();
        digProgress += b.getBreakSpeed(player());
        if (digProgress < 1f) {
            if (tick % 4 == 0) showCracks(b, digProgress);
            return Dig.RUNNING;
        }
        stopDigging();
        if (player().breakBlock(b)) {
            if (mine.below) mine.cells.add(pos(b.getLocation()));
            return Dig.DONE;
        }
        skipped.put(pos(b.getLocation()), tick + 6000);
        return Dig.FAILED;
    }

    /** Takes the fastest tool for the block into the hand. */
    private void equip(Block b) {
        PlayerInventory inv = player().getInventory();
        int best = -1;
        float speed = b.getDestroySpeed(inv.getItemInMainHand());
        for (int i = 0; i < 36; i++) {
            ItemStack item = inv.getItem(i);
            if (item == null || !isTool(item.getType()) || b.getDestroySpeed(item) <= speed) continue;
            best = i;
            speed = b.getDestroySpeed(item);
        }
        if (best >= 0) hold(best);
    }

    private void stopDigging() {
        if (digging != null) showCracks(digging, 0f);
        digging = null;
        digProgress = 0;
    }

    /** Closes or climbs with a block of the ground, and counts how often it is refused. */
    private boolean place(Block against, BlockFace face) {
        Predicate<ItemStack> filler = i -> FILLER.contains(i.getType());
        boolean possible = findSlot(filler) >= 0 && against.getRelative(face).isReplaceable();
        if (place(against, face, filler)) {
            refused = 0;
            return true;
        }
        // several tries in one jump or at one gap are a single refusal, somebody standing there is none
        if (possible && !occupied(against.getRelative(face)) && (refused == 0 || tick - lastRefused >= 10)) {
            refused = tick - lastRefused > 200 ? 1 : refused + 1;
            lastRefused = tick;
        }
        return false;
    }

    private boolean occupied(Block b) {
        return !b.getWorld().getNearbyEntities(BoundingBox.of(b), e -> e instanceof LivingEntity && e != player()).isEmpty();
    }

    /** Places an item against the given face, through the normal block placing code and its events; true when the block changed. */
    private boolean place(Block against, BlockFace face, Predicate<ItemStack> what) {
        int slot = findSlot(what);
        if (slot < 0) return false;
        Block target = against.getRelative(face);
        if (!mayUse(against) || !mayUse(target)) return false;
        Material before = target.getType();
        hold(slot);
        Direction dir = Direction.valueOf(face.name());
        BlockPos at = new BlockPos(against.getX(), against.getY(), against.getZ());
        Vec3 point = Vec3.atCenterOf(at).add(dir.getStepX() * 0.5, dir.getStepY() * 0.5, dir.getStepZ() * 0.5);
        body.gameMode.useItemOn(body, body.level(), body.getMainHandItem(), InteractionHand.MAIN_HAND,
            new BlockHitResult(point, dir, at, false));
        player().swingMainHand();
        return target.getType() != before;
    }

    private int findSlot(Predicate<ItemStack> wanted) {
        PlayerInventory inv = player().getInventory();
        for (int i = 0; i < 36; i++) {
            ItemStack item = inv.getItem(i);
            if (item != null && !item.isEmpty() && wanted.test(item)) return i;
        }
        return -1;
    }

    /** Removes n matching items, null when there are not enough in one stack. */
    private ItemStack take(Predicate<ItemStack> wanted, int n) {
        int slot = findSlot(i -> wanted.test(i) && i.getAmount() >= n);
        if (slot < 0) return null;
        ItemStack all = player().getInventory().getItem(slot);
        ItemStack part = all.asQuantity(n);
        player().getInventory().setItem(slot, all.getAmount() == n ? null : all.asQuantity(all.getAmount() - n));
        return part;
    }

    private void give(Collection<ItemStack> items) {
        for (ItemStack i : items) {
            for (ItemStack rest : player().getInventory().addItem(i.clone()).values()) player().getWorld().dropItem(player().getLocation(), rest);
        }
    }

    /** With a full inventory drops one stack of things it has no use for. */
    private void tidy() {
        PlayerInventory inv = player().getInventory();
        if (inv.firstEmpty() >= 0) return;
        int slot = findSlot(i -> !isUseful(i) && !isTool(i.getType()));
        if (slot < 0) return;
        Item dropped = player().getWorld().dropItem(player().getLocation(), inv.getItem(slot));
        dropped.setPickupDelay(200);
        inv.setItem(slot, null);
    }

    private void hold(int slot) {
        PlayerInventory inv = player().getInventory();
        if (slot < 9) {
            inv.setHeldItemSlot(slot);
            return;
        }
        int held = inv.getHeldItemSlot();
        ItemStack old = inv.getItem(held);
        inv.setItem(held, inv.getItem(slot));
        inv.setItem(slot, old);
    }

    // --- movement

    /** One tick along the path; true when the path has ended. */
    private boolean walk() {
        Location l = player().getLocation();
        boolean landed = body.onGround() || player().isInWater();
        while (!path.isEmpty()) {
            Pos p = path.peekFirst();
            // land first, otherwise several small drops add up to a deadly one
            if (!landed && path.size() > 1 && p.y() < l.getY()) break;
            if (Math.hypot(p.x() + 0.5 - l.getX(), p.z() + 0.5 - l.getZ()) < 0.35 && Math.abs(p.y() - l.getY()) < 1.0) path.pollFirst();
            else break;
        }
        if (path.isEmpty()) {
            stop();
            return true;
        }
        if (tick % 20 == 0) {
            stuck = lastSpot != null && lastSpot.getWorld() == l.getWorld() && lastSpot.distance(l) < 0.4 ? stuck + 1 : 0;
            lastSpot = l;
            if (stuck >= 3) {
                stuck = 0;
                path.clear();
                stop();
                return true;
            }
        }
        Pos p = path.peekFirst();
        double dx = p.x() + 0.5 - l.getX(), dz = p.z() + 0.5 - l.getZ();
        boolean jump = player().isInWater()
            || (body.onGround() && (body.horizontalCollision || (p.y() > l.getY() + 0.6 && Math.hypot(dx, dz) < 1.3)));
        body.face(yaw(dx, dz), 0f);
        boolean edge = p.y() >= here().y() && !player().isInWater() && Navigation.cliff(l.getWorld(), here());
        boolean above = !landed && Math.hypot(dx, dz) < 0.3;
        body.steer(above ? 0f : edge ? 0.5f : 1f, jump, !edge && tick < fleeUntil);
        // sneaking keeps it from stepping over the edge
        body.setShiftKeyDown(edge && !jump);
        return false;
    }

    /** Shuffles to the middle of the block, so the body fits a one block wide hole. */
    private boolean centered(Pos p) {
        Location l = player().getLocation();
        double dx = p.x() + 0.5 - l.getX(), dz = p.z() + 0.5 - l.getZ();
        if (Math.hypot(dx, dz) < 0.15) {
            stop();
            return true;
        }
        body.face(yaw(dx, dz), 0f);
        body.steer(0.25f, false, false);
        return false;
    }

    private void stop() {
        body.steer(0f, player().isInWater(), false);
    }

    private void reset() {
        stopDigging();
        path.clear();
        nextPath = 0;
        prey = null;
        target = null;
        burrow = null;
        leaving = false;
        ledge = null;
        packing = false;
        newcomer = null;
        exit = null;
        look = true;
        away = null;
        stop();
    }

    private Pos ahead(double angle, double distance) {
        Location l = player().getLocation();
        return new Pos((int) Math.floor(l.getX() + Math.cos(angle) * distance), here().y(), (int) Math.floor(l.getZ() + Math.sin(angle) * distance));
    }

    private boolean daylight(Pos p) {
        return player().getWorld().getBlockAt(p.x(), p.y(), p.z()).getLightFromSky() > 7;
    }

    private boolean pathTowards(double angle, double distance, Predicate<Pos> wanted) {
        Pos t = ahead(angle, distance);
        Deque<Pos> found = Navigation.find(player().getWorld(), here(), t,
            p -> Math.hypot(p.x() - t.x(), p.z() - t.z()) <= 2 && wanted.test(p));
        if (found == null || found.isEmpty()) return false;
        path = found;
        return true;
    }

    // --- helpers

    private Player nearestHuman() {
        Player best = null;
        double min = 64;
        for (Player p : player().getWorld().getPlayers()) {
            if (!isHuman(p) || p.isDead() || p.getGameMode() == GameMode.SPECTATOR) continue;
            double d = p.getLocation().distance(player().getLocation());
            if (d < min) {
                best = p;
                min = d;
            }
        }
        return best;
    }

    private static boolean isMeal(ItemStack i) {
        return i.getType().isEdible() && !BAD_FOOD.contains(i.getType());
    }

    private int wood() {
        return count(i -> Tag.LOGS.isTagged(i.getType()));
    }

    private int planks() {
        return count(i -> Tag.PLANKS.isTagged(i.getType()));
    }

    private int stone() {
        return count(COBBLE);
    }

    private int count(Set<Material> types) {
        return count(i -> types.contains(i.getType()));
    }

    private static boolean isPickaxe(ItemStack i) {
        return Tag.ITEMS_PICKAXES.isTagged(i.getType());
    }

    private static boolean isTool(Material m) {
        return Tag.ITEMS_PICKAXES.isTagged(m) || Tag.ITEMS_AXES.isTagged(m) || Tag.ITEMS_SWORDS.isTagged(m) || Tag.ITEMS_SHOVELS.isTagged(m);
    }

    private static boolean isUseful(ItemStack i) {
        Material m = i.getType();
        return Tag.LOGS.isTagged(m) || Tag.PLANKS.isTagged(m) || isMeal(i) || COBBLE.contains(m) || COAL.contains(m) || m == Material.RAW_IRON || m == Material.IRON_INGOT
            || m == Material.LEATHER || m == Material.STRING || m == Material.FEATHER || m == Material.FLINT || m == Material.ARROW
            || m == Material.BOW || m == Material.STICK || m == Material.TORCH || m == Material.CRAFTING_TABLE || m == Material.FURNACE;
    }

    private int meals() {
        return count(Pal::isMeal);
    }

    private int count(Predicate<ItemStack> wanted) {
        int n = 0;
        for (ItemStack i : player().getInventory().getContents()) if (i != null && wanted.test(i)) n += i.getAmount();
        return n;
    }

    private void say(String text) {
        if (tick - lastChat < 600) return;
        lastChat = tick;
        Bukkit.broadcast(line(text));
    }

    private Component line(String text) {
        return Component.text("<" + player().getName() + "> " + text);
    }

    private void showCracks(Block b, float progress) {
        for (Player p : b.getWorld().getPlayers()) {
            if (p != player() && p.getLocation().distance(b.getLocation()) < 32) p.sendBlockDamage(b.getLocation(), Math.min(progress, 1f), player());
        }
    }

    private void lookAt(Location at) {
        Vector v = at.toVector().subtract(eyes().toVector());
        body.face(yaw(v.getX(), v.getZ()), (float) -Math.toDegrees(Math.atan2(v.getY(), Math.hypot(v.getX(), v.getZ()))));
    }

    private static float yaw(double dx, double dz) {
        return (float) Math.toDegrees(Math.atan2(-dx, dz));
    }

    private Location eyes() {
        return player().getEyeLocation();
    }

    private Block feet() {
        Pos p = here();
        return player().getWorld().getBlockAt(p.x(), p.y(), p.z());
    }

    private boolean sameColumn(Pos p) {
        return p.x() == here().x() && p.z() == here().z();
    }

    private Pos here() {
        return pos(player().getLocation());
    }

    private static Location center(Block b) {
        return b.getLocation().add(0.5, 0.5, 0.5);
    }

    private static Pos pos(Location l) {
        // +0.2: on paths and similar blocks the feet are slightly below the full block
        return new Pos(l.getBlockX(), (int) Math.floor(l.getY() + 0.2), l.getBlockZ());
    }
}
