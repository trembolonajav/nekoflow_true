package com.nekoflow.catalog;

import java.util.Arrays;
import java.util.Locale;

/** Reúne as condições mínimas para uma ingestão licenciada em homologação isolada. */
final class LicensedIngestionGuard {
    static final String OPERATOR_ATTESTATION_REFERENCE = "operator-attestation-2026-11-25";

    private LicensedIngestionGuard() {
    }

    static boolean approved(boolean providerApproved, String attestationReference,
            boolean isolatedRebuildEnabled, String datasourceUrl) {
        return providerApproved
                && isolatedRebuildEnabled
                && OPERATOR_ATTESTATION_REFERENCE.equals(attestationReference)
                && isIsolatedDatabase(datasourceUrl);
    }

    static boolean isIsolatedDatabase(String datasourceUrl) {
        if (datasourceUrl == null || datasourceUrl.isBlank()) return false;
        String withoutQuery = datasourceUrl.split("\\?", 2)[0];
        int slash = withoutQuery.lastIndexOf('/');
        if (slash < 0 || slash == withoutQuery.length() - 1) return false;
        String database = withoutQuery.substring(slash + 1).toLowerCase(Locale.ROOT);
        return Arrays.stream(database.split("[_-]"))
                .anyMatch(token -> token.equals("homolog")
                        || token.equals("isolated")
                        || token.equals("reset"));
    }
}
