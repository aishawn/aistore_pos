package com.orithos.modules.user;

import com.orithos.common.ApiResult;
import com.orithos.common.BusinessException;
import com.orithos.modules.auth.AccountLifecycleService;
import com.orithos.modules.user.entity.Role;
import com.orithos.modules.user.entity.User;
import com.orithos.modules.user.mapper.RoleMapper;
import com.orithos.security.AdminAccess;
import com.orithos.security.AuthUser;
import com.orithos.security.CurrentUser;
import com.orithos.security.PermissionAccess;
import io.swagger.v3.oas.annotations.Operation;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/users")
public class UserController {

    private final UserService userService;
    private final RoleMapper roleMapper;
    private final PermissionAccess permissionAccess;
    private final AccountLifecycleService accountLifecycle;

    public UserController(UserService userService, RoleMapper roleMapper,
                          PermissionAccess permissionAccess,
                          AccountLifecycleService accountLifecycle) {
        this.userService = userService;
        this.roleMapper = roleMapper;
        this.permissionAccess = permissionAccess;
        this.accountLifecycle = accountLifecycle;
    }

    @GetMapping
    public ApiResult<List<User>> list() {
        permissionAccess.requireUsersManager();
        List<User> users = userService.list();
        AuthUser actor = CurrentUser.get();
        if (actor != null && !actor.admin()) {
            Role clerk = roleMapper.findByManagedId(StorePermissionCatalog.MANAGED_CLERK);
            Long clerkId = clerk == null ? null : clerk.getId();
            users = users.stream()
                    .filter(u -> !Boolean.TRUE.equals(u.getIsAdmin()))
                    .filter(u -> clerkId != null && clerkId.equals(u.getRoleId()))
                    .collect(Collectors.toList());
        }
        return ApiResult.ok(users);
    }

    @GetMapping("/{id}")
    public ApiResult<User> get(@PathVariable Long id) {
        permissionAccess.requireUsersManager();
        User user = userService.require(id);
        assertCanManageUser(user);
        return ApiResult.ok(user);
    }

    @Operation(
            summary = "Create users",
            description = "Creates a store user in the caller's store. Accepts either an API token with "
                    + "identity:write or a signed-in store user session (administrator, or a role with "
                    + "settings.users). The store already has an owner before this call: sign-up or "
                    + "provisioning creates it. Sign in as that owner with POST /api/auth/token to get "
                    + "data.accessToken, or have that owner create an API token with identity:write in "
                    + "Settings → Account → Developer & API. A Developer & API token is not needed for "
                    + "the first sign-in.")
    @PostMapping
    public ApiResult<User> create(@RequestBody CreateUserRequest req) {
        permissionAccess.requireUsersManager();
        AuthUser actor = CurrentUser.get();
        boolean actorAdmin = actor != null && actor.admin();
        if (Boolean.TRUE.equals(req.isAdmin()) && !actorAdmin) {
            throw new BusinessException(40300, "Only store administrators can grant administrator access");
        }
        Long roleId = req.roleId();
        Boolean isAdmin = req.isAdmin();
        if (!actorAdmin) {
            Role clerk = roleMapper.findByManagedId(StorePermissionCatalog.MANAGED_CLERK);
            if (clerk == null) throw new BusinessException(50001, "Clerk role is not configured");
            roleId = clerk.getId();
            isAdmin = false;
        }
        User u = new User();
        u.setName(req.name());
        u.setUsername(req.username());
        u.setEmail(req.email());
        u.setRoleId(roleId);
        u.setIsAdmin(Boolean.TRUE.equals(isAdmin));
        u.setVendorId(CurrentUser.vendorId());
        Long outletId = req.outletId() != null ? req.outletId() : CurrentUser.outletId();
        u.setOutletId(outletId);
        return ApiResult.ok(userService.create(u, req.password()));
    }

    @PutMapping("/{id}")
    public ApiResult<User> update(@PathVariable Long id, @RequestBody UpdateUserRequest req) {
        permissionAccess.requireUsersManager();
        User existing = userService.require(id);
        assertCanManageUser(existing);
        Long roleId = req.roleId();
        AuthUser actor = CurrentUser.get();
        if (actor != null && !actor.admin() && roleId != null) {
            Role clerk = roleMapper.findByManagedId(StorePermissionCatalog.MANAGED_CLERK);
            if (clerk == null || !clerk.getId().equals(roleId)) {
                throw new BusinessException(40300, "Store managers can only assign the Clerk role");
            }
        }
        User patch = new User();
        patch.setName(req.name());
        patch.setEmail(req.email());
        patch.setPhone(req.phone());
        patch.setImage(req.image());
        patch.setRoleId(roleId);
        patch.setDarkMode(req.darkMode());
        patch.setPendingPasswordReset(req.pendingPasswordReset());
        return ApiResult.ok(userService.update(id, patch));
    }

    @DeleteMapping("/{id}")
    public ApiResult<Void> delete(@PathVariable Long id) {
        permissionAccess.requireUsersManager();
        User existing = userService.require(id);
        assertCanManageUser(existing);
        if (CurrentUser.get() != null && !CurrentUser.get().admin()) {
            // Managers may soft-delete clerks only (already asserted).
            userService.delete(id);
            return ApiResult.ok();
        }
        AdminAccess.requireAdmin();
        userService.delete(id);
        return ApiResult.ok();
    }

    /**
     * Administrator/manager sets a staff password. Separate from {@link #update} so the password
     * never travels in a profile patch, and so a manager's Clerk-only scope is enforced in one place.
     */
    @PutMapping("/{id}/password")
    public ApiResult<Map<String, Object>> setPassword(@PathVariable Long id, @RequestBody SetUserPasswordRequest req) {
        return ApiResult.ok(accountLifecycle.adminSetPassword(id, req.password(), req.requireChange()));
    }

    @PutMapping("/{id}/dashboard")
    public ApiResult<Void> updateDashboard(@PathVariable Long id, @RequestBody DashboardRequest req) {
        AdminAccess.requireAdmin();
        userService.updateDashboard(id, req.dashboard());
        return ApiResult.ok();
    }

    private void assertCanManageUser(User target) {
        AuthUser actor = CurrentUser.get();
        if (actor == null) throw new BusinessException(40100, "Unauthorized");
        if (actor.admin()) return;
        if (Boolean.TRUE.equals(target.getIsAdmin())) {
            throw new BusinessException(40300, "Store managers cannot manage administrator accounts");
        }
        Role clerk = roleMapper.findByManagedId(StorePermissionCatalog.MANAGED_CLERK);
        if (clerk == null || target.getRoleId() == null || !clerk.getId().equals(target.getRoleId())) {
            throw new BusinessException(40300, "Store managers can only manage Clerk staff");
        }
    }

    public record CreateUserRequest(
            @io.swagger.v3.oas.annotations.media.Schema(description = "Display name.")
            String name,
            @io.swagger.v3.oas.annotations.media.Schema(description = "Login username.", example = "clerk")
            String username,
            @io.swagger.v3.oas.annotations.media.Schema(description = "Initial password.")
            String password,
            @io.swagger.v3.oas.annotations.media.Schema(description = "Email address.", example = "clerk@example.com")
            String email,
            @io.swagger.v3.oas.annotations.media.Schema(description = "Assigned role identifier.", example = "3")
            Long roleId,
            @io.swagger.v3.oas.annotations.media.Schema(description = "Whether the user is a store administrator.",
                    example = "false")
            Boolean isAdmin,
            @io.swagger.v3.oas.annotations.media.Schema(description = "Outlet identifier for the user.", example = "1")
            Long outletId) {}

    public record DashboardRequest(
            @io.swagger.v3.oas.annotations.media.Schema(description = "Dashboard identifier.", example = "sales")
            String dashboard) {}

    public record SetUserPasswordRequest(
            @io.swagger.v3.oas.annotations.media.Schema(description = "New password.")
            String password,
            @io.swagger.v3.oas.annotations.media.Schema(description = "Whether the user must change the password.",
                    example = "true")
            Boolean requireChange) {}

    public record UpdateUserRequest(
            @io.swagger.v3.oas.annotations.media.Schema(description = "Display name.")
            String name,
            @io.swagger.v3.oas.annotations.media.Schema(description = "Email address.", example = "user@example.com")
            String email,
            @io.swagger.v3.oas.annotations.media.Schema(description = "Phone number.")
            String phone,
            @io.swagger.v3.oas.annotations.media.Schema(description = "Avatar or profile image URL.")
            String image,
            @io.swagger.v3.oas.annotations.media.Schema(description = "Assigned role identifier.", example = "2")
            Long roleId,
            @io.swagger.v3.oas.annotations.media.Schema(description = "Theme preference, such as dark, light or system.",
                    example = "system")
            String darkMode,
            @io.swagger.v3.oas.annotations.media.Schema(description = "Whether a password reset is pending.",
                    example = "false")
            Boolean pendingPasswordReset) {}
}
