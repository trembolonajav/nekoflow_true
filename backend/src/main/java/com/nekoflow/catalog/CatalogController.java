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
    private final CatalogExploreService explore;

    public CatalogController(WorkRepository works, CatalogExploreService explore) {
        this.works = works;
        this.explore = explore;
    }

    /** Busca e Explorar paginados no banco: cards da página + contagem por tipo. */
    @GetMapping("/explore")
    public Map<String, Object> explore(@RequestParam(defaultValue = "") String q,
                                       @RequestParam(defaultValue = "todos") String kind,
                                       @RequestParam(required = false) List<String> genre,
                                       @RequestParam(required = false) List<String> theme,
                                       @RequestParam(required = false) String status,
                                       @RequestParam(required = false) String origin,
                                       @RequestParam(required = false) Integer yearFrom,
                                       @RequestParam(required = false) Integer yearTo,
                                       @RequestParam(required = false) Integer minScore,
                                       @RequestParam(defaultValue = "false") boolean vertical,
                                       @RequestParam(required = false) String dub,
                                       @RequestParam(required = false) String lang,
                                       @RequestParam(required = false) Integer epMin,
                                       @RequestParam(required = false) Integer epMax,
                                       @RequestParam(defaultValue = "pop") String sort,
                                       @RequestParam(defaultValue = "0") int page,
                                       @RequestParam(defaultValue = "24") int size) {
        return explore.explore(new CatalogExploreService.Query(q, kind, genre, theme, status, origin, yearFrom,
                yearTo, minScore, vertical, dub, lang, epMin, epMax, sort, page, size));
    }

    @GetMapping("/search")
    public List<Map<String, Object>> search(@RequestParam(defaultValue = "") String q,
                                            @RequestParam(defaultValue = "10") int limit) {
        int capped = Math.min(Math.max(limit, 1), 50);
        return (staff() ? works.search(q, capped) : works.searchPublic(q, capped)).stream().map(Work::view).toList();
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
