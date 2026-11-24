package com.nekoflow.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.Answers.RETURNS_DEEP_STUBS;

import com.nekoflow.catalog.AniListClient;
import com.nekoflow.catalog.HiAnimeApiClient;
import com.nekoflow.catalog.MangaLivreApiClient;
import com.nekoflow.catalog.SushiAnimesCatalogClient;
import com.nekoflow.catalog.UnofficialReadingApiClient;
import com.nekoflow.catalog.WeebCentralApiClient;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;

class IntegrationHealthServiceTest {

    @Test
    void testsEveryRegisteredIntegrationAndKeepsIndividualFailuresIsolated() throws Exception {
        AniListClient anilist = mock(AniListClient.class);
        HiAnimeApiClient hianime = mock(HiAnimeApiClient.class);
        MangaLivreApiClient mangalivre = mock(MangaLivreApiClient.class);
        WeebCentralApiClient weebcentral = mock(WeebCentralApiClient.class);
        SushiAnimesCatalogClient sushi = mock(SushiAnimesCatalogClient.class);
        UnofficialReadingApiClient reading = mock(UnofficialReadingApiClient.class);
        JdbcClient jdbc = mock(JdbcClient.class, RETURNS_DEEP_STUBS);
        ProviderRegistryService registry = mock(ProviderRegistryService.class);
        when(registry.healthDefinitions()).thenReturn(List.of(
                definition("anilist", "AniList", "OFFICIAL_PUBLIC_API", "multi"),
                definition("hianime", "HiAnime", "UNOFFICIAL_API", "multi"),
                definition("sushi-animes", "Sushi Animes", "AUTHORIZED_PARTNERSHIP", "pt-BR"),
                definition("mangalivre", "MangaLivre", "UNOFFICIAL_API", "pt-BR"),
                definition("weebcentral-en", "WeebCentral", "UNOFFICIAL_API", "en"),
                definition(UnofficialReadingApiClient.TIA, "TiaManhwa", "AUTHORIZED_UNOFFICIAL_API", "pt-BR"),
                definition(UnofficialReadingApiClient.COMIX, "Comix", "UNOFFICIAL_API", "en"),
                definition(UnofficialReadingApiClient.BUDDY, "ManhwaBuddy", "AUTHORIZED_UNOFFICIAL_API", "en")));

        when(anilist.health()).thenReturn(new AniListClient.Health("UP", 1));
        when(hianime.health()).thenReturn(1L);
        when(mangalivre.health()).thenReturn(new MangaLivreApiClient.Health("UP", 1, 10));
        when(weebcentral.health()).thenReturn(new WeebCentralApiClient.Health("UP", 1, "en"));
        when(sushi.health()).thenReturn(new SushiAnimesCatalogClient.Health("UP", 1, 2));
        when(reading.health(UnofficialReadingApiClient.TIA)).thenThrow(new RuntimeException("Cloudflare 403"));
        when(reading.health(UnofficialReadingApiClient.COMIX))
                .thenReturn(new UnofficialReadingApiClient.Health("HEALTHY", 1, "en", 24, "comix", 4, "ok"));
        when(reading.health(UnofficialReadingApiClient.BUDDY))
                .thenReturn(new UnofficialReadingApiClient.Health("DEGRADED", 1, "en", 24, "buddy", 3,
                        "sem capítulos"));

        IntegrationHealthService service = new IntegrationHealthService(
                anilist, hianime, mangalivre, weebcentral, sushi, reading, jdbc, registry);
        List<Map<String, Object>> results = service.testAll();

        assertThat(results).hasSize(8);
        assertThat(status(results, UnofficialReadingApiClient.TIA)).isEqualTo("UNAVAILABLE");
        // A API responde, mas sem importação integral registrada a integração não é saudável.
        assertThat(status(results, UnofficialReadingApiClient.COMIX)).isEqualTo("DEGRADED");
        assertThat(results).filteredOn(item -> UnofficialReadingApiClient.COMIX.equals(item.get("code")))
                .extracting(item -> (String) item.get("message"))
                .singleElement().asString().contains("nunca houve importação");
        assertThat(status(results, UnofficialReadingApiClient.BUDDY)).isEqualTo("DEGRADED");
        // Sem importação integral registrada, quem depende de carga integral fica DEGRADED
        // mesmo com a API respondendo; AniList e HiAnime usam outras métricas.
        for (String code : List.of("sushi-animes", "mangalivre", "weebcentral-en")) {
            assertThat(status(results, code)).isEqualTo("DEGRADED");
        }
        assertThat(results).filteredOn(item -> Boolean.TRUE.equals(item.get("ok")))
                .extracting(item -> (String) item.get("code")).containsExactlyInAnyOrder("anilist", "hianime");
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
