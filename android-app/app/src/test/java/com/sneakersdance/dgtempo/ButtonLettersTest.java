package com.sneakersdance.dgtempo;

import static org.junit.Assert.*;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** Which PawPrints button is A, B, C in Multiple Choice Trivia (docs fix-plans/5-trivia-mode.md). */
public class ButtonLettersTest {
    private static final List<String> FOUR = Arrays.asList("b1", "b2", "b3", "b4");

    @Test public void defaultIsListOrder() {
        ButtonLetters l = new ButtonLetters();
        assertArrayEquals(new String[]{"b1", "b2", "b3"}, l.resolve(FOUR));
        assertEquals(0, l.letterOf("b1", FOUR)); assertEquals(2, l.letterOf("b3", FOUR));
        assertEquals("a fourth button is not used", -1, l.letterOf("b4", FOUR));
    }

    @Test public void reassignSwapsWithTheOldOwnerOfTheLetter() {
        ButtonLetters l = new ButtonLetters();
        l.assign(ButtonLetters.A, "b3", FOUR);
        assertArrayEquals(new String[]{"b3", "b2", "b1"}, l.resolve(FOUR));
        l.assign(ButtonLetters.B, "b4", FOUR);
        assertArrayEquals(new String[]{"b3", "b4", "b1"}, l.resolve(FOUR));
        assertEquals(-1, l.letterOf("b2", FOUR));
    }

    @Test public void swapAndReset() {
        ButtonLetters l = new ButtonLetters();
        l.swap(0, 2, FOUR);
        assertArrayEquals(new String[]{"b3", "b2", "b1"}, l.resolve(FOUR));
        l.reset();
        assertArrayEquals(new String[]{"b1", "b2", "b3"}, l.resolve(FOUR));
    }

    @Test public void savedPerAddressSurvivesARestart() {
        ButtonLetters l = new ButtonLetters();
        l.assign(ButtonLetters.C, "b1", FOUR);
        ButtonLetters back = ButtonLetters.load(l.save());
        assertArrayEquals(l.resolve(FOUR), back.resolve(FOUR));
        assertArrayEquals(new String[]{"b1", "b2", "b3"}, ButtonLetters.load("").resolve(FOUR));
        assertArrayEquals(new String[]{"b1", "b2", "b3"}, ButtonLetters.load(null).resolve(FOUR));
    }

    @Test public void aSetButtonNotConnectedIsFilledFromTheList() {
        ButtonLetters l = new ButtonLetters();
        l.assign(ButtonLetters.A, "b4", FOUR);                 // b4, b2, b3 (b1 swapped out to... b4's old letter: none)
        List<String> without = Arrays.asList("b1", "b2", "b3");
        String[] r = l.resolve(without);
        assertEquals(3, Arrays.stream(r).distinct().count());
        assertFalse(Arrays.asList(r).contains("b4"));
        assertFalse(Arrays.asList(r).contains(null));
    }

    @Test public void fewerThanThreeMeansOnScreen() {
        ButtonLetters l = new ButtonLetters();
        List<String> two = Arrays.asList("b1", "b2");
        assertFalse(ButtonLetters.buttons(two));
        assertTrue(ButtonLetters.buttons(FOUR));
        assertEquals("no letters from buttons with fewer than three", -1, l.letterOf("b1", two));
        assertFalse(ButtonLetters.buttons(Collections.emptyList()));
    }

    /** A button dropping mid-question: the screen takes over and the waiting question is not counted wrong. */
    @Test public void aDropMidQuestionSwitchesToScreenWithoutAWrongAnswer() {
        List<String> three = Arrays.asList("b1", "b2", "b3"), two = Arrays.asList("b1", "b3");
        assertTrue(ButtonLetters.buttons(three));
        TriviaGame.Config c = new TriviaGame.Config(); c.readAloud = false;
        TriviaGame g = new TriviaGame(new java.util.Random(2));
        int[] n = {0};
        g.start(0, c, () -> n[0]++ < 3 ? new TriviaGame.Q("q" + n[0], "math", "easy", "en", "?", new String[]{"a", "b", "c"}, 0, null) : null);
        g.step(4.5);
        assertFalse(ButtonLetters.buttons(two));                  // dropped
        g.inputChanged(4.5);
        g.step(9.0);
        assertEquals(TriviaGame.ANSWERING, g.phase());
        assertEquals(0, g.answered());
    }

    @Test public void lightColoursAreRedGreenBlue() {
        assertArrayEquals(new int[]{PawProtocol.RED, PawProtocol.GREEN, PawProtocol.BLUE}, ButtonLetters.COLORS);
        assertEquals('B', ButtonLetters.name(1));
    }
}
