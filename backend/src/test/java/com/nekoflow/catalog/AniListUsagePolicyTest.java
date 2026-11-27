package com.nekoflow.catalog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.nekoflow.progress.ProgressException;
import org.junit.jupiter.api.Test;

class AniListUsagePolicyTest {
    private static final String ATTESTATION = "operator-attestation-2026-11-25";
    private static final String ISOLATED_DB =
            "jdbc:postgresql://localhost:9432/nekoflow_catalog_reset_homolog_20261125";
    private static final String PRODUCTION_DB = "jdbc:postgresql://postgres:5432/nekoflow";

    @Test
    void ingestionIsClosedUntilApprovalIsExplicit() {
        var policy = new AniListUsagePolicy(false, ATTESTATION, true, ISOLATED_DB);
        assertThat(policy.catalogIngestionApproved()).isFalse();
        assertThatThrownBy(policy::requireCatalogIngestionApproved)
                .isInstanceOf(ProgressException.class)
                .extracting(error -> ((ProgressException) error).code())
                .isEqualTo("ANILIST_TERMS_APPROVAL_REQUIRED");
    }

    @Test
    void operatorAttestationOnlyOpensTheGateInAnIsolatedDatabase() {
        var policy = new AniListUsagePolicy(true, ATTESTATION, true, ISOLATED_DB);
        assertThat(policy.catalogIngestionApproved()).isTrue();
        policy.requireCatalogIngestionApproved();
    }

    @Test
    void productionRemainsClosedEvenWithProviderOptInAndAttestation() {
        assertThat(new AniListUsagePolicy(true, ATTESTATION, true, PRODUCTION_DB)
                .catalogIngestionApproved()).isFalse();
        assertThat(new AniListUsagePolicy(true, ATTESTATION, false, ISOLATED_DB)
                .catalogIngestionApproved()).isFalse();
        assertThat(new AniListUsagePolicy(true, "", true, ISOLATED_DB)
                .catalogIngestionApproved()).isFalse();
    }

    @Test
    void mangalivreBroadIngestionIsAlsoClosedWithoutDocumentedScope() {
        var policy = new MangaLivreUsagePolicy(false, ATTESTATION, true, ISOLATED_DB);
        assertThatThrownBy(policy::requireCatalogIngestionApproved)
                .isInstanceOf(ProgressException.class)
                .extracting(error -> ((ProgressException) error).code())
                .isEqualTo("MANGALIVRE_TERMS_APPROVAL_REQUIRED");
    }

    @Test
    void mangalivreUsesTheSameIsolatedApprovalBoundary() {
        assertThat(new MangaLivreUsagePolicy(true, ATTESTATION, true, ISOLATED_DB)
                .catalogIngestionApproved()).isTrue();
        assertThat(new MangaLivreUsagePolicy(true, ATTESTATION, true, PRODUCTION_DB)
                .catalogIngestionApproved()).isFalse();
    }
}
