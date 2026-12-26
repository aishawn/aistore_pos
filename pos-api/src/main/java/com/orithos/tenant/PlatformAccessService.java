package com.orithos.tenant;

import com.orithos.common.BusinessException;
import com.orithos.modules.vendor.Vendor;
import com.orithos.modules.vendor.VendorMapper;
import com.orithos.security.AuthUser;
import com.orithos.security.CurrentUser;
import org.springframework.stereotype.Service;

/**
 * Gates the control plane (app.* / localhost) to an explicit platform-operator membership.
 * Store administration is not sufficient; permissions come from the live platform role.
 */
@Service
public class PlatformAccessService {

    private final TenantProperties tenantProperties;
    private final VendorMapper vendorMapper;
    private final PlatformOperatorService operators;

    public PlatformAccessService(TenantProperties tenantProperties, VendorMapper vendorMapper,
                                 PlatformOperatorService operators) {
        this.tenantProperties = tenantProperties;
        this.vendorMapper = vendorMapper;
        this.operators = operators;
    }

    public boolean isPlatformOperatorVendor(Vendor vendor) {
        if (vendor == null || vendor.getSubdomain() == null) return false;
        return tenantProperties.platformOperatorSlugNormalized()
                .equalsIgnoreCase(vendor.getSubdomain().trim());
    }

    /**
     * Platform access is an explicit membership plus the operator-vendor boundary.
     * Store-admin status alone no longer grants access to the control plane.
     */
    public boolean isPlatformAdmin(Long userId, Long vendorId) {
        if (userId == null || vendorId == null) return false;
        Vendor platform = vendorMapper.findBySubdomain(tenantProperties.platformOperatorSlugNormalized());
        return platform != null && vendorId.equals(platform.getId()) && operators.isActiveMember(userId);
    }

    public Vendor requirePlatformOperatorVendor() {
        Vendor platform = vendorMapper.findBySubdomain(tenantProperties.platformOperatorSlugNormalized());
        if (platform == null) {
            throw new BusinessException(40410, "Platform operator store is not provisioned");
        }
        return platform;
    }

    public void requirePlatformAdmin() {
        requireAnyPlatformRole();
    }

    public PlatformRole requireAnyPlatformRole() {
        TenantHolder.ResolvedTenant tenant = TenantHolder.get();
        if (tenant == null || !tenant.controlPlane()) {
            throw new BusinessException(40300, "Platform admin is only available on the control plane");
        }
        AuthUser user = CurrentUser.get();
        if (user == null || user.apiToken() || !isPlatformAdmin(user.id(), user.vendorId())) {
            throw new BusinessException(40300, "Platform operator access required");
        }
        PlatformRole role = operators.roleFor(user.id());
        if (role == null) {
            throw new BusinessException(40300, "Platform operator access required");
        }
        return role;
    }

    public PlatformRole roleFor(Long userId) {
        return operators.roleFor(userId);
    }

    public PlatformRole requirePermission(String permission) {
        PlatformRole role = requireAnyPlatformRole();
        if (!role.allows(permission)) {
            throw new BusinessException(40300, "Your platform role does not allow this action");
        }
        return role;
    }
}
