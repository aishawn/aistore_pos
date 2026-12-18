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
@RequestMapping("/api/ticket-templates")
public class TicketTemplateController {

    private final TicketTemplateMapper mapper;
    private final PermissionAccess permissions;

    public TicketTemplateController(TicketTemplateMapper mapper, PermissionAccess permissions) {
        this.mapper = mapper;
        this.permissions = permissions;
    }

    @GetMapping
    public ApiResult<List<TicketTemplate>> list() {
        permissions.requirePermission("settings.view");
        return ApiResult.ok(mapper.findAll(requireOutlet()));
    }

    @GetMapping("/{id}")
    public ApiResult<TicketTemplate> get(@PathVariable Long id) {
        permissions.requirePermission("settings.view");
        TicketTemplate template = mapper.findById(id, requireOutlet());
        if (template == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Ticket template not found");
        }
        return ApiResult.ok(template);
    }

    @PostMapping
    public ApiResult<TicketTemplate> create(@RequestBody TicketTemplate t) {
        permissions.requirePermission("settings.store");
        t.setId(null);
        t.setOutletId(requireOutlet());
        mapper.insert(t);
        return ApiResult.ok(t);
    }

    @PutMapping("/{id}")
    public ApiResult<TicketTemplate> update(@PathVariable Long id, @RequestBody TicketTemplate t) {
        permissions.requirePermission("settings.store");
        t.setId(id);
        t.setOutletId(requireOutlet());
        if (mapper.update(t) != 1) {
            throw notFound();
        }
        return ApiResult.ok(t);
    }

    @DeleteMapping("/{id}")
    public ApiResult<Void> delete(@PathVariable Long id) {
        permissions.requirePermission("settings.store");
        if (mapper.delete(id, requireOutlet()) != 1) {
            throw notFound();
        }
        return ApiResult.ok();
    }

    @PostMapping("/{id}/clone")
    public ApiResult<TicketTemplate> clone(@PathVariable Long id) {
        permissions.requirePermission("settings.store");
        Long outletId = requireOutlet();
        TicketTemplate source = mapper.findById(id, outletId);
        if (source == null) {
            throw notFound();
        }
        source.setId(null);
        source.setOutletId(outletId);
        source.setName(source.getName() + " (copy)");
        mapper.insert(source);
        return ApiResult.ok(source);
    }

    private static Long requireOutlet() {
        Long outletId = CurrentUser.outletId();
        if (outletId == null) {
            throw new BusinessException(40100, "Authenticated outlet is required.");
        }
        return outletId;
    }

    private static ResponseStatusException notFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "Ticket template not found");
    }
}
