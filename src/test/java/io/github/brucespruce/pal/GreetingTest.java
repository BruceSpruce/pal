package io.github.brucespruce.pal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.brucespruce.pal.Greeting.Seen;
import java.util.List;
import org.junit.jupiter.api.Test;

class GreetingTest {
    @Test
    void newUntilOneHourOfPlayTime() {
        assertTrue(Greeting.isNew(71_999, false));
        assertFalse(Greeting.isNew(72_000, false));
    }

    @Test
    void greetedPlayerIsNotNew() {
        assertFalse(Greeting.isNew(100, true));
    }

    @Test
    void nearestNewPlayerComesFirst() {
        assertEquals("near", Greeting.nearest(List.of(
            new Seen<>("far", 0, false, 40),
            new Seen<>("near", 0, false, 12),
            new Seen<>("middle", 0, false, 25))));
    }

    @Test
    void skipsCloserPlayersWhoAreNotNew() {
        assertEquals("new", Greeting.nearest(List.of(
            new Seen<>("greeted", 100, true, 5),
            new Seen<>("regular", 72_000, false, 8),
            new Seen<>("new", 71_999, false, 30))));
    }

    @Test
    void nobodyToGreet() {
        assertNull(Greeting.nearest(List.<Seen<String>>of()));
        assertNull(Greeting.nearest(List.of(new Seen<>("greeted", 100, true, 5))));
    }

    @Test
    void textNamesPlayerAndBotAndSaysItIsABot() {
        assertEquals("Hi Steve! I'm Jeff, a bot who lives on this server. Nice to meet you!", Greeting.text("Steve", "Jeff"));
        assertEquals("Hi Alex! I'm Betty, a bot who lives on this server. Nice to meet you!", Greeting.text("Alex", "Betty"));
    }
}
