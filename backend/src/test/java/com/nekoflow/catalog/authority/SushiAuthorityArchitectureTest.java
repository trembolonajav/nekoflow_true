package com.nekoflow.catalog.authority;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

class SushiAuthorityArchitectureTest {
    private static final Pattern STRUCTURAL_SQL = Pattern.compile(
            "(?is)\\b(?:insert\\s+into|update|delete\\s+from)\\s+(?:work|season|episode|episode_source)\\b");

    @Test
    void sushiImporterHasNoDirectStructuralCatalogWrites() throws Exception {
        String source = Files.readString(Path.of(
                "src/main/java/com/nekoflow/catalog/SushiAnimesArchiveSyncService.java"));

        assertThat(STRUCTURAL_SQL.matcher(source).find()).isFalse();
        assertThat(source).contains("authority.resolveConfirmedProviderWork")
                .contains("authority.resolveOrCreateProviderEpisode")
                .contains("authority.upsertOwnedEpisodeSource")
                .contains("authority.recalculateEpisodeAvailability")
                .contains("result.sources() == 0")
                .contains("\"UNCHANGED\"");
    }
}
