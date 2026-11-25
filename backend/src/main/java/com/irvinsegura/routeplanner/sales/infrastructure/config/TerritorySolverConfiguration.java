package com.irvinsegura.routeplanner.sales.infrastructure.config;

import ai.timefold.solver.core.api.solver.SolverManager;
import ai.timefold.solver.core.config.solver.SolverManagerConfig;
import com.irvinsegura.routeplanner.sales.domain.solver.TerritorySolution;
import com.irvinsegura.routeplanner.sales.domain.solver.TerritorySolverConfig;
import java.time.Duration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * The territory optimizer. Territories are redrawn a few times a year, so one at a time is enough; the time limit
 * set here is replaced by each plan's own. TerritoryService turns a second plan away while one is drawn, rather than
 * queueing it here behind another organization's.
 */
@Configuration(proxyBeanMethods = false)
class TerritorySolverConfiguration {

    @Bean(destroyMethod = "close")
    SolverManager<TerritorySolution> territorySolverManager() {
        return SolverManager.create(TerritorySolverConfig.create(Duration.ofSeconds(60)),
                new SolverManagerConfig().withParallelSolverCount("1"));
    }
}
