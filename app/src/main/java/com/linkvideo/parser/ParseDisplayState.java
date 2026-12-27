package com.linkvideo.parser;

final class ParseDisplayState<T> {
    private T current;
    private boolean parsing;
    private boolean revealPending;

    T current() { return current; }
    boolean isParsing() { return parsing; }

    void started() {
        parsing = true;
        revealPending = false;
    }

    void succeeded(T result) {
        // Restoring a previous result does not start a parse.
        revealPending = parsing;
        current = result;
        parsing = false;
    }

    int takeScrollTarget(int scrollY, int height, int cardTop, int cardBottom) {
        if (!revealPending) return scrollY;
        revealPending = false;
        if (cardTop >= scrollY && cardBottom <= scrollY + height) return scrollY;
        return cardTop;
    }

    void failed() { parsing = false; }

    void finished(boolean keepCurrent) {
        if (!keepCurrent) current = null;
        parsing = false;
    }
}
