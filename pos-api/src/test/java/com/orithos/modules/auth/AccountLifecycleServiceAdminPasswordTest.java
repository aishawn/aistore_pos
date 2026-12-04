package com.orithos.modules.auth;

import com.orithos.common.BusinessException;
import com.orithos.modules.user.UserService;
import com.orithos.modules.user.entity.Role;
import com.orithos.modules.user.entity.User;
import com.orithos.modules.user.mapper.RoleMapper;
import com.orithos.modules.user.mapper.UserMapper;
import com.orithos.security.AccountTokenStore;
import com.orithos.security.AuthUser;
import com.orithos.security.PermissionAccess;
import com.orithos.security.TokenStore;
import com.orithos.tenant.TenantProperties;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Administrator-set staff passwords: authorization scope, temporary flag and session revocation. */
class AccountLifecycleServiceAdminPasswordTest {

    private final UserMapper users = mock(UserMapper.class);
    private final RoleMapper roles = mock(RoleMapper.class);
    private final PasswordEncoder encoder = mock(PasswordEncoder.class);
    private final PermissionAccess access = mock(PermissionAccess.class);
    private final AccountTokenStore accountTokens = mock(AccountTokenStore.class);
    private final TokenStore tokenStore = mock(TokenStore.class);
    private final MailService mailService = mock(MailService.class);
    private final AccountLifecycleService service = new AccountLifecycleService(
            users,
            new UserService(users, roles, encoder),
            roles,
            access,
            accountTokens,
            tokenStore,
            mailService,
            mock(com.orithos.modules.vendor.VendorMapper.class),
            new TenantProperties(),
            "http://localhost:3000");

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void administratorSetsTemporaryPasswordAndRevokesExistingCredentials() {
        asUser(new AuthUser(1L, "admin", true, 1L, 1L));
        User clerk = staff(7L, 30L);
        when(users.findById(7L)).thenReturn(clerk);
        when(encoder.encode("newpassword1")).thenReturn("hash");
        when(users.updatePassword(7L, "hash")).thenReturn(1);
        when(users.update(any(User.class))).thenReturn(1);

        Map<String, Object> result = service.adminSetPassword(7L, "newpassword1", true);

        verify(access).requireUsersManager();
        verify(users).updatePassword(7L, "hash");
        verify(users).update(clerk);
        verify(tokenStore).revokeRefresh(7L);
        verify(accountTokens).revokeForUser(7L, AccountTokenStore.PURPOSE_RESET);
        verify(accountTokens).revokeForUser(7L, AccountTokenStore.PURPOSE_INVITE);
        assertTrue(clerk.getPendingPasswordReset());
        assertEquals(true, result.get("requireChange"));
        assertEquals(true, ((Map<?, ?>) result.get("user")).get("pendingPasswordReset"));
    }

    @Test
    void administratorCanSetAPermanentPassword() {
        asUser(new AuthUser(1L, "admin", true, 1L, 1L));
        User clerk = staff(7L, 30L);
        when(users.findById(7L)).thenReturn(clerk);
        when(encoder.encode("newpassword1")).thenReturn("hash");
        when(users.updatePassword(7L, "hash")).thenReturn(1);

        Map<String, Object> result = service.adminSetPassword(7L, "newpassword1", false);

        verify(users, never()).update(any(User.class));
        verify(tokenStore).revokeRefresh(7L);
        assertFalse(clerk.getPendingPasswordReset());
        assertEquals(false, result.get("requireChange"));
    }

    @Test
    void managerCannotSetAnotherManagersPassword() {
        asUser(new AuthUser(2L, "manager", false, 1L, 1L));
        User manager = staff(8L, 20L);
        when(users.findById(8L)).thenReturn(manager);
        when(roles.findByManagedId("CLERK")).thenReturn(role(30L, "CLERK"));

        BusinessException error = assertThrows(BusinessException.class,
                () -> service.adminSetPassword(8L, "newpassword1", true));

        assertEquals(40300, error.getCode());
        verify(users, never()).updatePassword(any(), anyString());
        verify(tokenStore, never()).revokeRefresh(any());
    }

    @Test
    void managerCannotSetAnAdministratorPassword() {
        asUser(new AuthUser(2L, "manager", false, 1L, 1L));
        User admin = staff(9L, null);
        admin.setIsAdmin(true);
        when(users.findById(9L)).thenReturn(admin);
        when(roles.findByManagedId("CLERK")).thenReturn(role(30L, "CLERK"));

        BusinessException error = assertThrows(BusinessException.class,
                () -> service.adminSetPassword(9L, "newpassword1", true));

        assertEquals(40300, error.getCode());
        verify(users, never()).updatePassword(any(), anyString());
    }

    @Test
    void ownPasswordMustUseTheSelfServiceFlow() {
        asUser(new AuthUser(1L, "admin", true, 1L, 1L));
        User self = staff(1L, 30L);
        when(users.findById(1L)).thenReturn(self);

        BusinessException error = assertThrows(BusinessException.class,
                () -> service.adminSetPassword(1L, "newpassword1", true));

        assertEquals(40001, error.getCode());
        verify(users, never()).updatePassword(any(), anyString());
        verify(tokenStore, never()).revokeRefresh(any());
    }

    @Test
    void weakPasswordIsRejectedBeforeAnythingIsWritten() {
        asUser(new AuthUser(1L, "admin", true, 1L, 1L));
        User clerk = staff(7L, 30L);
        when(users.findById(7L)).thenReturn(clerk);

        BusinessException error = assertThrows(BusinessException.class,
                () -> service.adminSetPassword(7L, "short", true));

        assertEquals(40001, error.getCode());
        verify(users, never()).updatePassword(any(), anyString());
        verify(tokenStore, never()).revokeRefresh(any());
        verify(accountTokens, never()).revokeForUser(any(), anyString());
    }

    private static User staff(Long id, Long roleId) {
        User user = new User();
        user.setId(id);
        user.setName("Casey");
        user.setUsername("casey");
        user.setVendorId(1L);
        user.setOutletId(1L);
        user.setRoleId(roleId);
        user.setIsAdmin(false);
        user.setPendingPasswordReset(false);
        return user;
    }

    private static Role role(Long id, String managedId) {
        Role role = new Role();
        role.setId(id);
        role.setName("Clerk");
        role.setManagedId(managedId);
        return role;
    }

    private static void asUser(AuthUser user) {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(user, null, List.of()));
    }
}
