package com.orithos.modules.ai.pricing;

import com.orithos.common.ApiResult;
import com.orithos.common.BusinessException;
import com.orithos.security.CurrentUser;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Server-computed price-review queue consumed by the price suggestions page. */
@RestController
@RequestMapping("/api/products")
public class PriceSuggestionController {
    private final PriceSuggestionService suggestions;

    public PriceSuggestionController(PriceSuggestionService suggestions) {
        this.suggestions = suggestions;
    }

    @GetMapping("/price-suggestions")
    public ApiResult<PriceSuggestionPage> priceSuggestions(
            @RequestParam(defaultValue = "0") int offset,
            @RequestParam(defaultValue = "80") int limit,
            @RequestParam(defaultValue = "0.30") double marginTarget,
            @RequestParam(required = false) String q) {
        Long vendorId = CurrentUser.vendorId();
        Long outletId = CurrentUser.outletId();
        if (vendorId == null || outletId == null) {
            throw new BusinessException(40100, "Authenticated vendor and outlet are required.");
        }
        return ApiResult.ok(suggestions.page(vendorId, outletId, marginTarget, offset, limit, q));
    }
}
