package com.orithos.modules.config;

import com.orithos.common.ApiResult;
import com.orithos.security.CurrentUser;
import com.orithos.security.PermissionAccess;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

@RestController
@RequestMapping("/api/statements")
public class StatementController {

    private final StatementMapper mapper;
    private final PermissionAccess permissions;

    public StatementController(StatementMapper mapper, PermissionAccess permissions) {
        this.mapper = mapper;
        this.permissions = permissions;
    }

    @GetMapping
    public ApiResult<List<Statement>> list() {
        Long outletId = requireOutlet();
        List<Statement> all = mapper.findAll(outletId);
        if (all.isEmpty()) {
            Statement statement = new Statement();
            statement.setName("Statement");
            statement.setOutletId(outletId);
            mapper.insert(statement);
            all = mapper.findAll(outletId);
        }
        return ApiResult.ok(all);
    }

    @GetMapping("/{id}")
    public ApiResult<Statement> get(@PathVariable Long id) {
        Statement statement = mapper.findById(id, requireOutlet());
        if (statement == null) throw notFound();
        return ApiResult.ok(statement);
    }

    @PostMapping
    public ApiResult<Statement> create(@RequestBody Statement s) {
        permissions.requirePermission("settings.store");
        Long outletId = requireOutlet();
        s.setId(null);
        s.setOutletId(outletId);
        mapper.insert(s);
        return ApiResult.ok(s);
    }

    @PutMapping("/{id}")
    public ApiResult<Statement> update(@PathVariable Long id, @RequestBody Statement s) {
        permissions.requirePermission("settings.store");
        Long outletId = requireOutlet();
        s.setId(id);
        s.setOutletId(outletId);
        if (mapper.update(s, outletId) != 1) throw notFound();
        return ApiResult.ok(s);
    }

    @DeleteMapping("/{id}")
    public ApiResult<Void> delete(@PathVariable Long id) {
        permissions.requirePermission("settings.store");
        if (mapper.delete(id, requireOutlet()) != 1) throw notFound();
        return ApiResult.ok();
    }

    @PostMapping("/{id}/clone")
    public ApiResult<Statement> clone(@PathVariable Long id) {
        permissions.requirePermission("settings.store");
        Long outletId = requireOutlet();
        Statement s = mapper.findById(id, outletId);
        if (s == null) throw notFound();
        s.setId(null);
        s.setOutletId(outletId);
        s.setName(s.getName() + " (copy)");
        mapper.insert(s);
        return ApiResult.ok(s);
    }

    private Long requireOutlet() {
        Long outletId = CurrentUser.outletId();
        if (outletId == null) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "An outlet is required");
        return outletId;
    }

    private ResponseStatusException notFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "Statement not found");
    }
}
