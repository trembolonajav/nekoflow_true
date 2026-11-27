package com.nekoflow.catalog;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class CanonicalCatalogPlannerTest {
    private static final LocalDate FIRST = LocalDate.of(2025, 1, 1);
    private static final LocalDate LAST = LocalDate.of(2026, 11, 25);

    @Test
    void includesOlderOngoingSeriesAndOrdersReleasesByDateNotSeasonYear() {
        var plan = CanonicalCatalogPlanner.plan(List.of(
                release(100, "Série contínua", "TV", 1999, LocalDate.of(1999, 10, 20), null,
                        "RELEASING", "continuous", CanonicalCatalogPlanner.Relation.NONE, true),
                release(101, "Série recente", "TV", 2026, LocalDate.of(2026, 4, 1), null,
                        "RELEASING", "recent", CanonicalCatalogPlanner.Relation.NONE, true),
                release(102, "Parte A", "TV", 2026, LocalDate.of(2025, 1, 1), LocalDate.of(2025, 3, 1),
                        "FINISHED", "multi", CanonicalCatalogPlanner.Relation.NONE, true),
                release(103, "Parte B", "TV", 2025, LocalDate.of(2026, 1, 1), null,
                        "RELEASING", "multi", CanonicalCatalogPlanner.Relation.DIRECT_CONTINUATION, true)
        ), FIRST, LAST);

        assertThat(plan.works()).hasSize(3);
        var multi = plan.works().stream().filter(w -> w.canonicalKey().equals("series:multi")).findFirst().orElseThrow();
        assertThat(multi.releases()).extracting(CanonicalCatalogPlanner.PlannedRelease::anilistId)
                .containsExactly(102L, 103L);
        assertThat(multi.releases()).extracting(CanonicalCatalogPlanner.PlannedRelease::editorialOrder)
                .containsExactly(1, 2);
        assertThat(plan.works()).allMatch(w -> w.visibility().equals("REVIEW"));
    }

    @Test
    void keepsMoviesRemakesSpinOffsAndUnconfirmedSequelsSeparate() {
        var plan = CanonicalCatalogPlanner.plan(List.of(
                release(200, "Série", "TV", 2025, FIRST, null, "RELEASING", "family",
                        CanonicalCatalogPlanner.Relation.NONE, true),
                release(201, "Filme", "MOVIE", 2025, FIRST.plusMonths(1), FIRST.plusMonths(1), "FINISHED", "family",
                        CanonicalCatalogPlanner.Relation.DIRECT_CONTINUATION, true),
                release(202, "Remake", "TV", 2026, FIRST.plusYears(1), null, "RELEASING", "family",
                        CanonicalCatalogPlanner.Relation.REMAKE, true),
                release(203, "Sequência sem identidade confirmada", "TV", 2026, FIRST.plusYears(1), null,
                        "RELEASING", null, CanonicalCatalogPlanner.Relation.DIRECT_CONTINUATION, true)
        ), FIRST, LAST);

        assertThat(plan.works()).extracting(CanonicalCatalogPlanner.PlannedWork::canonicalKey)
                .containsExactlyInAnyOrder("series:family", "release:201", "release:202", "release:203");
    }

    @Test
    void keepsContextDraftsRejectsBadIdentityAndNeverPublishesEmptyWork() {
        var plan = CanonicalCatalogPlanner.plan(List.of(
                release(300, "Parte antiga", "TV", 2018, LocalDate.of(2018, 1, 1), LocalDate.of(2018, 3, 1),
                        "FINISHED", "context", CanonicalCatalogPlanner.Relation.PREQUEL_CONTEXT, false),
                release(301, "Parte nova", "TV", 2025, FIRST, FIRST.plusMonths(3),
                        "FINISHED", "context", CanonicalCatalogPlanner.Relation.DIRECT_CONTINUATION, false),
                release(301, "Duplicada", "TV", 2025, FIRST, null,
                        "RELEASING", "duplicate", CanonicalCatalogPlanner.Relation.NONE, true),
                release(0, "Sem ID", "TV", 2025, FIRST, null,
                        "RELEASING", "invalid", CanonicalCatalogPlanner.Relation.NONE, true)
        ), FIRST, LAST);

        var context = plan.works().stream().filter(w -> w.canonicalKey().equals("series:context")).findFirst().orElseThrow();
        assertThat(context.visibility()).isEqualTo("DRAFT");
        assertThat(context.releases().get(0).contextOnly()).isTrue();
        assertThat(plan.rejected()).extracting(CanonicalCatalogPlanner.Rejected::reason)
                .containsExactlyInAnyOrder("DUPLICATE_ANILIST_ID", "INVALID_IDENTITY");
        assertThat(plan.works()).noneMatch(w -> w.visibility().equals("PUBLISHED"));
    }

    private static CanonicalCatalogPlanner.Release release(long id, String title, String format, Integer seasonYear,
                                                            LocalDate start, LocalDate end, String status,
                                                            String key, CanonicalCatalogPlanner.Relation relation,
                                                            boolean content) {
        return new CanonicalCatalogPlanner.Release(id, title, format, seasonYear, start, end, status, key,
                relation, content);
    }
}
