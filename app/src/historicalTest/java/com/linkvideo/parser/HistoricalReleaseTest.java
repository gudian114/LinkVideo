package com.linkvideo.parser;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import org.junit.Test;
import static org.junit.Assert.*;

// Run separately from the project root with the archived v0.29 package and scripts.
public class HistoricalReleaseTest {
    @Test public void v029ReleaseManifestMatchesBuiltApk() throws Exception {
        Path root = Paths.get(System.getProperty("user.dir")).getParent().resolve("v0.29");
        UpdateManifest manifest = UpdateManifestParser.parse(new String(Files.readAllBytes(
                root.resolve("latest.json")), StandardCharsets.UTF_8));
        Path apk = root.resolve("LinkVideo-v0.29.apk");
        assertTrue(manifest.versionCode() == 29);
        assertTrue(manifest.sizeBytes() == Files.size(apk));
        assertTrue(Sha256Verifier.matches(apk.toFile(), manifest.sha256()));
    }

    @Test public void releaseScriptsDoNotRejectLegitimateCancellationTokenSource() throws Exception {
        String packageScript = readFromTaskRoot("work/package-linkvideo-v0.29.ps1");
        String verifyScript = readFromTaskRoot("work/verify-linkvideo-v0.29-archive.ps1");
        String broadRule = "(keystore|local\\.properties|token|password)";
        assertFalse(packageScript.contains(broadRule));
        assertFalse(verifyScript.contains(broadRule));
        assertTrue(packageScript.contains("$sensitiveFilePattern"));
        assertTrue(verifyScript.contains("$sensitiveFilePattern"));
    }

    private static String readFromTaskRoot(String relative) throws Exception {
        Path current = Paths.get(System.getProperty("user.dir"));
        Path root = current.getParent();
        return new String(Files.readAllBytes(root.resolve(relative)), StandardCharsets.UTF_8);
    }
}
