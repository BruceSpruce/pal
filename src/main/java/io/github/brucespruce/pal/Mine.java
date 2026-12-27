package io.github.brucespruce.pal;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.bukkit.configuration.ConfigurationSection;
import io.github.brucespruce.pal.Navigation.Pos;

/** The night mine: closed shelter on top, spiral stairs down, corridors at the bottom. */
final class Mine {
    /** Good height for iron. */
    static final int LEVEL = 16;
    static final int RADIUS = 40;

    /** Feet position in the shelter the stairs start from; null when there is no mine yet. */
    Pos den;
    /** Side of the shelter the stairs leave through, index in Pal.SIDES. */
    int door;
    /** Where digging goes on, in which direction and how many steps were made in it. */
    Pos end;
    int side, leg;
    /** The bot is down there, the shelter is open towards the stairs. */
    boolean below;
    /** Nothing more to dig: start a new one next night. */
    boolean spent;
    /** Everything it has dug out itself; any other empty block is a cave. */
    final Set<Pos> cells = new HashSet<>();

    void start(Pos at, int firstSide) {
        den = at;
        end = at;
        side = door = firstSide;
        leg = 0;
        spent = false;
    }

    boolean inRange(Pos p) {
        return Math.hypot(p.x() - den.x(), p.z() - den.z()) <= RADIUS;
    }

    void save(ConfigurationSection s) {
        if (den == null) return;
        s.set("den", list(den));
        s.set("end", list(end));
        s.set("state", List.of(door, side, leg));
        s.set("below", below);
        s.set("spent", spent);
        StringBuilder b = new StringBuilder();
        for (Pos p : cells) b.append(p.x()).append(',').append(p.y()).append(',').append(p.z()).append(' ');
        s.set("cells", b.toString().trim());
    }

    void load(ConfigurationSection s) {
        if (s == null || s.getIntegerList("den").size() != 3 || s.getIntegerList("end").size() != 3 || s.getIntegerList("state").size() != 3) return;
        den = pos(s.getIntegerList("den"));
        end = pos(s.getIntegerList("end"));
        List<Integer> state = s.getIntegerList("state");
        door = state.get(0);
        side = state.get(1);
        leg = state.get(2);
        below = s.getBoolean("below");
        spent = s.getBoolean("spent");
        for (String cell : s.getString("cells", "").split(" ")) {
            if (cell.isEmpty()) continue;
            List<Integer> xyz = new ArrayList<>();
            for (String n : cell.split(",")) xyz.add(Integer.parseInt(n));
            cells.add(pos(xyz));
        }
    }

    private static List<Integer> list(Pos p) {
        return List.of(p.x(), p.y(), p.z());
    }

    private static Pos pos(List<Integer> l) {
        return new Pos(l.get(0), l.get(1), l.get(2));
    }
}
