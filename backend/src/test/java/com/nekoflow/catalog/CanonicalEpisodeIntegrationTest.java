package com.nekoflow.catalog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/**
 * Provedores acrescentam fontes ao episódio canônico da série em vez de recriar
 * episódios na temporada que a numeração deles sugere.
 */
@SpringBootTest(properties = {"nekoflow.demo.enabled=false", "spring.mail.host=localhost",
        "nekoflow.hianime.enabled=false"})
@AutoConfigureMockMvc
@Testcontainers
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class CanonicalEpisodeIntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

    @MockBean SushiAnimesCatalogClient sushi;
    @Autowired SushiAnimesArchiveSyncService sushiSync;
    @Autowired HiAnimeSyncImporter hianime;
    @Autowired JdbcClient jdbc;
    @Autowired MockMvc mvc;

    long actor;
    long work;
    UUID season1;

    @BeforeEach
    void fixture() {
        long tag = ThreadLocalRandom.current().nextLong(1_000_000, 9_999_999);
        actor = jdbc.sql("""
                INSERT INTO app_user(username,email,display_name,password_hash,role,status)
                VALUES (?,?, 'Admin', 'x', 'ADMIN', 'ACTIVE') RETURNING id""")
                .params("canon" + tag, "canon" + tag + "@teste.local").query(Long.class).single();
        work = 880_000_000L + tag;
        jdbc.sql("""
                INSERT INTO work (id, public_id, kind, title, slug, media_family, work_format, visibility)
                VALUES (?, ?, 'anime', ?, ?, 'ANIMATION', 'TV', 'PUBLISHED')""")
                .params(work, UUID.randomUUID(), "Canon " + tag, "canon-" + tag).update();
        season1 = season(1, "Temporada única");
        for (int n = 1; n <= 3; n++) episode(season1, n, n);
    }

    @Test
    void sushiContinuousSeasonAddsSourcesToTheExistingEpisodesWithoutCopies() throws Exception {
        String sushiId = "op" + work;
        link(sushiId);
        // Sushi divide em "temporadas" mas numera de forma contínua: T2 = episódios 3 e 4.
        sushiCatalog(sushiId, ref(sushiId, 1, "1"), ref(sushiId, 1, "2"), ref(sushiId, 2, "3"), ref(sushiId, 2, "4"));

        runSushi();
        assertThat(episodes()).as("só o episódio 4 é novo").isEqualTo(4);
        // O episódio novo entra na temporada que o Sushi indica; o 3 continua onde estava.
        assertThat(jdbc.sql("""
                SELECT se.sort_position FROM episode e JOIN season se ON se.id=e.season_id
                WHERE se.work_id=? AND e.absolute_number=4""").param(work).query(BigDecimal.class).single())
                .isEqualByComparingTo("2");
        assertThat(seasons()).isEqualTo(2);
        assertThat(absoluteCopies()).isZero();
        assertThat(sushiSourcesOn(3)).isEqualTo(1);
        long sources = jdbc.sql("""
                SELECT count(*) FROM episode_source es JOIN episode e ON e.id=es.episode_id
                JOIN season se ON se.id=e.season_id WHERE se.work_id=?""").param(work).query(Long.class).single();

        runSushi();
        assertThat(episodes()).as("segunda carga idêntica não cria nada").isEqualTo(4);
        assertThat(jdbc.sql("""
                SELECT count(*) FROM episode_source es JOIN episode e ON e.id=es.episode_id
                JOIN season se ON se.id=e.season_id WHERE se.work_id=?""").param(work).query(Long.class).single())
                .isEqualTo(sources);
    }

    @Test
    void sushiSeasonThatRestartsAtOneStaysItsOwnSeason() throws Exception {
        String sushiId = "bc" + work;
        link(sushiId);
        sushiCatalog(sushiId, ref(sushiId, 1, "1"), ref(sushiId, 2, "1"), ref(sushiId, 2, "2"));

        runSushi();
        UUID second = jdbc.sql("SELECT id FROM season WHERE work_id=? AND sort_position=2").param(work)
                .query(UUID.class).single();
        assertThat(jdbc.sql("SELECT count(*) FROM episode WHERE season_id=? AND absolute_number IS NULL")
                .param(second).query(Long.class).single()).as("local 1 e 2 da T2, sem número absoluto").isEqualTo(2);
        assertThat(sushiSourcesOn(1)).as("o ep 1 da T1 recebe só a fonte do ep 1 da T1").isEqualTo(1);
        assertThat(absoluteCopies()).isZero();
    }

    @Test
    void hianimeCandidateLandsOnTheCanonicalEpisodeOfAnotherSeason() {
        // Cópia antiga de provedor: temporada "Arco 2" em numeração contínua (3..), sem o ep 3.
        UUID arc = season(2, "Arco 2");
        episode(arc, 4, 4);
        UUID existing = jdbc.sql("SELECT id FROM episode WHERE season_id=? AND sort_position=3").param(season1)
                .query(UUID.class).single();
        String host = jdbc.sql("SELECT allowed_hosts[1] FROM media_provider WHERE code='HIANIME_API_EMBED'")
                .query(String.class).single();
        jdbc.sql("UPDATE media_provider SET enabled=true WHERE code='HIANIME_API_EMBED'").update();
        UUID candidate = jdbc.sql("""
                INSERT INTO hianime_sync_candidate(work_id,season_id,external_anime_id,external_episode_id,
                  episode_number,title,payload,status)
                VALUES (?,?,'canon-anime','ep-3',3,'Episode 3',CAST(? AS jsonb),'READY') RETURNING id""")
                .params(work, arc, "{\"sources\":[{\"url\":\"https://" + host + "/e/3\",\"type\":\"sub\",\"server\":\"HD-1\"}]}")
                .query(UUID.class).single();

        hianime.approve(candidate, actor);

        assertThat(jdbc.sql("SELECT count(*) FROM episode WHERE season_id=?").param(arc).query(Long.class).single())
                .as("não criou o ep 3 dentro do arco").isEqualTo(1);
        assertThat(jdbc.sql("SELECT count(*) FROM episode_source WHERE episode_id=? AND provider='HiAnime API'")
                .param(existing).query(Long.class).single()).isEqualTo(1);
        assertThat(absoluteCopies()).isZero();
    }

    @Test
    void arcsOnlyGroupExistingEpisodesAndNeverReceiveProviderEpisodes() throws Exception {
        UUID arc = season(2, "Arco 2");
        jdbc.sql("UPDATE season SET kind='ARC', first_absolute=2, last_absolute=3 WHERE id=?").param(arc).update();
        UUID publicId = jdbc.sql("SELECT public_id FROM work WHERE id=?").param(work).query(UUID.class).single();
        mvc.perform(get("/api/v1/works/" + publicId + "/seasons")).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1));

        // Temporada 2 do Sushi recomeçando em 1 cairia na posição do arco: a obra vai para revisão.
        String sushiId = "arc" + work;
        link(sushiId);
        sushiCatalog(sushiId, ref(sushiId, 1, "1"), ref(sushiId, 2, "1"));
        sushiSync.start(actor, true);
        for (int i = 0; i < 300 && Boolean.TRUE.equals(sushiSync.status().get("running")); i++) Thread.sleep(100);
        assertThat(jdbc.sql("SELECT count(*) FROM episode WHERE season_id=?").param(arc).query(Long.class).single())
                .isZero();
        assertThat(jdbc.sql("""
                SELECT result FROM catalog_import_item WHERE source_key=?""")
                .param(sushiId).query(String.class).single()).isEqualTo("REJECTED");
    }

    @Test
    void editorialSeasonRangesWinOverTheProviderSeason() throws Exception {
        // One Piece por sagas: T1 = 1–3, T2 aberta a partir do 4.
        jdbc.sql("UPDATE season SET first_absolute=1, last_absolute=3 WHERE id=?").param(season1).update();
        UUID saga = season(2, "Temporada 2 (Saga Final)");
        jdbc.sql("UPDATE season SET first_absolute=4 WHERE id=?").param(saga).update();
        String sushiId = "saga" + work;
        link(sushiId);
        // O Sushi diz "temporada 7" para os episódios 4 e 5 (numeração contínua).
        sushiCatalog(sushiId, ref(sushiId, 1, "1"), ref(sushiId, 7, "4"), ref(sushiId, 7, "5"));

        runSushi();
        assertThat(jdbc.sql("SELECT count(*) FROM episode WHERE season_id=?").param(saga).query(Long.class).single())
                .as("episódios novos entram na faixa aberta").isEqualTo(2);
        assertThat(jdbc.sql("SELECT count(*) FROM season WHERE work_id=? AND sort_position=7").param(work)
                .query(Long.class).single()).as("a temporada 7 do Sushi não é criada").isZero();
    }

    // ---- apoio ----------------------------------------------------------------------------

    private void runSushi() throws InterruptedException {
        sushiSync.start(actor, true);
        for (int i = 0; i < 300 && Boolean.TRUE.equals(sushiSync.status().get("running")); i++) Thread.sleep(100);
        assertThat(sushiSync.status().get("status")).isEqualTo("COMPLETED");
    }

    private void sushiCatalog(String sushiId, SushiAnimesCatalogClient.EpisodeRef... refs) {
        SushiAnimesCatalogClient.WorkRef workRef = new SushiAnimesCatalogClient.WorkRef(sushiId, "canon-" + sushiId,
                "https://sushi.example.test/" + sushiId);
        when(sushi.catalog()).thenReturn(new SushiAnimesCatalogClient.Catalog(List.of(workRef), List.of(refs)));
        when(sushi.work(any())).thenThrow(new IllegalStateException("sem metadados no teste"));
    }

    private SushiAnimesCatalogClient.EpisodeRef ref(String sushiId, int season, String number) {
        return new SushiAnimesCatalogClient.EpisodeRef(sushiId, "canon-" + sushiId, season, number,
                "https://sushi.example.test/" + sushiId + "/t" + season + "/" + number + ".mp4");
    }

    private void link(String sushiId) {
        jdbc.sql("INSERT INTO external_identifier(work_id,provider,external_id) VALUES (?, 'SUSHI_ANIMES', ?)")
                .params(work, sushiId).update();
    }

    private UUID season(int position, String title) {
        UUID id = UUID.randomUUID();
        jdbc.sql("""
                INSERT INTO season(id,work_id,title,display_number,sort_position,visibility)
                VALUES (?,?,?,?,?,'PUBLISHED')""").params(id, work, title, String.valueOf(position), position).update();
        return id;
    }

    private void episode(UUID season, int number, int absolute) {
        UUID id = UUID.randomUUID();
        jdbc.sql("""
                INSERT INTO episode(id,season_id,title,display_number,sort_position,availability,absolute_number)
                VALUES (?,?,?,?,?,'STREAM',?)""")
                .params(id, season, "T1 EP" + number, String.valueOf(number), number, absolute).update();
        jdbc.sql("""
                INSERT INTO episode_source(episode_id,source_type,source_url,provider,enabled,provenance)
                VALUES (?,'MP4',?,'FIB Anime',true,'teste')""")
                .params(id, "https://fib.example.test/" + id + ".mp4").update();
    }

    private long episodes() {
        return jdbc.sql("SELECT count(*) FROM episode e JOIN season se ON se.id=e.season_id WHERE se.work_id=?")
                .param(work).query(Long.class).single();
    }

    private long seasons() {
        return jdbc.sql("SELECT count(*) FROM season WHERE work_id=?").param(work).query(Long.class).single();
    }

    private long absoluteCopies() {
        return jdbc.sql("SELECT count(*) FROM episode_canonical_conflict WHERE work_id=?").param(work)
                .query(Long.class).single();
    }

    private long sushiSourcesOn(int absolute) {
        return jdbc.sql("""
                SELECT count(*) FROM episode_source es JOIN episode e ON e.id=es.episode_id
                JOIN season se ON se.id=e.season_id
                WHERE se.work_id=? AND e.absolute_number=? AND es.provider='Sushi Animes'""")
                .params(work, BigDecimal.valueOf(absolute)).query(Long.class).single();
    }
}
