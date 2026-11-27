package com.nekoflow.catalog;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Planejador puro do catálogo V2. Não chama provedores nem grava no banco: transforma lançamentos
 * já autorizados em uma proposta revisável de obras e temporadas.
 */
public final class CanonicalCatalogPlanner {
    private CanonicalCatalogPlanner() {}

    public enum Relation { NONE, DIRECT_CONTINUATION, PREQUEL_CONTEXT, REMAKE, SPIN_OFF }

    public record Release(long anilistId, String title, String format, Integer seasonYear,
                          LocalDate startDate, LocalDate endDate, String status,
                          String confirmedSeriesKey, Relation relation,
                          boolean authorizedContentAvailable) {}

    public record PlannedRelease(long anilistId, int editorialOrder, boolean contextOnly) {}

    public record PlannedWork(String canonicalKey, String title, String kind, String visibility,
                              List<PlannedRelease> releases) {}

    public record Rejected(Long anilistId, String reason) {}

    public record Plan(List<PlannedWork> works, List<Rejected> rejected) {}

    public static Plan plan(List<Release> input, LocalDate scopeStart, LocalDate scopeEnd) {
        List<Rejected> rejected = new ArrayList<>();
        List<Release> valid = new ArrayList<>();
        Set<Long> ids = new HashSet<>();
        for (Release release : input == null ? List.<Release>of() : input) {
            if (release == null || release.anilistId() <= 0 || blank(release.title())
                    || blank(release.format()) || release.startDate() == null) {
                rejected.add(new Rejected(release == null ? null : release.anilistId(), "INVALID_IDENTITY"));
            } else if (!ids.add(release.anilistId())) {
                rejected.add(new Rejected(release.anilistId(), "DUPLICATE_ANILIST_ID"));
            } else {
                valid.add(release);
            }
        }

        Set<String> relevantSeries = new HashSet<>();
        for (Release release : valid) {
            if (relevant(release, scopeStart, scopeEnd) && !blank(release.confirmedSeriesKey())) {
                relevantSeries.add(release.confirmedSeriesKey());
            }
        }

        Map<String, List<Release>> groups = new LinkedHashMap<>();
        for (Release release : valid) {
            boolean relevant = relevant(release, scopeStart, scopeEnd);
            boolean context = !blank(release.confirmedSeriesKey())
                    && relevantSeries.contains(release.confirmedSeriesKey());
            if (!relevant && !context) continue;
            String key = groupingKey(release);
            groups.computeIfAbsent(key, ignored -> new ArrayList<>()).add(release);
        }

        List<PlannedWork> works = new ArrayList<>();
        for (var entry : groups.entrySet()) {
            List<Release> releases = entry.getValue();
            releases.sort(Comparator.comparing(Release::startDate).thenComparingLong(Release::anilistId));
            List<PlannedRelease> planned = new ArrayList<>();
            boolean content = false;
            for (int i = 0; i < releases.size(); i++) {
                Release release = releases.get(i);
                boolean contextOnly = !relevant(release, scopeStart, scopeEnd);
                planned.add(new PlannedRelease(release.anilistId(), i + 1, contextOnly));
                content |= release.authorizedContentAvailable() && !contextOnly;
            }
            Release first = releases.get(0);
            works.add(new PlannedWork(entry.getKey(), first.title(), kind(first.format()),
                    content ? "REVIEW" : "DRAFT", List.copyOf(planned)));
        }
        return new Plan(List.copyOf(works), List.copyOf(rejected));
    }

    private static boolean relevant(Release release, LocalDate first, LocalDate last) {
        LocalDate end = release.endDate();
        if (end != null) return !release.startDate().isAfter(last) && !end.isBefore(first);
        return !release.startDate().isAfter(last)
                && ("RELEASING".equals(release.status()) || !release.startDate().isBefore(first));
    }

    private static String groupingKey(Release release) {
        if (separate(release) || blank(release.confirmedSeriesKey())) {
            return "release:" + release.anilistId();
        }
        return "series:" + release.confirmedSeriesKey();
    }

    private static boolean separate(Release release) {
        return Set.of("MOVIE", "OVA", "SPECIAL", "MUSIC").contains(release.format())
                || release.relation() == Relation.REMAKE || release.relation() == Relation.SPIN_OFF;
    }

    private static String kind(String format) {
        return switch (format) {
            case "MOVIE" -> "MOVIE";
            case "OVA" -> "OVA";
            case "SPECIAL" -> "SPECIAL";
            default -> "SERIES";
        };
    }

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }
}
