package com.nekoflow.catalog;

import com.nekoflow.auth.CurrentUser;
import java.util.Map;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Sincronização editorial explícita; protegida pelas regras de /api/admin/catalog/**. */
@RestController
@RequestMapping("/api/admin/catalog/mangalivre")
public class MangaLivreCatalogSyncController {
    private final MangaLivreCatalogSyncService sync;
    private final MangaLivreCatalogBatchSyncService batch;

    public MangaLivreCatalogSyncController(MangaLivreCatalogSyncService sync,
                                           MangaLivreCatalogBatchSyncService batch) {
        this.sync = sync;
        this.batch = batch;
    }

    @PostMapping("/{slug}/sync")
    public Map<String, Object> sync(@PathVariable String slug) {
        return sync.sync(slug, CurrentUser.id());
    }

    @PostMapping("/batch/start")
    public Map<String, Object> startBatch() {
        return batch.start(CurrentUser.id());
    }

    @org.springframework.web.bind.annotation.GetMapping("/batch/status")
    public Map<String, Object> batchStatus() {
        return batch.status();
    }

}
