package com.nekoflow.catalog;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/catalog")
public class CatalogController {

    private final WorkRepository works;
    private final LanguageAvailabilityService languages;

    public CatalogController(WorkRepository works, LanguageAvailabilityService languages) {
        this.works = works;
        this.languages = languages;
    }

    @GetMapping("/search")
    public List<Map<String, Object>> search(@RequestParam(defaultValue = "") String q,
                                            @RequestParam(defaultValue = "10") int limit) {
        int capped = Math.min(Math.max(limit, 1), 50);
        return (staff() ? works.search(q, capped) : works.searchPublic(q, capped)).stream().map(Work::view).toList();
    }

    /** Catálogo completo no formato da busca global (inclui obras cadastradas pela equipe). */
    @GetMapping("/all")
    public List<Map<String, Object>> all() {
        Map<Long, Map<String, String>> langs = languages.byWork();
        return works.searchPublic("", 100_000).stream().map(w -> {
            Map<String, Object> m = new java.util.LinkedHashMap<>();
            m.put("id", w.id());
            m.put("title", w.title());
            m.put("alt", w.altTitles());
            m.put("cover", w.cover());
            m.put("banner", w.banner());
            m.put("kind", w.kind());
            m.put("webtoon", w.webtoon());
            m.put("year", w.year());
            m.put("eps", "anime".equals(w.kind()) ? w.totalUnits() : null);
            m.put("ch", w.isAnimation() ? null : w.totalUnits());
            m.put("pop", w.popularity() == null ? 1 : w.popularity());
            m.put("status", w.airingStatus());
            m.put("href", w.href());
            // Idiomas do site em que dá para ver/ler: {"pt-BR":"dub,sub","en":"sub"}; vazio = nada disponível ainda.
            m.put("langs", langs.getOrDefault(w.id(), Map.of()));
            return m;
        }).toList();
    }

    @GetMapping("/works/{id}")
    public Map<String, Object> get(@PathVariable long id) {
        return (staff() ? works.find(id) : works.findPublic(id))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Obra não encontrada."))
                .view();
    }

    @GetMapping("/{section}/{slug}")
    public Map<String, Object> bySlug(@PathVariable String section, @PathVariable String slug) {
        if (!"animes".equals(section) && !"leituras".equals(section)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Obra não encontrada.");
        }
        Optional<Work> work = staff() ? works.findBySlug(section, slug) : works.findPublicBySlug(section, slug);
        return work.orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Obra não encontrada."))
                .view();
    }

    /** Editores continuam vendo rascunhos (pré-visualização e vínculo de pedidos). */
    private static boolean staff() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return auth != null && auth.getAuthorities().stream().anyMatch(a -> "ROLE_EDITOR".equals(a.getAuthority()));
    }
}
