package com.nekoflow.catalog;

import java.util.ArrayList;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

/** Regras estruturais mínimas para publicação; classificação de conteúdo é apenas editorial. */
@Service
public class PublicationPolicyService {
    private final JdbcClient jdbc;

    public PublicationPolicyService(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public Decision evaluate(long workId) {
        List<String> reasons = new ArrayList<>();
        boolean ambiguousIdentifier = jdbc.sql("""
                SELECT EXISTS(
                    SELECT 1 FROM external_identifier
                    WHERE work_id=? AND match_status='AMBIGUOUS'
                )
                """).param(workId).query(Boolean.class).single();
        if (ambiguousIdentifier) reasons.add("A obra possui identificador externo ambíguo.");

        boolean ambiguousAniList = jdbc.sql("""
                SELECT EXISTS(
                    SELECT 1 FROM anilist_link_attempt
                    WHERE work_id=? AND status='AMBIGUOUS'
                )
                """).param(workId).query(Boolean.class).single();
        if (ambiguousAniList) reasons.add("O vínculo automático com o AniList é ambíguo.");

        return new Decision(reasons.isEmpty(), List.copyOf(reasons));
    }

    public boolean publishImportedIfEligible(long workId) {
        if (!evaluate(workId).allowed()) return false;
        jdbc.sql("UPDATE work SET visibility='PUBLISHED',updated_at=now() WHERE id=? AND visibility='DRAFT'")
                .param(workId).update();
        return true;
    }

    public record Decision(boolean allowed, List<String> reasons) {}
}
