package com.orithos.tenant;

import com.orithos.common.BusinessException;
import com.orithos.modules.user.UserService;
import com.orithos.security.AuthUser;
import com.orithos.security.CurrentUser;
import org.springframework.stereotype.Service;

/**
 * Confirms that the signed-in platform operator still knows their own password
 * immediately before a high-impact action. The password is checked in memory only
 * and is never written to the audit trail, logs or response.
 */
@Service
public class PlatformStepUpService {

    private final UserService userService;

    public PlatformStepUpService(UserService userService) {
        this.userService = userService;
    }

    public void requirePassword(String currentPassword) {
        AuthUser actor = CurrentUser.get();
        if (actor == null || actor.apiToken()) {
            throw new BusinessException(40100, "A signed-in platform operator is required");
        }
        if (currentPassword == null || currentPassword.isBlank()) {
            throw new BusinessException(40301, "Confirm your own password to continue");
        }
        try {
            userService.authenticate(actor.vendorId(), actor.username(), currentPassword, true);
        } catch (RuntimeException rejected) {
            throw new BusinessException(40301, "Password confirmation failed. Try again.");
        }
    }
}
