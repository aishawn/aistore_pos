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
@RequestMapping("/api/ticket-template-pages")
public class TicketTemplatePageController {

    private final TicketTemplatePageMapper mapper;
    private final PermissionAccess permissions;

    public TicketTemplatePageController(TicketTemplatePageMapper mapper, PermissionAccess permissions) {
        this.mapper = mapper;
        this.permissions = permissions;
    }

    @GetMapping
    public ApiResult<List<TicketTemplatePage>> list(@RequestParam(required = false) Long ticketTemplateId) {
        permissions.requirePermission("settings.view");
        return ApiResult.ok(mapper.findAll(requireOutlet(), ticketTemplateId));
    }

    @GetMapping("/{id}")
    public ApiResult<TicketTemplatePage> get(@PathVariable Long id) {
        permissions.requirePermission("settings.view");
        TicketTemplatePage page = mapper.findById(id, requireOutlet());
        if (page == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Ticket template page not found");
        }
        return ApiResult.ok(page);
    }

    @PostMapping
    public ApiResult<TicketTemplatePage> create(@RequestBody TicketTemplatePage p) {
        mapper.insert(p);
        return ApiResult.ok(p);
    }

    @PutMapping("/{id}")
    public ApiResult<TicketTemplatePage> update(@PathVariable Long id, @RequestBody TicketTemplatePage p) {
        p.setId(id);
        mapper.update(p);
        return ApiResult.ok(p);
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
