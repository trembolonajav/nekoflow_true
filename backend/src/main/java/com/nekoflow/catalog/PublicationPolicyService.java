package com.nekoflow.catalog;

import java.util.ArrayList;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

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
                    WHERE work_id=? AND match_status IN ('AMBIGUOUS','REVIEW','REJECTED')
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

        String family = jdbc.sql("SELECT media_family FROM work WHERE id=?")
                .param(workId).query(String.class).optional().orElse(null);
        if (family == null) reasons.add("A obra não existe.");
        if ("ANIMATION".equals(family)) {
            if (!confirmed(workId, "ANILIST")) reasons.add("A identidade AniList não está confirmada.");
            if (!confirmed(workId, "SUSHI_ANIMES")) reasons.add("A identidade Sushi não está confirmada.");
            boolean content = jdbc.sql("""
                    SELECT EXISTS(SELECT 1 FROM season se JOIN episode e ON e.season_id=se.id
                      JOIN episode_source s ON s.episode_id=e.id
                      WHERE se.work_id=? AND s.enabled AND s.provider='Sushi Animes')""")
                    .param(workId).query(Boolean.class).single();
            if (!content) reasons.add("A obra não possui episódio com fonte Sushi habilitada.");
        } else if ("READING".equals(family)) {
            if (!confirmed(workId, "MANGALIVRE")) reasons.add("A identidade MangaLivre não está confirmada.");
            boolean content = jdbc.sql("""
                    SELECT EXISTS(SELECT 1 FROM work_edition ed JOIN chapter c ON c.edition_id=ed.id
                      JOIN chapter_source s ON s.chapter_id=c.id
                      WHERE ed.work_id=? AND s.enabled AND s.provider='Manga Livre')""")
                    .param(workId).query(Boolean.class).single();
            if (!content) reasons.add("A obra não possui capítulo com fonte MangaLivre habilitada.");
        }

        return new Decision(reasons.isEmpty(), List.copyOf(reasons));
    }

    @Transactional
    public boolean publishImportedIfEligible(long workId) {
        if (!evaluate(workId).allowed()) return false;
        jdbc.sql("UPDATE work SET visibility='PUBLISHED',updated_at=now() WHERE id=? AND visibility='DRAFT'")
                .param(workId).update();
        jdbc.sql("UPDATE season SET visibility='PUBLISHED' WHERE work_id=? AND visibility='DRAFT'")
                .param(workId).update();
        return true;
    }

    private boolean confirmed(long workId, String provider) {
        return jdbc.sql("""
                SELECT EXISTS(SELECT 1 FROM external_identifier
                  WHERE work_id=? AND provider=? AND entity_scope='WORK' AND match_status='CONFIRMED')""")
                .params(workId, provider).query(Boolean.class).single();
    }

    public record Decision(boolean allowed, List<String> reasons) {}
}
