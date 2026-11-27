package com.nekoflow.catalog.authority;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Auditoria independente: uma recusa sobrevive ao rollback da mutação que a originou. */
@Service
public class CatalogAuthorityAuditService {
    private final JdbcClient jdbc;
    private final ObjectMapper mapper;

    public CatalogAuthorityAuditService(JdbcClient jdbc, ObjectMapper mapper) {
        this.jdbc = jdbc;
        this.mapper = mapper;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void blocked(Long actorId, Long workId, CatalogAuthorityPolicy.Actor actor,
                        CatalogAuthorityPolicy.Entity entity, String entityId, String field,
                        CatalogAuthorityPolicy.Decision decision) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("actor", actor.name());
        data.put("entityType", entity.name());
        data.put("entityId", entityId);
        data.put("field", field);
        data.put("decision", decision.name());
        jdbc.sql("""
                INSERT INTO catalog_audit_event(actor_id,work_id,action,after_data)
                VALUES (?,?, 'CATALOG_CHANGE_BLOCKED', CAST(? AS jsonb))
                """).params(actorId, workId, json(data)).update();
    }

    private String json(Object value) {
        try {
            return mapper.writeValueAsString(value);
        } catch (Exception e) {
            throw new IllegalStateException("Não foi possível serializar a auditoria de autoridade", e);
        }
    }
}
