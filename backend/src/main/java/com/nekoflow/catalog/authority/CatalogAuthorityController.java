package com.nekoflow.catalog.authority;

import com.nekoflow.auth.CurrentUser;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** Administração explícita dos overrides editoriais por campo. */
@RestController
@RequestMapping("/api/admin/catalog/authority")
public class CatalogAuthorityController {
    private final CatalogAuthorityService authority;

    public CatalogAuthorityController(CatalogAuthorityService authority) {
        this.authority = authority;
    }

    public record LockBody(String reason) {}

    @GetMapping("/locks")
    public List<Map<String, Object>> locks(@RequestParam(defaultValue = "") String entityType,
                                           @RequestParam(defaultValue = "") String entityId) {
        return authority.locks(entityType, entityId);
    }

    @PutMapping("/locks/{entityType}/{entityId}/{field}")
    public Map<String, Object> lock(@PathVariable String entityType, @PathVariable String entityId,
                                    @PathVariable String field, @RequestBody LockBody body) {
        try {
            var entity = CatalogAuthorityPolicy.Entity.valueOf(entityType.toUpperCase());
            authority.lock(entity, entityId, field, CurrentUser.id(), body == null ? null : body.reason());
            return Map.of("locked", true, "entityType", entity.name(), "entityId", entityId, "field", field);
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage());
        }
    }

    @DeleteMapping("/locks/{entityType}/{entityId}/{field}")
    public Map<String, Object> unlock(@PathVariable String entityType, @PathVariable String entityId,
                                      @PathVariable String field) {
        try {
            var entity = CatalogAuthorityPolicy.Entity.valueOf(entityType.toUpperCase());
            return Map.of("unlocked", authority.unlock(entity, entityId, field, CurrentUser.id()));
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage());
        }
    }
}
