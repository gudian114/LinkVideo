package com.linkvideo.parser;

import static org.junit.Assert.*;
import org.junit.Test;

public class PageMotionTest {
    @Test public void swipesAreClampedAtBothEnds() {
        assertEquals(0f, PageMotion.drag(0, 200, 390), 0);
        assertEquals(3f, PageMotion.drag(3, -200, 390), 0);
        assertEquals(1.5f, PageMotion.drag(1, -195, 390), .001f);
        assertEquals(0f, PageMotion.drag(1, 900, 390), 0);
    }

    @Test public void smallDragsReturnAndQuickFlicksAdvanceOnce() {
        assertEquals(1, PageMotion.destination(1, -55, 390, 400));
        assertEquals(2, PageMotion.destination(1, -55, 390, 100));
        assertEquals(0, PageMotion.destination(1, 150, 390, 500));
        assertEquals(0, PageMotion.destination(0, 400, 390, 100));
        assertEquals(3, PageMotion.destination(3, -400, 390, 100));
    }

    @Test public void indicatorArrivesBeforeGlintFades() {
        assertEquals(308, PageMotion.duration(1));
        assertEquals(344, PageMotion.duration(3));
        assertTrue(PageMotion.duration(.4f) < PageMotion.duration(1));
        assertTrue(PageMotion.GLINT_MS > PageMotion.duration(3));
    }

    @Test public void stretchIsBoundedAndReversible() {
        assertEquals(1f, PageMotion.stretch(0, 800, true), 0);
        assertEquals(1f, PageMotion.stretch(10, 0, true), 0);
        assertTrue(PageMotion.stretch(80, 800, false) > 1f);
        assertTrue(PageMotion.stretch(80, 800, false) < PageMotion.stretch(180, 800, false));
        assertTrue(PageMotion.stretch(5000, 800, false) <= 1.05f);
        assertTrue(PageMotion.stretch(-5000, 800, true) <= 1.013f);
    }

    @Test public void explicitAddRespectsTenCardsAndKeepsInput() {
        BatchState batch = new BatchState();
        batch.entry(0).input = "first draft";
        for (int i = 1; i < 10; i++) assertTrue(batch.append());
        assertFalse(batch.canAppend());
        assertFalse(batch.append());
        assertEquals(10, batch.size());
        assertEquals("first draft", batch.entry(0).input);
    }
}
