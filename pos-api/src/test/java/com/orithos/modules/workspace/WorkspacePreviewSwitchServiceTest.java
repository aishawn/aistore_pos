package com.orithos.modules.workspace;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WorkspacePreviewSwitchServiceTest {

    @Test
    void nativePosStoreCanEnterAndLeaveTheReversibleAiOnlyPreview() {
        var enter = WorkspacePreviewSwitchService.plan("POS_ENABLED", "ORITHOS_NATIVE", true);
        assertNull(enter.error());
        assertTrue(enter.update());
        assertEquals("AI_ONLY", enter.targetMode());
        assertTrue(enter.enterPreview());

        var leave = WorkspacePreviewSwitchService.plan("AI_ONLY", "ORITHOS_NATIVE", false);
        assertNull(leave.error());
        assertTrue(leave.update());
        assertEquals("POS_ENABLED", leave.targetMode());
        assertFalse(leave.enterPreview());
    }

    @Test
    void aRealExternalPosCutoverCanNeverBeBypassedByThePreviewSwitch() {
        var externalToPos = WorkspacePreviewSwitchService.plan("AI_ONLY", "EXTERNAL_POS", false);
        assertNotNull(externalToPos.error());
        assertFalse(externalToPos.update());
        assertTrue(externalToPos.error().contains("activation preview"));

        var missingAuthorityToPos = WorkspacePreviewSwitchService.plan("AI_ONLY", null, false);
        assertNotNull(missingAuthorityToPos.error());
        assertFalse(missingAuthorityToPos.update());

        var noNativeAuthorityToPreview = WorkspacePreviewSwitchService.plan("POS_ENABLED", null, true);
        assertNotNull(noNativeAuthorityToPreview.error());
        assertFalse(noNativeAuthorityToPreview.update());
        assertTrue(noNativeAuthorityToPreview.error().contains("native ledger authority"));

        var externalPreview = WorkspacePreviewSwitchService.plan("AI_ONLY", "EXTERNAL_POS", true);
        assertNotNull(externalPreview.error());
        assertFalse(externalPreview.update());
    }

    @Test
    void repeatingTheCurrentStateIsANoOp() {
        var alreadyPreviewing = WorkspacePreviewSwitchService.plan("AI_ONLY", "ORITHOS_NATIVE", true);
        assertNull(alreadyPreviewing.error());
        assertFalse(alreadyPreviewing.update());
        assertEquals("AI_ONLY", alreadyPreviewing.targetMode());

        var alreadyPos = WorkspacePreviewSwitchService.plan("POS_ENABLED", "ORITHOS_NATIVE", false);
        assertNull(alreadyPos.error());
        assertFalse(alreadyPos.update());
        assertEquals("POS_ENABLED", alreadyPos.targetMode());
    }
}
