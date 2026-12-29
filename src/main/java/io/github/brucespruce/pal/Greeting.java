package io.github.brucespruce.pal;

import java.util.Comparator;
import java.util.List;

/** Who is new, whom the bot greets first and what it says. No server types, so that it can be tested without a server. */
final class Greeting {
    /** One hour of play time in total; whoever has played that long is not new. */
    static final int NEW_TICKS = 72_000;

    /** A player the bot sees; P is the player type of the caller. */
    record Seen<P>(P player, int playedTicks, boolean greeted, double distance) { }

    private Greeting() { }

    static boolean isNew(int playedTicks, boolean greeted) {
        return !greeted && playedTicks < NEW_TICKS;
    }

    /** The nearest new player, null when there is none. */
    static <P> P nearest(List<Seen<P>> seen) {
        return seen.stream()
            .filter(s -> isNew(s.playedTicks(), s.greeted()))
            .min(Comparator.comparingDouble(Seen::distance))
            .map(Seen::player)
            .orElse(null);
    }

    static String text(String player, String bot) {
        return "Hi " + player + "! I'm " + bot + ", a bot who lives on this server. Nice to meet you!";
    }
}
