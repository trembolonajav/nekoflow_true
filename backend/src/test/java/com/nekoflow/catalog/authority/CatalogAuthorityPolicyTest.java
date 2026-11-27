package com.nekoflow.catalog.authority;

import static com.nekoflow.catalog.authority.CatalogAuthorityPolicy.Actor.*;
import static com.nekoflow.catalog.authority.CatalogAuthorityPolicy.Decision.*;
import static com.nekoflow.catalog.authority.CatalogAuthorityPolicy.Entity.*;
import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class CatalogAuthorityPolicyTest {
    @Test
    void enforcesScopeLocksAndProviderOwnership() {
        assertThat(CatalogAuthorityPolicy.decide(SUSHI, SEASON, "title", false, true)).isEqualTo(DENY_SCOPE);
        assertThat(CatalogAuthorityPolicy.decide(HIANIME, WORK, "visibility", false, true)).isEqualTo(DENY_SCOPE);
        assertThat(CatalogAuthorityPolicy.decide(SUSHI, EPISODE, "absolute_number", false, true)).isEqualTo(DENY_SCOPE);
        assertThat(CatalogAuthorityPolicy.decide(ANILIST, WORK, "title", true, false)).isEqualTo(DENY_LOCK);
        assertThat(CatalogAuthorityPolicy.decide(ANILIST, WORK, "title", false, false)).isEqualTo(ALLOW);
        assertThat(CatalogAuthorityPolicy.decide(SUSHI, EPISODE_SOURCE, "source_url", false, false)).isEqualTo(DENY_OWNERSHIP);
        assertThat(CatalogAuthorityPolicy.decide(SUSHI, EPISODE_SOURCE, "source_url", false, true)).isEqualTo(ALLOW);
        assertThat(CatalogAuthorityPolicy.decide(AVAILABILITY_SERVICE, EPISODE, "availability", false, false)).isEqualTo(ALLOW);
        assertThat(CatalogAuthorityPolicy.decide(HIANIME, EPISODE, "availability", false, true)).isEqualTo(DENY_SCOPE);
        assertThat(CatalogAuthorityPolicy.decide(CATALOG_MAINTENANCE, WORK, "title", true, false)).isEqualTo(DENY_LOCK);
    }
}
