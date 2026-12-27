package com.linkvideo.parser;

final class PageMotion {
    static final int COUNT = 4;
    static final int GLINT_MS = 660;
    static final int REBOUND_MS = 380;

    static float drag(int page, float dx, int width) {
        float distance = Math.max(-1f, Math.min(1f, dx / Math.max(1, width)));
        return Math.min(COUNT - 1, Math.max(0f, page - distance));
    }

    static int destination(int page, float dx, int width, long elapsed) {
        float offset = drag(page, dx, width);
        float threshold = elapsed < 210 ? .09f : .25f;
        return Math.abs(offset - page) > threshold ? page + (offset > page ? 1 : -1) : page;
    }

    static long duration(float distance) {
        return distance > 1.1f ? 344 : Math.max(130, Math.round(308 * Math.sqrt(distance)));
    }

    static float stretch(float pixels, int height, boolean shortPage) {
        if (height <= 0) return 1;
        float limit = pixels < 0 && shortPage ? Math.min(.05f, 10f / height) : .05f;
        return 1f + limit * (1f - (float) Math.exp(-Math.abs(pixels) / (.16f * height)));
    }
}
