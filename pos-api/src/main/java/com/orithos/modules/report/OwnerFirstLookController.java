package com.orithos.modules.report;

import com.orithos.common.ApiResult;
import com.orithos.security.CurrentUser;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.Map;

/**
 * Read-only first-value report for an AI-only owner. This is deliberately a
 * small aggregate, not a general-purpose report or an LLM conversation.
 */
@RestController
@RequestMapping("/api/ai")
public class OwnerFirstLookController {
    private final OwnerFirstLookService firstLook;

    public OwnerFirstLookController(OwnerFirstLookService firstLook) {
        this.firstLook = firstLook;
    }

    @GetMapping("/first-look")
    public ApiResult<Map<String, Object>> firstLook() {
        Long outletId = CurrentUser.outletId();
        Long vendorId = CurrentUser.vendorId();
        if (outletId == null || vendorId == null) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "A store outlet is required.");
        }
        return ApiResult.ok(firstLook.firstLook(vendorId, outletId));
    }
}
