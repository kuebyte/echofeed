package com.echofeed.pool.config;

import com.echofeed.pool.config.ConditionalOnPoolRole.PoolRole;
import com.echofeed.pool.service.MigrationService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * 服务就绪后执行旧版主发现流倒排索引冷启动幂等迁移（仅在 API 角色启用且配置开关开启时运行）。
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnPoolRole(PoolRole.API)
public class PoolStartupMigrationRunner {

    private final MigrationService migrationService;
    private final PoolProperties poolProperties;

    @EventListener(ApplicationReadyEvent.class)
    public void onReady() {
        if (!poolProperties.isStartupMigrationEnabled()) {
            return;
        }
        try {
            migrationService.migrateDiscoverInvertedIfNeeded();
        } catch (Exception ex) {
            log.warn("[pool-migration] 冷启动迁移执行异常（不阻断服务启动）: {}", ex.getMessage());
        }
    }
}
