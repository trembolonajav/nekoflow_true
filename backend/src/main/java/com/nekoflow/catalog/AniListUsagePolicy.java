package com.nekoflow.catalog;

import com.nekoflow.progress.ProgressException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/** Bloqueia ingestão de catálogo até existir autorização explícita e documentada do AniList. */
@Component
public class AniListUsagePolicy {
    private final boolean catalogIngestionApproved;

    public AniListUsagePolicy(
            @Value("${nekoflow.anilist.catalog-ingestion-approved:false}") boolean providerApproved,
            @Value("${nekoflow.licensing.operator-attestation-reference:}") String attestationReference,
            @Value("${nekoflow.licensing.isolated-rebuild-enabled:false}") boolean isolatedRebuildEnabled,
            @Value("${spring.datasource.url:}") String datasourceUrl) {
        this.catalogIngestionApproved = LicensedIngestionGuard.approved(providerApproved,
                attestationReference, isolatedRebuildEnabled, datasourceUrl);
    }

    public boolean catalogIngestionApproved() {
        return catalogIngestionApproved;
    }

    public void requireCatalogIngestionApproved() {
        if (!catalogIngestionApproved) {
            throw new ProgressException(HttpStatus.CONFLICT, "ANILIST_TERMS_APPROVAL_REQUIRED",
                    "A ingestão AniList exige aceite explícito e execução em homologação isolada autorizada.");
        }
    }
}
