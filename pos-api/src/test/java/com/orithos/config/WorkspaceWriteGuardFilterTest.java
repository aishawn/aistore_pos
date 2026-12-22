package com.orithos.config;

import com.orithos.modules.workspace.WorkspaceMode;
import com.orithos.modules.workspace.WorkspaceService;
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
    private final WorkspaceWriteGuardFilter filter = new WorkspaceWriteGuardFilter(workspace);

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
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/sales");
        request.setRequestURI("/api/sales");
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(request, response, chain);

        assertNotNull(chain.getRequest());
        assertEquals(200, response.getStatus());
    }

    private void authenticate(long outletId, long vendorId) {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                new AuthUser(5L, "owner", true, outletId, vendorId, "session-a"), null));
    }
}
