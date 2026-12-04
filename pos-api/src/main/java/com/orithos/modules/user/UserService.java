package com.orithos.modules.user;

import com.orithos.common.BusinessException;
import com.orithos.modules.user.entity.Permission;
import com.orithos.modules.user.entity.Role;
import com.orithos.modules.user.entity.User;
import com.orithos.modules.user.mapper.RoleMapper;
import com.orithos.modules.user.mapper.UserMapper;
import com.orithos.security.CurrentUser;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.nio.charset.StandardCharsets;

@Service
public class UserService {

    private final UserMapper userMapper;
    private final RoleMapper roleMapper;
    private final PasswordEncoder encoder;

    public UserService(UserMapper userMapper, RoleMapper roleMapper, PasswordEncoder encoder) {
        this.userMapper = userMapper;
        this.roleMapper = roleMapper;
        this.encoder = encoder;
    }

    public User authenticate(String username, String rawPassword) {
        User u = userMapper.findByUsername(username);
        if (u == null || !encoder.matches(rawPassword, u.getPasswordHash())) {
            throw new BusinessException(40101, "Invalid username or password");
        }
        return u;
    }

    public User authenticate(Long vendorId, String username, String rawPassword) {
        return authenticate(vendorId, username, rawPassword, true);
    }

    public User authenticate(Long vendorId, String username, String rawPassword, boolean requirePassword) {
        if (vendorId == null) {
            throw new BusinessException(40101, "Invalid username or password");
        }
        User u = userMapper.findByVendorAndUsername(vendorId, username);
        if (u == null || (requirePassword
                && (rawPassword == null || rawPassword.isBlank() || !encoder.matches(rawPassword, u.getPasswordHash())))) {
            throw new BusinessException(40101, "Invalid username or password");
        }
        return u;
    }

    public List<com.orithos.modules.user.mapper.LoginStaffOption> loginOptions(Long vendorId) {
        if (vendorId == null) throw new BusinessException(40100, "Store tenant is required");
        return userMapper.findLoginOptionsByVendor(vendorId);
    }

    public void changePassword(Long userId, String currentPassword, String newPassword) {
        User user = require(userId);
        if (!encoder.matches(currentPassword, user.getPasswordHash())) {
            throw new BusinessException(40105, "Current password is incorrect");
        }
        if (currentPassword.equals(newPassword)) {
            throw new BusinessException(40001, "New password must be different from the current password");
        }
        setPassword(userId, newPassword);
    }

    /** Set a new password (invite / reset / administrator-set flows). Clears pendingPasswordReset. */
    public void setPassword(Long userId, String newPassword) {
        validatePassword(newPassword);
        if (userMapper.updatePassword(userId, encoder.encode(newPassword)) != 1) {
            throw new BusinessException(40400, "User not found");
        }
    }

    /**
     * Password policy shared by signup, invite, reset, self-service change and administrator-set flows.
     * Keeps account creation from accepting a password shorter than the reset flow allows.
     */
    public static void validatePassword(String newPassword) {
        if (newPassword == null || newPassword.length() < 8) {
            throw new BusinessException(40001, "New password must be at least 8 characters");
        }
        if (newPassword.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new BusinessException(40001, "New password must be no more than 72 UTF-8 bytes");
        }
    }

    public User require(Long id) {
        User u = userMapper.findById(id);
        if (u == null) throw new BusinessException(40400, "User not found");
        assertSameVendor(u);
        return u;
    }

    /** Resolve report permissions from the active database record, not an older access-token claim. */
    public List<String> authoritiesForActiveUser(Long id) {
        User user = userMapper.findActiveById(id);
        if (user == null) throw new BusinessException(40100, "Unauthorized");
        return authorities(user);
    }

    /** Authorities = ROLE_<managed|name> + perm:<safeName> for the JWT claim. */
    public List<String> authorities(User u) {
        List<String> result = new ArrayList<>();
        if (Boolean.TRUE.equals(u.getIsAdmin())) {
            result.add("ROLE_ADMIN");
            for (String safeName : StorePermissionCatalog.allSafeNames()) {
                result.add("perm:" + safeName);
            }
            return result;
        }
        if (u.getRoleId() != null) {
            Role role = roleMapper.findById(u.getRoleId());
            if (role != null) {
                String managed = role.getManagedId();
                if (managed != null && !managed.isBlank()) {
                    result.add("ROLE_" + managed.trim().toUpperCase().replace(' ', '_'));
                } else {
                    result.add("ROLE_" + role.getName().toUpperCase().replace(' ', '_'));
                }
                for (Permission p : roleMapper.permissionsOfRole(role.getId())) {
                    if (p.getSafeName() != null && !p.getSafeName().isBlank()) {
                        result.add("perm:" + p.getSafeName());
                    }
                }
            }
        }
        return result;
    }

    public List<User> list() {
        Long vendorId = requireVendorId();
        return userMapper.findAllByVendor(vendorId);
    }

    public User create(User u, String rawPassword) {
        Long vendorId = u.getVendorId() != null ? u.getVendorId() : requireVendorId();
        if (vendorId == null) {
            throw new BusinessException(40100, "Unauthorized");
        }
        validatePassword(rawPassword);
        if (userMapper.findByVendorAndUsername(vendorId, u.getUsername()) != null) {
            throw new BusinessException(40901, "Username already exists");
        }
        u.setVendorId(vendorId);
        u.setPasswordHash(encoder.encode(rawPassword));
        if (u.getDarkMode() == null) u.setDarkMode("default");
        if (u.getIsAdmin() == null) u.setIsAdmin(false);
        if (u.getIsApiUser() == null) u.setIsApiUser(false);
        if (u.getPendingPasswordReset() == null) u.setPendingPasswordReset(false);
        if (u.getOutletId() == null) {
            Long outletId = CurrentUser.outletId();
            if (outletId == null) {
                throw new BusinessException(40001, "Outlet is required");
            }
            u.setOutletId(outletId);
        }
        userMapper.insert(u);
        return u;
    }

    public User update(Long id, User patch) {
        User existing = require(id);
        existing.setName(patch.getName());
        existing.setEmail(patch.getEmail());
        existing.setPhone(patch.getPhone());
        existing.setImage(patch.getImage());
        existing.setRoleId(patch.getRoleId());
        if (patch.getDarkMode() != null) existing.setDarkMode(patch.getDarkMode());
        if (patch.getPendingPasswordReset() != null) {
            existing.setPendingPasswordReset(patch.getPendingPasswordReset());
        }
        userMapper.update(existing);
        return existing;
    }

    /**
     * Platform / lifecycle flows may mark reset flags across vendors.
     * Do not use {@link #require(Long)} here — that asserts the caller's store.
     */
    public void markPendingPasswordReset(Long userId, boolean pending) {
        User existing = userMapper.findById(userId);
        if (existing == null) throw new BusinessException(40400, "User not found");
        existing.setPendingPasswordReset(pending);
        userMapper.update(existing);
    }

    public void delete(Long id) {
        require(id);
        userMapper.softDelete(id);
    }

    public void updateDashboard(Long id, String dashboard) {
        require(id);
        userMapper.updateDashboard(id, dashboard);
    }

    private Long requireVendorId() {
        Long vendorId = CurrentUser.vendorId();
        if (vendorId == null) {
            throw new BusinessException(40100, "Unauthorized");
        }
        return vendorId;
    }

    /**
     * When an authenticated session has a vendor, hide users from other tenants.
     * Unauthenticated token flows (bootstrap / invite / reset peek) skip this check.
     */
    private void assertSameVendor(User u) {
        Long vendorId = CurrentUser.vendorId();
        if (vendorId == null) {
            return;
        }
        if (u.getVendorId() == null || !vendorId.equals(u.getVendorId())) {
            throw new BusinessException(40400, "User not found");
        }
    }
}
