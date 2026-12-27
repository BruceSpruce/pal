package io.github.brucespruce.pal;

import java.util.concurrent.ThreadLocalRandom;

/** Picks the next goal. Plain rules for now, Jev will plug in here later. */
interface Planner {
    enum Goal { WOOD, HUNT, VISIT, WANDER, REST, SHELTER, CRAFT, COOK, MINE }

    /** day is false whenever it should hide; meals include the raw ones; raw: anything for the furnace, also iron; needsGear: leather, string or feathers; playerDistance: -1 when nobody is around. */
    record State(int wood, int stone, int meals, int raw, double health, int hunger, double playerDistance, boolean day,
                 boolean canMine, boolean canCraft, boolean canCook, boolean needsGear, boolean needsFlint) { }

    Goal next(State s);

    Planner RULES = s -> {
        double roll = ThreadLocalRandom.current().nextDouble();
        if (!s.day()) return Goal.SHELTER;
        if (s.canCook() && (s.raw() >= 3 || s.hunger() < 14)) return Goal.COOK;
        if (s.meals() == 0 && s.hunger() < 14) return Goal.HUNT;
        if (s.playerDistance() > 24) return Goal.VISIT;
        if (s.health() < 10) return Goal.REST;
        if (s.canCraft()) return Goal.CRAFT;
        if (s.meals() < 4 && roll < 0.3) return Goal.HUNT;
        if (s.wood() < 4 && roll < 0.85) return Goal.WOOD;
        if (s.canMine() && s.stone() < 24 && roll < 0.6) return Goal.MINE;
        if (s.needsGear() && ThreadLocalRandom.current().nextDouble() < 0.25) return Goal.HUNT;
        if (s.canMine() && s.needsFlint() && ThreadLocalRandom.current().nextDouble() < 0.15) return Goal.MINE;
        if (s.wood() < 32 && roll < 0.8) return Goal.WOOD;
        if (s.playerDistance() > 6 && roll < 0.9) return Goal.VISIT;
        return roll < 0.95 ? Goal.WANDER : Goal.REST;
    };
}
