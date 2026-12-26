package com.orithos.tenant;

import com.orithos.common.BusinessException;
import com.orithos.modules.auth.AccountLifecycleService;
import com.orithos.modules.auth.MailService;
import com.orithos.modules.user.UserService;
import com.orithos.modules.user.entity.User;
import com.orithos.modules.user.mapper.UserMapper;
import com.orithos.modules.vendor.Vendor;
import com.orithos.modules.vendor.VendorMapper;
import com.orithos.security.TokenStore;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PlatformPeopleControllerTest {

    private PlatformAccessService access;
    private PlatformAdminAuditService audit;
    private VendorMapper vendorMapper;
    private UserMapper userMapper;
    private AccountLifecycleService lifecycle;
    private UserService userService;
    private TokenStore tokenStore;
    private MailService mailService;
    private PlatformPeopleController controller;

    @BeforeEach
    void setUp() {
        access = mock(PlatformAccessService.class);
        audit = mock(PlatformAdminAuditService.class);
        vendorMapper = mock(VendorMapper.class);
        userMapper = mock(UserMapper.class);
        lifecycle = mock(AccountLifecycleService.class);
        userService = mock(UserService.class);
        tokenStore = mock(TokenStore.class);
        mailService = mock(MailService.class);
        controller = new PlatformPeopleController(access, audit, vendorMapper, userMapper,
                lifecycle, userService, tokenStore, mailService);
        when(audit.begin(any(), anyString(), anyString(), anyString(), anyString(), any())).thenReturn("event-1");
    }

    @Test
    void resetResponseNeverContainsTheResetLink() {
        Vendor store = vendor(2L, "acme");
        User staff = user(5L, 2L, "owner@example.com");
        when(vendorMapper.findById(2L)).thenReturn(store);
        when(userMapper.findById(5L)).thenReturn(staff);
        when(mailService.isConfigured()).thenReturn(true);
        when(lifecycle.issuePlatformResetForUser(2L, 5L)).thenReturn(Map.of(
                "resetUrl", "https://acme.example/reset-password?token=secret",
                "emailSent", true));

        var result = controller.sendPasswordReset(2L, 5L,
                new PlatformPeopleController.ReasonBody("Owner confirmed by phone call", "SUP-1"));

        assertFalse(result.data().containsKey("resetUrl"));
        assertEquals(true, result.data().get("emailSent"));
        assertFalse(result.data().toString().contains("secret"));
    }

    @Test
    void resetDoesNotIssueWhenEmailIsMissing() {
        Vendor store = vendor(2L, "acme");
        User staff = user(5L, 2L, "  ");
        when(vendorMapper.findById(2L)).thenReturn(store);
        when(userMapper.findById(5L)).thenReturn(staff);

        BusinessException error = assertThrows(BusinessException.class, () ->
                controller.sendPasswordReset(2L, 5L,
                        new PlatformPeopleController.ReasonBody("Owner confirmed by phone call", null)));

        assertEquals(40911, error.getCode());
        verify(lifecycle, never()).issuePlatformResetForUser(any(), any());
    }

    @Test
    void cannotResetAStaffMemberFromAnotherStore() {
        Vendor store = vendor(2L, "acme");
        User foreign = user(5L, 3L, "other@example.com");
        when(vendorMapper.findById(2L)).thenReturn(store);
        when(userMapper.findById(5L)).thenReturn(foreign);

        BusinessException error = assertThrows(BusinessException.class, () ->
                controller.sendPasswordReset(2L, 5L,
                        new PlatformPeopleController.ReasonBody("Owner confirmed by phone call", null)));

        assertEquals(40412, error.getCode());
        verify(lifecycle, never()).issuePlatformResetForUser(any(), any());
    }

    @Test
    void revokingSessionsInvalidatesAllRefreshTokens() {
        Vendor store = vendor(2L, "acme");
        User staff = user(5L, 2L, "owner@example.com");
        when(vendorMapper.findById(2L)).thenReturn(store);
        when(userMapper.findById(5L)).thenReturn(staff);

        var result = controller.revokeSessions(2L, 5L,
                new PlatformPeopleController.ReasonBody("Lost phone reported", "SUP-2"));

        assertEquals(true, result.data().get("revoked"));
        verify(tokenStore).revokeRefresh(5L);
    }

    @Test
    void listingRemovesApiUsersFromStaffDirectory() {
        Vendor store = vendor(2L, "acme");
        User owner = user(5L, 2L, "owner@example.com");
        owner.setIsAdmin(true);
        User api = user(6L, 2L, "api@example.com");
        api.setIsApiUser(true);
        when(vendorMapper.findById(2L)).thenReturn(store);
        when(userMapper.findAllByVendor(2L)).thenReturn(List.of(api, owner));
        when(mailService.isConfigured()).thenReturn(false);

        var result = controller.list(2L, null);

        assertEquals(1, result.data().get("total"));
        assertTrue(result.data().toString().contains("owner@example.com"));
        assertFalse(result.data().toString().contains("api@example.com"));
    }

    private static Vendor vendor(Long id, String subdomain) {
        Vendor vendor = new Vendor();
        vendor.setId(id);
        vendor.setName("Acme");
        vendor.setSubdomain(subdomain);
        vendor.setStatus("active");
        return vendor;
    }

    private static User user(Long id, Long vendorId, String email) {
        User user = new User();
        user.setId(id);
        user.setVendorId(vendorId);
        user.setUsername("owner");
        user.setName("Owner");
        user.setEmail(email);
        user.setOutletId(1L);
        user.setIsApiUser(false);
        return user;
    }
}
