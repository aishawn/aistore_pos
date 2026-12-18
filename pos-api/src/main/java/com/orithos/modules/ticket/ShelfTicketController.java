package com.orithos.modules.ticket;

import com.orithos.common.ApiResult;
import com.orithos.common.BusinessException;
import com.orithos.security.CurrentUser;
import com.orithos.security.PermissionAccess;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

@RestController
@RequestMapping("/api/shelf-tickets")
public class ShelfTicketController {

    private final ShelfTicketMapper mapper;
    private final PermissionAccess permissions;

    public ShelfTicketController(ShelfTicketMapper mapper, PermissionAccess permissions) {
        this.mapper = mapper;
        this.permissions = permissions;
    }

    @GetMapping
    public ApiResult<List<ShelfTicket>> list() {
        permissions.requirePermission("settings.view");
        return ApiResult.ok(mapper.findAll(requireOutlet()));
    }

    @GetMapping("/{id}")
    public ApiResult<ShelfTicket> get(@PathVariable Long id) {
        permissions.requirePermission("settings.view");
        ShelfTicket ticket = mapper.findById(id, requireOutlet());
        if (ticket == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Shelf ticket not found");
        }
        return ApiResult.ok(ticket);
    }

    @PostMapping
    public ApiResult<ShelfTicket> create(@RequestBody ShelfTicket t) {
        mapper.insert(t);
        return ApiResult.ok(t);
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
