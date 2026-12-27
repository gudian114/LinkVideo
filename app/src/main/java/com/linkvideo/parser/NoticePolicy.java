package com.linkvideo.parser;

final class NoticePolicy {
    static int migrate(boolean dismissed) { return dismissed ? 1 : 0; }
    static boolean show(boolean enabled, int version, int dismissed) {
        return enabled && version > dismissed;
    }
}
