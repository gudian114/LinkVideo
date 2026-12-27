package com.linkvideo.parser;

import org.junit.Test;
import static org.junit.Assert.*;

public class ParseDisplayStateTest {
    @Test public void keepsCurrentResultWhileAnotherParseIsRunning() {
        ParseDisplayState<String> state = new ParseDisplayState<>();
        state.succeeded("旧视频");
        state.started();
        assertTrue(state.isParsing());
        assertEquals("旧视频", state.current());
    }

    @Test public void failedParseKeepsCurrentResult() {
        ParseDisplayState<String> state = new ParseDisplayState<>();
        state.succeeded("旧视频");
        state.started();
        state.failed();
        assertFalse(state.isParsing());
        assertEquals("旧视频", state.current());
    }

    @Test public void successfulParseReplacesCurrentResult() {
        ParseDisplayState<String> state = new ParseDisplayState<>();
        state.succeeded("旧视频");
        state.started();
        state.succeeded("新视频");
        assertFalse(state.isParsing());
        assertEquals("新视频", state.current());
    }

    @Test public void imageNavigationClearsPreviousVideoWhenSaveIsDisabled() {
        ParseDisplayState<String> state = new ParseDisplayState<>();
        state.succeeded("旧视频");
        state.started();

        state.finished(false);

        assertFalse(state.isParsing());
        assertNull(state.current());
    }

    @Test public void imageNavigationKeepsVideoWhenUserChoosesSave() {
        ParseDisplayState<String> state = new ParseDisplayState<>();
        state.succeeded("旧视频");
        state.started();

        state.finished(true);

        assertFalse(state.isParsing());
        assertEquals("旧视频", state.current());
    }

    @Test public void newlyParsedVideoRevealsItsTopOnlyOnce() {
        ParseDisplayState<String> state = new ParseDisplayState<>();
        state.started();
        state.succeeded("视频");
        assertEquals(640, state.takeScrollTarget(80, 560, 640, 1520));
        assertEquals(130, state.takeScrollTarget(130, 560, 640, 1900));
    }

    @Test public void restoredVideoKeepsTheReadersPosition() {
        ParseDisplayState<String> state = new ParseDisplayState<>();
        state.succeeded("恢复的视频");
        assertEquals(180, state.takeScrollTarget(180, 540, 620, 1280));
    }

    @Test public void visibleResultDoesNotJumpWhenCoverGrowsLater() {
        ParseDisplayState<String> state = new ParseDisplayState<>();
        state.started();
        state.succeeded("视频");
        assertEquals(60, state.takeScrollTarget(60, 1040, 440, 1100));
        assertEquals(60, state.takeScrollTarget(60, 1040, 440, 1530));
    }

    @Test public void anotherRequestInvalidatesTheFirstPendingScrollEvenIfItFails() {
        ParseDisplayState<String> state = new ParseDisplayState<>();
        state.started();
        state.succeeded("旧视频");
        state.started();
        state.failed();
        assertEquals(120, state.takeScrollTarget(120, 650, 550, 1230));
    }

    @Test public void imageNavigationDoesNotScrollToRetainedVideo() {
        ParseDisplayState<String> state = new ParseDisplayState<>();
        state.started();
        state.succeeded("旧视频");
        state.started();
        state.finished(true);
        assertEquals(120, state.takeScrollTarget(120, 650, 550, 1230));
    }

    @Test public void reparseCanRevealTheSameVideoAgain() {
        ParseDisplayState<String> state = new ParseDisplayState<>();
        state.started();
        state.succeeded("视频");
        state.takeScrollTarget(0, 720, 530, 1720);
        state.started();
        state.succeeded("视频");
        assertEquals(530, state.takeScrollTarget(0, 720, 530, 1720));
    }
}
