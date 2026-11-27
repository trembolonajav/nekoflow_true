package com.nekoflow.catalog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nekoflow.support.IntegrationPostgres;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** Busca/Explorar paginados no banco, no lugar de baixar o catálogo inteiro. */
@SpringBootTest(properties = {"nekoflow.demo.enabled=false", "spring.mail.host=localhost"})
@AutoConfigureMockMvc
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class CatalogExploreIntegrationTest {

    static IntegrationPostgres postgres;
    @DynamicPropertySource static void database(DynamicPropertyRegistry registry) {
        postgres = IntegrationPostgres.configure(registry);
    }
    @AfterAll static void stopDatabase() { postgres.close(); }

    @Autowired MockMvc mvc;
    @Autowired JdbcClient jdbc;
    @Autowired ObjectMapper json;

    String tag;
    long prefix, middle, alias, manhwa, draft;

    @BeforeEach
    void fixture() {
        tag = "zq" + ThreadLocalRandom.current().nextInt(100_000, 999_999);
        long base = 870_000_000L + ThreadLocalRandom.current().nextLong(1, 9_000_000) * 10;
        prefix = work(base, "anime", "ANIMATION", tag + " Kyojin", 50, "PUBLISHED");
        middle = work(base + 1, "anime", "ANIMATION", "Grande " + tag + " Ataque", 90_000, "PUBLISHED");
        alias = work(base + 2, "anime", "ANIMATION", "Outro Nome", 10, "PUBLISHED");
        title(alias, "Ataque dos Titãs " + tag);
        manhwa = work(base + 3, "manhwa", "READING", tag + " Solo Leveling", 5, "PUBLISHED");
        draft = work(base + 4, "anime", "ANIMATION", tag + " Rascunho", 1_000_000, "DRAFT");
        // O seed grava o gênero em português ("Ação"); o AniList grava "Action". Os dois valem.
        jdbc.sql("INSERT INTO work_genre(work_id, genre_id) SELECT ?, id FROM genre WHERE slug='action'")
                .param(middle).update();
    }

    @Test
    void searchRanksPrimaryTitlePrefixFirstAndHidesDrafts() throws Exception {
        JsonNode page = explore(get("/api/catalog/explore").param("q", tag.toUpperCase()));
        // Prefixo do título principal vence palavra no meio, mesmo com popularidade bem menor.
        assertThat(ids(page)).startsWith(prefix, manhwa).contains(middle, alias).doesNotContain(draft);
        assertThat(page.path("counts").path("animes").asLong()).isEqualTo(3);
        assertThat(page.path("counts").path("manhwas").asLong()).isEqualTo(1);
    }

    @Test
    void searchIgnoresAccentsAndMatchesAlternativeTitles() throws Exception {
        assertThat(ids(explore(get("/api/catalog/explore").param("q", "titas " + tag)))).containsExactly(alias);
    }

    @Test
    void kindPagingAndGenreFiltersRunInTheDatabase() throws Exception {
        JsonNode first = explore(get("/api/catalog/explore").param("q", tag).param("kind", "animes")
                .param("size", "2").param("sort", "az"));
        assertThat(first.path("total").asLong()).isEqualTo(3);
        assertThat(first.path("items")).hasSize(2);
        JsonNode second = explore(get("/api/catalog/explore").param("q", tag).param("kind", "animes")
                .param("size", "2").param("page", "1").param("sort", "az"));
        assertThat(second.path("items")).hasSize(1);

        assertThat(ids(explore(get("/api/catalog/explore").param("q", tag).param("genre", "Ação"))))
                .containsExactly(middle);
        JsonNode card = explore(get("/api/catalog/explore").param("q", tag).param("kind", "manhwas"))
                .path("items").get(0);
        assertThat(card.path("href").asText()).startsWith("/leituras/");
        assertThat(card.has("langs")).isTrue();
    }

    private long work(long id, String kind, String family, String title, int popularity, String visibility) {
        jdbc.sql("""
                INSERT INTO work (id, public_id, kind, title, slug, media_family, work_format, popularity, visibility)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)""")
                .params(id, UUID.randomUUID(), kind, title, "explore-" + id, family,
                        "ANIMATION".equals(family) ? "SERIES" : "COMIC", popularity, visibility).update();
        jdbc.sql("INSERT INTO work_title(work_id,title,title_norm,title_type) VALUES (?,?,lower(?),'PRIMARY')")
                .params(id, title, title).update();
        return id;
    }

    private void title(long work, String title) {
        jdbc.sql("INSERT INTO work_title(work_id,title,title_norm,title_type) VALUES (?,?,lower(?),'ALIAS')")
                .params(work, title, title).update();
    }

    private JsonNode explore(MockHttpServletRequestBuilder request) throws Exception {
        return json.readTree(mvc.perform(request).andExpect(status().isOk()).andReturn().getResponse()
                .getContentAsString(java.nio.charset.StandardCharsets.UTF_8));
    }

    private static List<Long> ids(JsonNode page) {
        List<Long> out = new ArrayList<>();
        page.path("items").forEach(item -> out.add(item.path("id").asLong()));
        return out;
    }
}
