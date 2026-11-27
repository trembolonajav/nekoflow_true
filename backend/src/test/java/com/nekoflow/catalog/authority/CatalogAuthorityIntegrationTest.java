package com.nekoflow.catalog.authority;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.nekoflow.support.IntegrationPostgres;
import java.math.BigDecimal;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadLocalRandom;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@SpringBootTest(properties = {
        "nekoflow.demo.enabled=false", "spring.mail.host=localhost",
        "nekoflow.anilist.sync-on-boot=false", "nekoflow.hianime.enabled=false",
        "nekoflow.hianime-snapshot-import.enabled=false"
})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class CatalogAuthorityIntegrationTest {
    static IntegrationPostgres postgres;
    @DynamicPropertySource static void database(DynamicPropertyRegistry registry) {
        postgres = IntegrationPostgres.configure(registry);
    }
    @AfterAll static void stopDatabase() { postgres.close(); }

    @Autowired CatalogAuthorityService authority;
    @Autowired JdbcClient jdbc;

    long actorId;
    long workId;

    @BeforeEach
    void fixture() {
        long tag = ThreadLocalRandom.current().nextLong(1_000_000, 9_999_999);
        actorId = jdbc.sql("""
                INSERT INTO app_user(username,email,display_name,password_hash,role,status)
                VALUES (?,?, 'Authority editor', 'x', 'ADMIN', 'ACTIVE') RETURNING id
                """).params("authority" + tag, "authority" + tag + "@teste.local")
                .query(Long.class).single();
        workId = 890_000_000L + tag;
        jdbc.sql("""
                INSERT INTO work(id,public_id,kind,title,slug,media_family,work_format,visibility)
                VALUES (?,?,'anime','Título editorial',?,'ANIMATION','TV','DRAFT')
                """).params(workId, UUID.randomUUID(), "authority-" + tag).update();
    }

    @Test
    void anilistSkipsLockedFieldAppliesUnlockedMetadataAndAuditsDenial() {
        authority.lock(CatalogAuthorityPolicy.Entity.WORK, Long.toString(workId), "title",
                actorId, "Título escolhido pela equipe editorial");

        var result = authority.applyAniListWorkPatch(workId, null,
                new CatalogAuthorityService.AniListWorkPatch(
                        "Título AniList", "Sinopse AniList", "AniList", "en",
                        "https://img.example/banner.jpg", 123));

        var work = jdbc.sql("SELECT title,synopsis_full,banner,popularity FROM work WHERE id=?")
                .param(workId).query().singleRow();
        assertThat(work.get("title")).isEqualTo("Título editorial");
        assertThat(work.get("synopsis_full")).isEqualTo("Sinopse AniList");
        assertThat(work.get("banner")).isEqualTo("https://img.example/banner.jpg");
        assertThat(work.get("popularity")).isEqualTo(123);
        assertThat(result.blockedFields()).containsEntry("title", "DENY_LOCK");
        assertThat(result.appliedFields()).contains("synopsis_full", "banner", "popularity");
        assertThat(jdbc.sql("""
                SELECT count(*) FROM catalog_audit_event
                WHERE work_id=? AND action='CATALOG_CHANGE_BLOCKED'
                  AND after_data->>'field'='title' AND after_data->>'decision'='DENY_LOCK'
                """).param(workId).query(Long.class).single()).isEqualTo(1);
    }

    @Test
    void providerCanOnlyChangeItsOwnSource() {
        UUID sushi = UUID.randomUUID();
        UUID hianime = UUID.randomUUID();
        var context = new CatalogAuthorityService.MutationContext(
                CatalogAuthorityPolicy.Actor.SUSHI, null, sushi);

        assertThat(authority.decide(context, CatalogAuthorityPolicy.Entity.EPISODE_SOURCE,
                UUID.randomUUID().toString(), "source_url", sushi))
                .isEqualTo(CatalogAuthorityPolicy.Decision.ALLOW);
        assertThat(authority.decide(context, CatalogAuthorityPolicy.Entity.EPISODE_SOURCE,
                UUID.randomUUID().toString(), "source_url", hianime))
                .isEqualTo(CatalogAuthorityPolicy.Decision.DENY_OWNERSHIP);
    }

    @Test
    void catalogMaintenanceCannotNormalizeAnEditoriallyLockedTitle() {
        authority.lock(CatalogAuthorityPolicy.Entity.WORK, Long.toString(workId), "title",
                actorId, "Título escolhido pela equipe editorial");

        assertThat(authority.applyMaintenanceTitle(workId, "Título normalizado")).isFalse();
        assertThat(jdbc.sql("SELECT title FROM work WHERE id=?").param(workId)
                .query(String.class).single()).isEqualTo("Título editorial");
        assertThat(jdbc.sql("""
                SELECT count(*) FROM catalog_audit_event
                WHERE work_id=? AND action='CATALOG_CHANGE_BLOCKED'
                  AND after_data->>'actor'='CATALOG_MAINTENANCE'
                """).param(workId).query(Long.class).single()).isEqualTo(1);
    }

    @Test
    void sushiCannotOverwriteAnotherProvidersSourceAndDenialHasNoPartialEffect() {
        UUID episode = episode();
        UUID sushi = UUID.fromString("4ec94fd8-c97a-45eb-bde3-8ffd5457d714");
        UUID hianime = UUID.fromString("7a1a91ae-64f0-48c8-82dd-e6b832ef44e2");
        String url = "https://shared.example/video.mp4";
        jdbc.sql("""
                INSERT INTO episode_source(episode_id,source_type,source_url,provider,enabled,
                                           provenance,provider_id)
                VALUES (?,'MP4',?,'HiAnime API',true,'teste',?)
                """).params(episode, url, hianime).update();

        var request = new CatalogAuthorityService.ProviderSourceRequest(
                CatalogAuthorityPolicy.Actor.SUSHI, sushi, episode, "MP4", url,
                "Sushi Animes", "pt-BR", "teste", "Sushi", 10, "ja", 1080, true);
        assertThatThrownBy(() -> authority.upsertOwnedEpisodeSource(request))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("outro provedor");

        assertThat(jdbc.sql("SELECT provider_id FROM episode_source WHERE episode_id=? AND source_url=?")
                .params(episode, url).query(UUID.class).single()).isEqualTo(hianime);
        assertThat(jdbc.sql("""
                SELECT count(*) FROM catalog_audit_event WHERE work_id=?
                  AND action='CATALOG_CHANGE_BLOCKED'
                  AND after_data->>'decision'='DENY_OWNERSHIP'
                """).param(workId).query(Long.class).single()).isEqualTo(1);
    }

    @Test
    void concurrentProviderRequestsResolveToOneCanonicalEpisode() {
        season();
        var request = new CatalogAuthorityService.ProviderEpisodeRequest(
                CatalogAuthorityPolicy.Actor.SUSHI, workId, 1, BigDecimal.ONE,
                BigDecimal.ONE, "Episódio 1", 1440, null, "https://sushi.example/ep-1");
        var pool = Executors.newFixedThreadPool(2);
        try {
            var first = CompletableFuture.supplyAsync(
                    () -> authority.resolveOrCreateProviderEpisode(request), pool);
            var second = CompletableFuture.supplyAsync(
                    () -> authority.resolveOrCreateProviderEpisode(request), pool);
            assertThat(first.join()).isEqualTo(second.join());
        } finally {
            pool.shutdownNow();
        }
        assertThat(jdbc.sql("""
                SELECT count(*) FROM episode e JOIN season se ON se.id=e.season_id
                WHERE se.work_id=? AND e.absolute_number=1
                """).param(workId).query(Long.class).single()).isEqualTo(1);
    }

    private UUID season() {
        return jdbc.sql("""
                INSERT INTO season(work_id,title,display_number,sort_position,visibility)
                VALUES (?,'Temporada editorial','1',1,'PUBLISHED') RETURNING id
                """).param(workId).query(UUID.class).single();
    }

    private UUID episode() {
        UUID season = season();
        return jdbc.sql("""
                INSERT INTO episode(season_id,title,display_number,sort_position,absolute_number)
                VALUES (?,'Episódio 1','1',1,1) RETURNING id
                """).param(season).query(UUID.class).single();
    }
}
