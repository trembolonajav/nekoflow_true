package com.nekoflow.admin;

import java.sql.Array;
import java.sql.SQLException;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Fonte única das capacidades, idiomas, governança e prioridade dos provedores. */
@Service
public class ProviderRegistryService {
    private static final Set<String> VISIBLE = Set.of("anilist", "sushi-animes", "mangalivre", "hianime");
    private static final Set<String> ACTIVE = Set.of("anilist", "sushi-animes", "mangalivre");
    public record Definition(String code, String name, String role, String category, String integration,
                             String authorizationStatus, List<String> capabilities, List<String> languages,
                             int editorialPriority, boolean enabled, boolean healthCheckEnabled, String endpoint) {
    }

    private final JdbcClient jdbc;

    public ProviderRegistryService(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public List<Definition> healthDefinitions() {
        return jdbc.sql("""
                SELECT code,name,role_description,category,integration_type,authorization_status,
                       capabilities,languages,editorial_priority,enabled,health_check_enabled,endpoint
                FROM provider_registry
                WHERE enabled AND health_check_enabled AND code IN ('anilist','sushi-animes','mangalivre')
                ORDER BY editorial_priority, name
                """).query((rs, n) -> new Definition(rs.getString(1), rs.getString(2), rs.getString(3),
                        rs.getString(4), rs.getString(5), rs.getString(6), strings(rs.getArray(7)),
                        strings(rs.getArray(8)), rs.getInt(9), rs.getBoolean(10), rs.getBoolean(11),
                        rs.getString(12))).list();
    }

    public List<Map<String, Object>> list() {
        return jdbc.sql("""
                SELECT p.code,p.name,p.role_description,p.category,p.integration_type,p.authorization_status,
                       p.capabilities,p.languages,p.editorial_priority,p.enabled,p.health_check_enabled,p.endpoint,
                       h.status,h.latency_ms,h.levels_passed,h.message,h.checked_at
                FROM provider_registry p
                LEFT JOIN LATERAL (
                    SELECT status,latency_ms,levels_passed,message,checked_at
                    FROM provider_health_check WHERE provider_code=p.code
                    ORDER BY checked_at DESC LIMIT 1
                ) h ON true
                WHERE p.code IN ('anilist','sushi-animes','mangalivre','hianime')
                ORDER BY p.category,p.editorial_priority,p.name
                """).query((rs, n) -> {
                    Map<String, Object> item = new LinkedHashMap<>();
                    item.put("code", rs.getString(1));
                    item.put("name", rs.getString(2));
                    item.put("role", rs.getString(3));
                    item.put("category", rs.getString(4));
                    item.put("integration", rs.getString(5));
                    item.put("authorizationStatus", rs.getString(6));
                    item.put("capabilities", strings(rs.getArray(7)));
                    item.put("languages", strings(rs.getArray(8)));
                    item.put("editorialPriority", rs.getInt(9));
                    boolean quarantined = "hianime".equals(rs.getString(1));
                    item.put("enabled", !quarantined && rs.getBoolean(10));
                    item.put("healthCheckEnabled", !quarantined && rs.getBoolean(11));
                    item.put("quarantined", quarantined);
                    item.put("endpoint", rs.getString(12));
                    item.put("status", rs.getString(13) == null ? "UNKNOWN" : rs.getString(13));
                    item.put("latencyMs", rs.getObject(14));
                    item.put("levelsPassed", rs.getObject(15));
                    item.put("message", rs.getString(16));
                    item.put("checkedAt", rs.getObject(17));
                    return item;
                }).list();
    }

    @Transactional
    public Map<String, Object> configure(String code, int priority, boolean enabled) {
        if (!VISIBLE.contains(code)) throw new IllegalArgumentException("Provedor removido ou inexistente.");
        if (!ACTIVE.contains(code) && enabled) {
            throw new IllegalStateException("HiAnime está em quarentena e exige nova autorização arquitetural.");
        }
        int changed = jdbc.sql("""
                UPDATE provider_registry SET editorial_priority=:priority,enabled=:enabled WHERE code=:code
                """).param("priority", priority).param("enabled", enabled).param("code", code).update();
        if (changed == 0) throw new IllegalArgumentException("Provedor inexistente.");
        return list().stream().filter(item -> code.equals(item.get("code"))).findFirst().orElseThrow();
    }

    private static List<String> strings(Array value) throws SQLException {
        return value == null ? List.of() : Arrays.asList((String[]) value.getArray());
    }
}
