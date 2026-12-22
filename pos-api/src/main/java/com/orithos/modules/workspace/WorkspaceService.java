package com.orithos.modules.workspace;

import com.orithos.modules.register.OutletMapper;
import com.orithos.security.AuthUser;
import com.orithos.security.CurrentUser;
import org.springframework.stereotype.Service;

/** Resolves the active outlet's workspace mode from the database on every request. */
@Service
public class WorkspaceService {
    private final OutletMapper outletMapper;

    public WorkspaceService(OutletMapper outletMapper) {
        this.outletMapper = outletMapper;
    }

    public WorkspaceMode currentMode() {
        AuthUser user = CurrentUser.get();
        if (user == null) return WorkspaceMode.POS_ENABLED;
        return modeForOutlet(user.outletId(), user.vendorId());
    }

    public WorkspaceMode modeForOutlet(Long outletId, Long vendorId) {
        if (outletId == null || vendorId == null) return WorkspaceMode.POS_ENABLED;
        return WorkspaceMode.parse(outletMapper.findWorkspaceMode(outletId, vendorId));
    }

    public boolean isAiOnly() {
        return currentMode() == WorkspaceMode.AI_ONLY;
    }
}
