package com.nekoflow.catalog;

import org.springframework.context.annotation.Configuration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.EnableScheduling;

/** Tarefas periódicas (nova tentativa de sincronização com o AniList). */
@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "nekoflow.scheduling.enabled", havingValue = "true", matchIfMissing = true)
class SchedulingConfig {
}
