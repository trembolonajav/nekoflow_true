package com.nekoflow.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.Answers.RETURNS_DEEP_STUBS;

import com.nekoflow.catalog.AniListClient;
import com.nekoflow.catalog.MangaLivreApiClient;
import com.nekoflow.catalog.SushiAnimesCatalogClient;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;

class IntegrationHealthServiceTest {

    @Test
    void testsEveryRegisteredIntegrationAndKeepsIndividualFailuresIsolated() throws Exception {
        AniListClient anilist = mock(AniListClient.class);
        MangaLivreApiClient mangalivre = mock(MangaLivreApiClient.class);
        SushiAnimesCatalogClient sushi = mock(SushiAnimesCatalogClient.class);
        JdbcClient jdbc = mock(JdbcClient.class, RETURNS_DEEP_STUBS);
        ProviderRegistryService registry = mock(ProviderRegistryService.class);
        when(registry.healthDefinitions()).thenReturn(List.of(
                definition("anilist", "AniList", "OFFICIAL_PUBLIC_API", "multi"),
                definition("sushi-animes", "Sushi Animes", "AUTHORIZED_PARTNERSHIP", "pt-BR"),
                definition("mangalivre", "MangaLivre", "UNOFFICIAL_API", "pt-BR")));

        when(anilist.health()).thenReturn(new AniListClient.Health("UP", 1));
        when(mangalivre.health()).thenReturn(new MangaLivreApiClient.Health("UP", 1, 10));
        when(sushi.health()).thenReturn(new SushiAnimesCatalogClient.Health("UP", 1, 2));

        IntegrationHealthService service = new IntegrationHealthService(
                anilist, mangalivre, sushi, jdbc, registry);
        List<Map<String, Object>> results = service.testAll();

        assertThat(results).hasSize(3);
        for (String code : List.of("sushi-animes", "mangalivre")) {
            assertThat(status(results, code)).isEqualTo("DEGRADED");
        }
        assertThat(results).filteredOn(item -> Boolean.TRUE.equals(item.get("ok")))
                .extracting(item -> (String) item.get("code")).containsExactly("anilist");
    }

    private static String status(List<Map<String, Object>> results, String code) {
        return results.stream().filter(item -> code.equals(item.get("code")))
                .map(item -> (String) item.get("status")).findFirst().orElseThrow();
    }

    private static ProviderRegistryService.Definition definition(String code, String name,
            String integration, String language) {
        return new ProviderRegistryService.Definition(code, name, "teste", "ANIME", integration,
                "REVIEW_REQUIRED", List.of("CATALOG"), List.of(language), 10, true, true, "/health");
    }
}
