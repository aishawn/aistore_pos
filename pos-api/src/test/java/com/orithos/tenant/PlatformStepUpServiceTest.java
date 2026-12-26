package com.orithos.tenant;

import com.orithos.common.BusinessException;
import com.orithos.modules.user.UserService;
import com.orithos.security.AuthUser;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PlatformStepUpServiceTest {

    private UserService userService;
    private PlatformStepUpService service;

    @BeforeEach
    void setUp() {
        userService = mock(UserService.class);
        service = new PlatformStepUpService(userService);
        AuthUser actor = new AuthUser(101L, "operator", false, 10L, 1L, "sid");
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(actor, null));
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void rejectsMissingPasswordBeforeTouchingAuthentication() {
        BusinessException error = assertThrows(BusinessException.class, () -> service.requirePassword("  "));

        assertEquals(40301, error.getCode());
        verify(userService, never()).authenticate(1L, "operator", "  ", true);
    }

    @Test
    void confirmsTheSignedInOperatorsOwnPassword() {
        service.requirePassword("correct horse battery staple");

        verify(userService).authenticate(1L, "operator", "correct horse battery staple", true);
    }

    @Test
    void turnsAuthenticationFailureIntoGenericReauthenticationError() {
        when(userService.authenticate(1L, "operator", "wrong", true))
                .thenThrow(new BusinessException(40105, "Invalid username or password"));

        BusinessException error = assertThrows(BusinessException.class, () -> service.requirePassword("wrong"));

        assertEquals(40301, error.getCode());
        assertEquals("Password confirmation failed. Try again.", error.getMessage());
    }
}
