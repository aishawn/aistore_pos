package com.orithos.modules.workspace;

import com.orithos.common.BusinessException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;

/**
 * Reversible AI-only preview for outlets whose data already lives in the
 * Orithos native ledger.
 *
 * <p>Unlike {@link PosActivationService}, this never moves the authority
 * epoch: the native ledger stays the single source of truth. The outlet's
 * workspace_mode is flipped so the owner can experience the read-only
 * AI-only workspace against the same data; while it is AI_ONLY the existing
 * write guard disables checkout and other ledger writes. Switching back
 * restores the same authoritative native ledger without touching its data.</p>
 */
@Service
public class WorkspacePreviewSwitchService {
    private static final Logger log = LoggerFactory.getLogger(WorkspacePreviewSwitchService.class);

    private final JdbcTemplate jdbc;
    private final AuthorityEpochService authority;
    private final AiTrialService aiTrial;

    public WorkspacePreviewSwitchService(JdbcTemplate jdbc, AuthorityEpochService authority,
                                         AiTrialService aiTrial) {
        this.jdbc = jdbc;
        this.authority = authority;
        this.aiTrial = aiTrial;
    }

    /**
     * enabled=true enters the AI-only preview; enabled=false returns to
     * Orithos POS. Both directions require the outlet's active authority to
     * be ORITHOS_NATIVE so a real external-POS cutover can never be bypassed.
     */
    @Transactional
    public State setAiOnlyPreview(long vendorId, long outletId, boolean enabled, Long userId) {
        List<String> modes = jdbc.query("""
                SELECT workspace_mode FROM outlet
                 WHERE id = ? AND vendor_id = ? AND deleted_at IS NULL FOR UPDATE
                """, (rs, rowNum) -> rs.getString("workspace_mode"), outletId, vendorId);
        if (modes.isEmpty()) throw new BusinessException(40410, "Outlet not found");
        String currentMode = modes.getFirst();
        AuthorityEpochService.EpochView active = authority.activeForOutlet(vendorId, outletId);
        String authorityKind = active == null ? null : active.kind();
        Plan plan = plan(currentMode, authorityKind, enabled);
        if (plan.error() != null) throw new BusinessException(40900, plan.error());
        if (plan.update()) {
            jdbc.update("UPDATE outlet SET workspace_mode = ? WHERE id = ? AND vendor_id = ?",
                    plan.targetMode(), outletId, vendorId);
            if (plan.enterPreview()) aiTrial.ensureNativePreviewTrial(outletId, vendorId, Instant.now());
            log.info("workspace ai-only preview {} vendorId={} outletId={} byUserId={}",
                    plan.enterPreview() ? "enabled" : "disabled", vendorId, outletId, userId);
        }
        return state(plan.targetMode(), authorityKind);
    }

    /**
     * Pure transition decision, split out for tests. Only an outlet whose
     * active authority is already ORITHOS_NATIVE may use this reversible
     * preview; every external-POS transition stays with PosActivationService.
     */
    static Plan plan(String currentMode, String authorityKind, boolean enabled) {
        boolean nativeAuthority = AuthorityEpochService.ORITHOS_NATIVE.equals(authorityKind);
        if (enabled) {
            if (WorkspaceMode.AI_ONLY.name().equals(currentMode)) {
                return nativeAuthority
                        ? new Plan(false, currentMode, false, null)
                        : new Plan(false, null, false, "This outlet is already AI-only.");
            }
            if (!nativeAuthority) {
                return new Plan(false, null, false,
                        "AI-only preview needs an active Orithos native ledger authority for this outlet.");
            }
            return new Plan(true, WorkspaceMode.AI_ONLY.name(), true, null);
        }
        if (WorkspaceMode.POS_ENABLED.name().equals(currentMode)) {
            return new Plan(false, currentMode, false, null);
        }
        if (!nativeAuthority) {
            return new Plan(false, null, false,
                    "This outlet's existing POS is still the system of record. Use the activation preview to move checkout to Orithos POS.");
        }
        return new Plan(true, WorkspaceMode.POS_ENABLED.name(), false, null);
    }

    private static State state(String mode, String authorityKind) {
        return new State(mode, authorityKind,
                WorkspaceMode.AI_ONLY.name().equals(mode)
                        && AuthorityEpochService.ORITHOS_NATIVE.equals(authorityKind));
    }

    record Plan(boolean update, String targetMode, boolean enterPreview, String error) {}

    public record State(String mode, String authorityKind, boolean aiOnlyPreview) {}
}
