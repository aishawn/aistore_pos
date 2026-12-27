package com.orithos.config;

import com.orithos.modules.workspace.WorkspaceMode;
import com.orithos.modules.workspace.WorkspaceService;
import com.orithos.modules.workspace.AiTrialService;
import com.orithos.modules.workspace.AuthorityEpochService;
import com.orithos.security.AuthUser;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class WorkspaceWriteGuardFilterTest {
    private final WorkspaceService workspace = mock(WorkspaceService.class);
    private final AiTrialService aiTrial = mock(AiTrialService.class);
    private final AuthorityEpochService authority = mock(AuthorityEpochService.class);
    private final WorkspaceWriteGuardFilter filter = new WorkspaceWriteGuardFilter(workspace, aiTrial, authority);

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void anAiOnlyOwnerIsRejectedBeforeAnyPosWriteControllerRuns() throws Exception {
        authenticate(9L, 7L);
        when(workspace.modeForOutlet(9L, 7L)).thenReturn(WorkspaceMode.AI_ONLY);
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/sales");
        request.setRequestURI("/api/sales");
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(request, response, chain);

        assertEquals(409, response.getStatus());
        assertTrue(response.getContentAsString().contains("40930"));
        assertTrue(response.getContentAsString().contains("AI-only"));
        assertNull(chain.getRequest(), "denied request must not reach the controller");
    }

    @Test
    void nonLedgerWritesAndReadsStillReachTheControllerInAiOnly() throws Exception {
        authenticate(9L, 7L);
        when(workspace.modeForOutlet(9L, 7L)).thenReturn(WorkspaceMode.AI_ONLY);
        when(aiTrial.describe(9L, 7L)).thenReturn(
                new AiTrialService.TrialView("TRIAL", null, null, null, 10L, true,
                        false, true, "FULL"));

        MockHttpServletRequest allowed = new MockHttpServletRequest("POST", "/api/integrations/connectors/sources/1/sync");
        allowed.setRequestURI("/api/integrations/connectors/sources/1/sync");
        MockHttpServletResponse allowedResponse = new MockHttpServletResponse();
        MockFilterChain allowedChain = new MockFilterChain();
        filter.doFilter(allowed, allowedResponse, allowedChain);
        assertNotNull(allowedChain.getRequest());
        assertEquals(200, allowedResponse.getStatus());

        MockHttpServletRequest read = new MockHttpServletRequest("GET", "/api/sales");
        read.setRequestURI("/api/sales");
        MockHttpServletResponse readResponse = new MockHttpServletResponse();
        MockFilterChain readChain = new MockFilterChain();
        filter.doFilter(read, readResponse, readChain);
        assertNotNull(readChain.getRequest());
    }

    @Test
    void posEnabledStoresAreNeverBlockedByTheWorkspacePolicy() throws Exception {
        authenticate(9L, 7L);
        when(workspace.modeForOutlet(9L, 7L)).thenReturn(WorkspaceMode.POS_ENABLED);
        when(authority.activeForOutlet(7L, 9L)).thenReturn(
                new AuthorityEpochService.EpochView(5L, 7L, 9L, "ORITHOS_NATIVE", null, null, null, "ACTIVE", 2L));
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/sales");
        request.setRequestURI("/api/sales");
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(request, response, chain);

        assertNotNull(chain.getRequest());
        assertEquals(200, response.getStatus());
    }

    @Test
    void posModeWithoutAnActiveNativeAuthorityIsBlockedFromLedgerWritesButCanStillLogout() throws Exception {
        authenticate(9L, 7L);
        when(workspace.modeForOutlet(9L, 7L)).thenReturn(WorkspaceMode.POS_ENABLED);
        when(authority.activeForOutlet(7L, 9L)).thenReturn(null);

        MockHttpServletRequest write = new MockHttpServletRequest("POST", "/api/products");
        write.setRequestURI("/api/products");
        MockHttpServletResponse blocked = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();
        filter.doFilter(write, blocked, chain);
        assertEquals(409, blocked.getStatus());
        assertTrue(blocked.getContentAsString().contains("40931"));
        assertNull(chain.getRequest());

        MockHttpServletRequest logout = new MockHttpServletRequest("POST", "/api/auth/logout");
        logout.setRequestURI("/api/auth/logout");
        MockHttpServletResponse allowed = new MockHttpServletResponse();
        MockFilterChain allowedChain = new MockFilterChain();
        filter.doFilter(logout, allowed, allowedChain);
        assertNotNull(allowedChain.getRequest());
    }

    @Test
    void aiGenerationNeedsAnActiveTrialButHistoryAndFeedbackDoNot() throws Exception {
        authenticate(9L, 7L);
        when(workspace.modeForOutlet(9L, 7L)).thenReturn(WorkspaceMode.AI_ONLY);
        when(aiTrial.describe(9L, 7L)).thenReturn(
                new AiTrialService.TrialView("EXPIRED", null, null, null, 0L, false,
                        false, false, "NONE"));

        MockHttpServletRequest generation = new MockHttpServletRequest("POST", "/api/ai/assistant");
        generation.setRequestURI("/api/ai/assistant");
        MockHttpServletResponse blocked = new MockHttpServletResponse();
        MockFilterChain blockedChain = new MockFilterChain();
        filter.doFilter(generation, blocked, blockedChain);
        assertEquals(402, blocked.getStatus());
        assertTrue(blocked.getContentAsString().contains("40250"));
        assertNull(blockedChain.getRequest());

        MockHttpServletRequest feedback = new MockHttpServletRequest("POST", "/api/ai/decisions/abc/feedback");
        feedback.setRequestURI("/api/ai/decisions/abc/feedback");
        MockHttpServletResponse allowed = new MockHttpServletResponse();
        MockFilterChain allowedChain = new MockFilterChain();
        filter.doFilter(feedback, allowed, allowedChain);
        assertNotNull(allowedChain.getRequest());
    }

    @Test
    void expiredTrialPausesConnectorRefreshAndImportButNotSetupEdits() throws Exception {
        authenticate(9L, 7L);
        when(workspace.modeForOutlet(9L, 7L)).thenReturn(WorkspaceMode.AI_ONLY);
        when(aiTrial.describe(9L, 7L)).thenReturn(
                new AiTrialService.TrialView("EXPIRED", null, null, null, 0L, false,
                        false, false, "NONE"));

        MockHttpServletRequest sync = new MockHttpServletRequest("POST", "/api/integrations/connectors/sources/1/sync");
        sync.setRequestURI("/api/integrations/connectors/sources/1/sync");
        MockHttpServletResponse blocked = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();
        filter.doFilter(sync, blocked, chain);
        assertEquals(402, blocked.getStatus());
        assertNull(chain.getRequest());

        MockHttpServletRequest edit = new MockHttpServletRequest("PUT", "/api/integrations/connectors/sources/1");
        edit.setRequestURI("/api/integrations/connectors/sources/1");
        MockHttpServletResponse editResponse = new MockHttpServletResponse();
        MockFilterChain editChain = new MockFilterChain();
        filter.doFilter(edit, editResponse, editChain);
        assertNotNull(editChain.getRequest());
    }

    @Test
    void aiOnlyVoiceTranscriptionReachesTheControllerWhileTheTrialIsActive() throws Exception {
        authenticate(9L, 7L);
        when(workspace.modeForOutlet(9L, 7L)).thenReturn(WorkspaceMode.AI_ONLY);
        when(aiTrial.describe(9L, 7L)).thenReturn(
                new AiTrialService.TrialView("TRIAL", null, null, null, 10L, true,
                        false, true, "FULL"));

        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/ai/transcribe");
        request.setRequestURI("/api/ai/transcribe");
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(request, response, chain);

        assertNotNull(chain.getRequest());
        assertEquals(200, response.getStatus());
    }

    @Test
    void aiOnlyVoiceTranscriptionIsPausedWhenTheTrialExpired() throws Exception {
        authenticate(9L, 7L);
        when(workspace.modeForOutlet(9L, 7L)).thenReturn(WorkspaceMode.AI_ONLY);
        when(aiTrial.describe(9L, 7L)).thenReturn(
                new AiTrialService.TrialView("EXPIRED", null, null, null, 0L, false,
                        false, false, "NONE"));

        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/ai/transcribe");
        request.setRequestURI("/api/ai/transcribe");
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(request, response, chain);

        assertEquals(402, response.getStatus());
        assertTrue(response.getContentAsString().contains("40250"));
        assertNull(chain.getRequest());
    }

    private void authenticate(long outletId, long vendorId) {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                new AuthUser(5L, "owner", true, outletId, vendorId, "session-a"), null));
    }
}
