package com.linkvideo.parser;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class InstallOutcomeTest {
    private static InstallOutcome.Result outcome(int status, String detail) {
        return InstallOutcome.fromStatus(status, detail, "安装成功提示", "安装已取消，当前版本未改变");
    }

    @Test public void mapsSuccess() {
        InstallOutcome.Result result = outcome(0, null);
        assertEquals(InstallOutcome.Kind.SUCCESS, result.kind());
        assertEquals("安装成功提示", result.message());
    }

    @Test public void mapsUserCancellationAndPreservesCurrentVersionMessage() {
        InstallOutcome.Result result = outcome(3, null);
        assertEquals(InstallOutcome.Kind.CANCELED, result.kind());
        assertTrue(result.message().contains("安装已取消"));
        assertTrue(result.message().contains("当前版本未改变"));
    }

    @Test public void mapsFailureWithSafeSystemDetail() {
        InstallOutcome.Result result = outcome(1, "证书冲突");
        assertEquals(InstallOutcome.Kind.FAILED, result.kind());
        assertTrue(result.message().contains("证书冲突"));
        assertTrue(result.message().contains("当前版本未改变"));
    }

    @Test public void omitsBlankSystemDetail() {
        InstallOutcome.Result result = outcome(6, "  ");
        assertEquals("安装失败，当前版本未改变", result.message());
    }
}
