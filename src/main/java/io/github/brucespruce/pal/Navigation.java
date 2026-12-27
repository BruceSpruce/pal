package io.github.brucespruce.pal;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.function.Predicate;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.block.Block;

/** Block based A*; loaded chunks only, no digging or placing. */
final class Navigation {
    private static final int LIMIT = 3000;
    private static final int MAX_DROP = 3;

    record Pos(int x, int y, int z) {
        double distance(Pos o) {
            double dx = x - o.x, dy = y - o.y, dz = z - o.z;
            return Math.sqrt(dx * dx + dy * dy + dz * dz);
        }
    }

    private record Entry(Pos p, double f) { }

    private Navigation() { }

    /** Path without the start, empty when already there, null when there is no way. */
    static Deque<Pos> find(World w, Pos start, Pos target, Predicate<Pos> done) {
        Map<Pos, Double> cost = new HashMap<>();
        Map<Pos, Pos> from = new HashMap<>();
        PriorityQueue<Entry> queue = new PriorityQueue<>((a, b) -> Double.compare(a.f, b.f));
        cost.put(start, 0.0);
        queue.add(new Entry(start, start.distance(target)));
        int visited = 0;
        while (!queue.isEmpty() && visited++ < LIMIT) {
            Pos p = queue.poll().p;
            if (done.test(p)) return rebuild(from, p);
            double g = cost.get(p);
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    if (dx == 0 && dz == 0) continue;
                    Pos n = step(w, p, dx, dz);
                    if (n == null) continue;
                    double ng = g + Math.hypot(dx, dz) + Math.abs(n.y - p.y) * 0.5 + (water(w, n) ? 2 : 0) + (cliff(w, n) ? 4 : 0);
                    if (ng < cost.getOrDefault(n, Double.MAX_VALUE)) {
                        cost.put(n, ng);
                        from.put(n, p);
                        queue.add(new Entry(n, ng + n.distance(target)));
                    }
                }
            }
        }
        return null;
    }

    private static Deque<Pos> rebuild(Map<Pos, Pos> from, Pos p) {
        Deque<Pos> path = new ArrayDeque<>();
        while (from.containsKey(p)) {
            path.addFirst(p);
            p = from.get(p);
        }
        return path;
    }

    private static Pos step(World w, Pos p, int dx, int dz) {
        int x = p.x + dx, z = p.z + dz;
        if (!w.isChunkLoaded(x >> 4, z >> 4)) return null;
        if (dx != 0 && dz != 0) {
            // diagonals only on flat ground and without cutting corners
            boolean clear = fits(w, p.x + dx, p.y, p.z) && fits(w, p.x, p.y, p.z + dz);
            return clear && standable(w, x, p.y, z) ? new Pos(x, p.y, z) : null;
        }
        if (standable(w, x, p.y, z)) return new Pos(x, p.y, z);
        if (open(w.getBlockAt(p.x, p.y + 2, p.z)) && standable(w, x, p.y + 1, z)) return new Pos(x, p.y + 1, z);
        if (!fits(w, x, p.y, z)) return null;
        for (int d = 1; d <= MAX_DROP; d++) {
            if (!open(w.getBlockAt(x, p.y - d, z))) return null;
            if (standable(w, x, p.y - d, z)) return new Pos(x, p.y - d, z);
        }
        return null;
    }

    static boolean standable(World w, int x, int y, int z) {
        if (!fits(w, x, y, z)) return false;
        if (w.getBlockAt(x, y, z).getType() == Material.WATER) return true;
        Block below = w.getBlockAt(x, y - 1, z);
        Material m = below.getType();
        return below.isCollidable() && !Tag.FENCES.isTagged(m) && !Tag.WALLS.isTagged(m) && !Tag.FENCE_GATES.isTagged(m)
            && m != Material.MAGMA_BLOCK && m != Material.CACTUS && !Tag.CAMPFIRES.isTagged(m);
    }

    /** A deadly drop right next to it. */
    static boolean cliff(World w, Pos p) {
        for (int side = 0; side < 4; side++) {
            int x = p.x + (side == 0 ? 1 : side == 1 ? -1 : 0), z = p.z + (side == 2 ? 1 : side == 3 ? -1 : 0);
            if (!w.isChunkLoaded(x >> 4, z >> 4)) continue;
            int y = p.y;
            while (y > p.y - 6 && w.getBlockAt(x, y, z).getType().isAir()) y--;
            if (y == p.y - 6) return true;
        }
        return false;
    }

    private static boolean water(World w, Pos p) {
        return w.getBlockAt(p.x, p.y, p.z).getType() == Material.WATER;
    }

    private static boolean fits(World w, int x, int y, int z) {
        return open(w.getBlockAt(x, y, z)) && open(w.getBlockAt(x, y + 1, z));
    }

    private static boolean open(Block b) {
        Material m = b.getType();
        return b.isPassable() && m != Material.LAVA && m != Material.COBWEB && m != Material.POWDER_SNOW
            && m != Material.SWEET_BERRY_BUSH && !Tag.FIRE.isTagged(m);
    }
}
