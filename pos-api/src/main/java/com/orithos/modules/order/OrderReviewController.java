package com.orithos.modules.order;

import com.orithos.common.ApiResult;
import com.orithos.common.BusinessException;
import com.orithos.security.CurrentUser;
import com.orithos.security.PermissionAccess;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

@RestController
@RequestMapping("/api/order-reviews")
public class OrderReviewController {

    private final OrderReviewMapper mapper;
    private final PermissionAccess permissions;

    public OrderReviewController(OrderReviewMapper mapper, PermissionAccess permissions) {
        this.mapper = mapper;
        this.permissions = permissions;
    }

    @GetMapping
    public ApiResult<List<OrderReview>> list(@RequestParam(required = false) Long orderId) {
        permissions.requirePermission("stock.purchases");
        return ApiResult.ok(mapper.findAll(requireOutlet(), orderId));
    }

    @GetMapping("/{id}")
    public ApiResult<OrderReview> get(@PathVariable Long id) {
        permissions.requirePermission("stock.purchases");
        OrderReview review = mapper.findById(id, requireOutlet());
        if (review == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Order review not found");
        }
        return ApiResult.ok(review);
    }

    @PostMapping
    public ApiResult<OrderReview> create(@RequestBody OrderReview review) {
        if (review.getStatus() == null) {
            review.setStatus("PENDING");
        }
        mapper.insert(review);
        return ApiResult.ok(review);
    }

    @PutMapping("/{id}")
    public ApiResult<OrderReview> update(@PathVariable Long id, @RequestBody OrderReview review) {
        review.setId(id);
        mapper.update(review);
        return ApiResult.ok(review);
    }

    @DeleteMapping("/{id}")
    public ApiResult<Void> delete(@PathVariable Long id) {
        mapper.delete(id);
        return ApiResult.ok();
    }

    private static Long requireOutlet() {
        Long outletId = CurrentUser.outletId();
        if (outletId == null) {
            throw new BusinessException(40100, "Authenticated outlet is required.");
        }
        return outletId;
    }
}
