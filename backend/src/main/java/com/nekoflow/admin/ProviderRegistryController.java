package com.nekoflow.admin;

import com.nekoflow.auth.CurrentUser;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** Administração do registro central, sem acoplamento com Player ou Leitor. */
@RestController
@RequestMapping("/api/admin/providers")
public class ProviderRegistryController {
    public record Configuration(Integer editorialPriority, Boolean enabled) {
    }

    private final ProviderRegistryService registry;
    private final AuditLog audit;

    public ProviderRegistryController(ProviderRegistryService registry, AuditLog audit) {
        this.registry = registry;
        this.audit = audit;
    }

    @GetMapping
    public List<Map<String, Object>> list() {
        return registry.list();
    }

    @PutMapping("/{code}")
    public Map<String, Object> configure(@PathVariable String code, @RequestBody Configuration body) {
        if (body.editorialPriority() == null || body.editorialPriority() < 1 || body.editorialPriority() > 1000
                || body.enabled() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Prioridade ou estado inválido.");
        }
        try {
            Map<String, Object> result = registry.configure(code, body.editorialPriority(), body.enabled());
            audit.record(CurrentUser.id(), "CONFIGURAR_PROVEDOR", code,
                    "prioridade=" + body.editorialPriority() + "; enabled=" + body.enabled());
            return result;
        } catch (IllegalArgumentException error) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, error.getMessage(), error);
        } catch (IllegalStateException error) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, error.getMessage(), error);
        }
    }
}
