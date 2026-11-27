package com.nekoflow.catalog.authority;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;

class ProviderResetArchitectureTest {
    private static final List<String> REMOVED = List.of(
            "fibanime", "fib-anime", "weebcentral", "tiamanhwa", "manhwabuddy",
            "comix-en", "unofficialreading", "reading-providers");

    @Test
    void removedProvidersHaveNoActiveJavaOrConfigurationReferences() throws Exception {
        StringBuilder active = new StringBuilder();
        for (Path root : List.of(Path.of("src/main/java"), Path.of("src/main/resources/application.yml"))) {
            if (Files.isDirectory(root)) {
                try (var files = Files.walk(root)) {
                    files.filter(Files::isRegularFile).forEach(path -> append(active, path));
                }
            } else {
                append(active, root);
            }
        }
        String normalized = active.toString().toLowerCase();
        for (String removed : REMOVED) assertThat(normalized).doesNotContain(removed);
    }

    @Test
    void hianimeBeansRequireExplicitQuarantineReleaseAndConfigKeepsItClosed() throws Exception {
        String config = Files.readString(Path.of("src/main/resources/application.yml"));
        assertThat(config).contains("quarantine-released: false").contains("enabled: false");
        for (String file : List.of("HiAnimeApiClient.java", "HiAnimeSyncService.java",
                "HiAnimeSyncImporter.java", "HiAnimeSyncController.java")) {
            String source = Files.readString(Path.of("src/main/java/com/nekoflow/catalog", file));
            assertThat(source).contains("nekoflow.hianime.quarantine-released");
        }
    }

    @Test
    void anilistCatalogIngestionRequiresAttestationAndAnIsolatedOptIn() throws Exception {
        String config = Files.readString(Path.of("src/main/resources/application.yml"));
        assertThat(config)
                .contains("catalog-ingestion-approved: ${ANILIST_CATALOG_INGESTION_APPROVED:false}")
                .contains("operator-attestation-reference: ${NEKOFLOW_LICENSE_ATTESTATION_REFERENCE:}")
                .contains("isolated-rebuild-enabled: ${NEKOFLOW_LICENSED_INGESTION_ISOLATED:false}");
        String policy = Files.readString(Path.of(
                "src/main/java/com/nekoflow/catalog/License" + "dIngestionGuard.java"));
        assertThat(policy).contains("operator-attestation-2026-11-25")
                .contains("homolog").contains("isolated").contains("reset");
        String deployment = Files.readString(Path.of("../docker-compose.yml"))
                + Files.readString(Path.of("../compose.production.yml"));
        assertThat(deployment)
                .doesNotContain("ANILIST_CATALOG_INGESTION_APPROVED")
                .doesNotContain("MANGALIVRE_CATALOG_INGESTION_APPROVED")
                .doesNotContain("NEKOFLOW_LICENSED_INGESTION_ISOLATED")
                .doesNotContain("NEKOFLOW_LICENSE_ATTESTATION_REFERENCE");
        String reconciliation = Files.readString(Path.of(
                "../tools/reconcile_anilist_anime_catalog.py"));
        assertThat(reconciliation)
                .contains("OPERATOR_ATTESTATION_REFERENCE")
                .contains("--provider-approved")
                .contains("--isolated-rebuild")
                .contains("--db-url\", required=True")
                .contains("isolated_database(args.db_url)");
        String sushiMigration = Files.readString(Path.of(
                "../tools/migrate_confirmed_sushi_identities.py"));
        assertThat(sushiMigration)
                .contains("s.provider='SUSHI_ANIMES'")
                .contains("s.match_status='CONFIRMED'")
                .contains("isolated(args.target_db_url)")
                .contains("operator-attestation-reference");
        String client = Files.readString(Path.of(
                "src/main/java/com/nekoflow/catalog/AniListClient.java"));
        assertThat(client).contains("requireCatalogIngestionApproved")
                .contains("Retry-After");
    }

    @Test
    void mangalivreCannotRecreateAnArchiveOrMatchBySlug() throws Exception {
        String config = Files.readString(Path.of("src/main/resources/application.yml"));
        assertThat(config).contains("mangalivre:")
                .contains("catalog-ingestion-approved: ${MANGALIVRE_CATALOG_INGESTION_APPROVED:false}");
        assertThat(Files.exists(Path.of(
                "src/main/java/com/nekoflow/catalog/MangaLivreArchiveSyncService.java"))).isFalse();
        String sync = Files.readString(Path.of(
                "src/main/java/com/nekoflow/catalog/MangaLivreCatalogSyncService.java"));
        assertThat(sync).contains("match_status='CONFIRMED'")
                .contains("requireCatalogIngestionApproved")
                .doesNotContain("WHERE slug=?");
        String batch = Files.readString(Path.of(
                "src/main/java/com/nekoflow/catalog/MangaLivreCatalogBatchSyncService.java"));
        assertThat(batch).contains("AtomicBoolean")
                .contains("match_status='CONFIRMED'")
                .contains("Identidade MangaLivre não confirmada")
                .doesNotContain("@Scheduled")
                .doesNotContain("INSERT INTO work(");
        String rebuild = Files.readString(Path.of("../tools/rebuild_mangalivre_catalog.py"));
        assertThat(rebuild)
                .contains("m.match_status='CONFIRMED'")
                .contains("w.media_family='READING'")
                .contains("isolated(args.target_db_url)")
                .contains("operator-attestation-reference")
                .contains("'DRAFT'")
                .contains("Um ID numérico nunca prova identidade")
                .doesNotContain("WHERE lower(title)")
                .doesNotContain("WHERE title=")
                .doesNotContain("FROM chapter");
    }

    @Test
    void publicCatalogOnlyExposesCurrentSourceProviders() throws Exception {
        String catalog = Files.readString(Path.of(
                "src/main/java/com/nekoflow/catalog/CatalogV1Controller.java"));
        String home = Files.readString(Path.of(
                "src/main/java/com/nekoflow/catalog/HomeService.java"));
        String presentation = Files.readString(Path.of(
                "src/main/java/com/nekoflow/catalog/WorkPresentationService.java"));

        assertThat(catalog).contains("mp.registry_code='sushi-animes'")
                .contains("cs.provider='Manga Livre'");
        assertThat(home).contains("mp.registry_code='sushi-animes'");
        assertThat(presentation).contains("mp.registry_code='sushi-animes'")
                .contains("s.provider = 'Manga Livre'");
    }

    private static void append(StringBuilder target, Path path) {
        try {
            target.append(Files.readString(path)).append('\n');
        } catch (Exception error) {
            throw new IllegalStateException("Falha ao auditar " + path, error);
        }
    }
}
