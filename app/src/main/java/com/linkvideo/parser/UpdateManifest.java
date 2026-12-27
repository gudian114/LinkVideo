package com.linkvideo.parser;

final class UpdateManifest {
    private final int schemaVersion;
    private final String packageName;
    private final long versionCode;
    private final String versionName;
    private final int minSdk;
    private final String apkUrl;
    private final long sizeBytes;
    private final String sha256;
    private final String releaseNotes;
    private final String rawJson;

    UpdateManifest(int schemaVersion, String packageName, long versionCode, String versionName,
            int minSdk, String apkUrl, long sizeBytes, String sha256, String releaseNotes,
            String rawJson) {
        this.schemaVersion = schemaVersion;
        this.packageName = packageName;
        this.versionCode = versionCode;
        this.versionName = versionName;
        this.minSdk = minSdk;
        this.apkUrl = apkUrl;
        this.sizeBytes = sizeBytes;
        this.sha256 = sha256;
        this.releaseNotes = releaseNotes;
        this.rawJson = rawJson;
    }

    int schemaVersion() { return schemaVersion; }
    String packageName() { return packageName; }
    long versionCode() { return versionCode; }
    String versionName() { return versionName; }
    int minSdk() { return minSdk; }
    String apkUrl() { return apkUrl; }
    long sizeBytes() { return sizeBytes; }
    String sha256() { return sha256; }
    String releaseNotes() { return releaseNotes; }
    String releaseNotes(java.util.Locale locale) {
        String region = locale.getCountry();
        boolean traditional = "Hant".equals(locale.getScript()) || (locale.getScript().isEmpty()
                && ("TW".equals(region) || "MO".equals(region) || "HK".equals(region)));
        String tag = "en".equals(locale.getLanguage()) ? "en" : traditional ? "zh-Hant" : "zh-Hans";
        try {
            org.json.JSONObject notes = new org.json.JSONObject(rawJson).optJSONObject("releaseNotesI18n");
            Object value = notes == null ? null : notes.opt(tag);
            if (value instanceof String && !((String) value).trim().isEmpty()) return ((String) value).trim();
        } catch (org.json.JSONException ignored) { }
        if (versionCode == 29 && !"en".equals(tag)
                && "3037bdea688618d9c837a48c305ccb06eb8aab9027066c165c283b1465d0a2cb".equalsIgnoreCase(sha256)) {
            return traditional ? "新增啟動公告，說明重新安裝會清除抖音訪客身分，首次解析可能需要驗證。更新了專案說明標題。"
                    : "新增启动公告，说明重新安装会清除抖音访客身份，首次解析可能需要验证。更新了项目说明标题。";
        }
        return releaseNotes;
    }
    String rawJson() { return rawJson; }
}
