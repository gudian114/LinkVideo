package com.linkvideo.parser;

import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import static org.junit.Assert.assertTrue;
import static org.junit.Assert.assertFalse;

public class UpdateUiContractTest {
    @Test public void settingsExposesUpdateEntryAndManifestRegistersUpdateComponents() throws Exception {
        String settings = read("app/src/main/res/layout/activity_settings.xml");
        String manifest = read("app/src/main/AndroidManifest.xml");
        assertTrue(settings.contains("@+id/check_update"));
        assertTrue(manifest.contains("android.permission.REQUEST_INSTALL_PACKAGES"));
        assertTrue(manifest.contains(".UpdateActivity"));
        assertTrue(manifest.contains(".UpdateInstallReceiver"));
    }

    @Test public void updateScreenContainsRequiredStatusAndActions() throws Exception {
        String layout = read("app/src/main/res/layout/activity_update.xml");
        assertTrue(layout.contains("@+id/update_progress"));
        assertTrue(layout.contains("@+id/update_release_notes"));
        assertTrue(layout.contains("@+id/update_primary"));
        assertTrue(layout.contains("@+id/update_secondary"));
    }

    @Test public void installPermissionIsCheckedBeforeInstallAndOnReturn() throws Exception {
        String activity = read("app/src/main/java/com/linkvideo/parser/UpdateActivity.java");
        assertTrue(count(activity, "!getPackageManager().canRequestPackageInstalls()") == 2);
        assertFalse(activity.contains("Build.VERSION.SDK_INT >= 26"));
    }

    @Test public void onlyApkVerificationLoadsTheInstalledSignerSet() throws Exception {
        String base = "app/src/main/java/com/linkvideo/parser/";
        String activity = read(base + "UpdateActivity.java");
        assertTrue(count(activity, "ApkArchiveInspector.currentVersion(this)") == 2);
        assertTrue(count(activity, "ApkArchiveInspector.current(this)") == 1);
        assertTrue(activity.contains("ApkArchiveInspector.inspect(this, apk)"));
        assertTrue(activity.contains("installed.signerDigests()"));
        String inspector = read(base + "ApkArchiveInspector.java");
        assertTrue(inspector.contains("withSigners ? signingFlags() : 0"));
        assertTrue(inspector.contains("withSigners ? signers(info) : Collections.emptySet()"));
    }

    @Test public void updateRootUsesTheWindowBackground() throws Exception {
        String layout = read("app/src/main/res/layout/activity_update.xml");
        String styles = read("app/src/main/res/values/styles.xml");
        assertTrue(styles.contains("name=\"android:windowBackground\">@color/page_background"));
        assertFalse(layout.substring(0, layout.indexOf("<FrameLayout")).contains("android:background="));
    }

    @Test public void updateUsesResourcesForApkRejectionAndInstallerMessages() throws Exception {
        String activity = read("app/src/main/java/com/linkvideo/parser/UpdateActivity.java");
        String receiver = read("app/src/main/java/com/linkvideo/parser/UpdateInstallReceiver.java");
        assertTrue(activity.contains("getString(R.string.update_package_mismatch)"));
        assertTrue(activity.contains("getString(R.string.update_signature_mismatch)"));
        assertTrue(receiver.contains("getString(R.string.update_install_success)"));
        assertTrue(receiver.contains("getString(R.string.update_install_canceled)"));
    }

    @Test public void updateCopyCoversRetrySecurityAndInstallerOutcomes() throws Exception {
        String strings = read("app/src/main/res/values/strings.xml");
        assertTrue(strings.contains("name=\"update_check\""));
        assertTrue(strings.contains("name=\"update_retry\""));
        assertTrue(strings.contains("name=\"update_hash_mismatch\""));
        assertTrue(strings.contains("name=\"update_signature_mismatch\""));
        assertTrue(strings.contains("name=\"update_permission_denied\""));
        assertTrue(strings.contains("name=\"update_install_canceled\""));
    }

    @Test public void installerClosesApkStreamsBeforeCommit() throws Exception {
        String installer = read("app/src/main/java/com/linkvideo/parser/UpdateInstaller.java");
        int sessionTry = installer.indexOf("try (PackageInstaller.Session session");
        int streamTry = installer.indexOf("try (InputStream input", sessionTry);
        int commit = installer.indexOf("session.commit(", streamTry);
        int streamClose = installer.indexOf("\n            }\n", streamTry);
        assertTrue(sessionTry >= 0);
        assertTrue(streamTry > sessionTry);
        assertTrue(streamClose > streamTry);
        assertTrue(commit > streamClose);
    }

    @Test public void activityStagesInstallerOffMainThreadAndCapturesDownloadState() throws Exception {
        String activity = read("app/src/main/java/com/linkvideo/parser/UpdateActivity.java");
        assertTrue(activity.contains("final UpdateManifest operationManifest = manifest;"));
        assertTrue(activity.contains("final CancellationToken operationCancellation = cancellation;"));
        assertTrue(count(activity, "operationCancellation.throwIfCanceled();") >= 4);
        assertTrue(activity.contains("private void commitInstallerAsync()"));
        assertTrue(activity.contains("task = executor.submit(() ->"));
    }

    @Test public void activityReevaluatesPolicyWhenRestoringAndVerifying() throws Exception {
        String activity = read("app/src/main/java/com/linkvideo/parser/UpdateActivity.java");
        assertTrue(count(activity, "evaluatePolicy(") >= 4);
        assertTrue(activity.contains("renderManifestDecision(evaluatePolicy(manifest))"));
        assertTrue(activity.contains("requireAvailablePolicy(expected)"));
    }

    @Test public void terminalInstallOutcomeIsRestoredWithoutAsyncStatusOverwrite() throws Exception {
        String activity = read("app/src/main/java/com/linkvideo/parser/UpdateActivity.java");
        assertTrue(activity.contains("restoreVerifiedDownload(outcome.message())"));
        assertFalse(activity.contains("else if (restoreVerifiedDownload())"));
    }

    private static String read(String relative) throws Exception {
        Path current = Paths.get(System.getProperty("user.dir"));
        Path root = Files.isDirectory(current.resolve("outputs/LinkVideo"))
                ? current.resolve("outputs/LinkVideo") : current;
        return new String(Files.readAllBytes(root.resolve(relative)), StandardCharsets.UTF_8);
    }

    private static int count(String value, String needle) {
        int count = 0;
        int offset = 0;
        while ((offset = value.indexOf(needle, offset)) >= 0) {
            count++;
            offset += needle.length();
        }
        return count;
    }
}
