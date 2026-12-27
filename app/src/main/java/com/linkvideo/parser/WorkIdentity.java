package com.linkvideo.parser;

import java.net.URI;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class WorkIdentity {
    private static final Pattern DOUYIN = Pattern.compile("^/(?:share/)?(?:video|note|slides)/(\\d+)/?$");
    private static final Pattern KUAISHOU = Pattern.compile("^/(?:short-video|photo|fw/long-video)/([^/]+)/?$");
    private static final Pattern BILI = Pattern.compile("^/video/(BV[0-9A-Za-z]{10}|av\\d+)/?$", Pattern.CASE_INSENSITIVE);

    private WorkIdentity() { }

    private static String query(URI uri, String key) {
        if (uri.getRawQuery() == null) return "";
        for (String part : uri.getRawQuery().split("&")) {
            if (part.startsWith(key + "=")) return part.substring(key.length() + 1);
        }
        return "";
    }

    static String link(String text) throws Exception {
        LinkInput input = LinkInput.parse(text);
        URI uri = new URI(input.url);
        String path = uri.getRawPath();
        if ("抖音".equals(input.platform)) {
            Matcher m = DOUYIN.matcher(path);
            String id = m.matches() ? m.group(1) : query(uri, "modal_id");
            if (id.isEmpty()) id = query(uri, "aweme_id");
            if (id.matches("\\d+")) return "抖音:" + id;
        } else if ("快手".equals(input.platform)) {
            Matcher m = KUAISHOU.matcher(path);
            String id = m.matches() ? m.group(1) : query(uri, "photoId");
            if (!id.isEmpty()) return "快手:" + id;
        } else {
            Matcher m = BILI.matcher(path);
            String part = query(uri, "p");
            if (m.matches() && (part.isEmpty() || part.matches("[1-9]\\d*"))) {
                return "哔哩哔哩:" + m.group(1) + ":p" + (part.isEmpty() ? "1" : part);
            }
        }
        StringBuilder result = new StringBuilder(uri.getRawAuthority().toLowerCase(Locale.ROOT)).append(path);
        if (uri.getRawQuery() != null) {
            char separator = '?';
            for (String param : uri.getRawQuery().split("&")) {
                if (param.isEmpty() || param.matches("(?i)(utm_[^=]*|spm_id_from|vd_source|share_source)=.*")) continue;
                result.append(separator).append(param);
                separator = '&';
            }
        }
        return result.toString();
    }

    static String key(ParsedResult result) {
        String id = result instanceof VideoResult ? ((VideoResult) result).workId : ((ImagePostResult) result).workId;
        return result.platform() + ":" + (id == null || id.isEmpty() ? result.sourceUrl() : id);
    }

    static boolean same(ParsedResult old, ParsedResult fresh) {
        if (fresh == null || old.kind() != fresh.kind() || !old.platform().equals(fresh.platform())) return false;
        String id = old instanceof VideoResult ? ((VideoResult) old).workId : ((ImagePostResult) old).workId;
        if (id == null || id.isEmpty()) return !old.sourceUrl().isEmpty() && old.sourceUrl().equals(fresh.sourceUrl());
        return key(old).equals(key(fresh));
    }
}
