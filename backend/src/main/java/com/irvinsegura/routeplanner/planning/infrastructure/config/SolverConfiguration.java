package com.irvinsegura.routeplanner.planning.infrastructure.config;

import ai.timefold.solver.core.api.score.HardMediumSoftScore;
import ai.timefold.solver.core.api.solver.SolutionManager;
import ai.timefold.solver.core.api.solver.SolverManager;
import ai.timefold.solver.core.config.solver.SolverManagerConfig;
import com.irvinsegura.routeplanner.planning.domain.solver.RoutePlan;
import com.irvinsegura.routeplanner.planning.domain.solver.RoutingSolverConfig;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * The optimizer shared by every organization. Each job runs on its own thread; jobs beyond the parallel count wait in
 * line. The time limit set here is replaced by each scenario's own.
 */
@Configuration(proxyBeanMethods = false)
class SolverConfiguration {

    @Bean(destroyMethod = "close")
    SolverManager<RoutePlan> solverManager(
            @Value("${routeplanner.planning.parallel-solvers:AUTO}") String parallelSolvers) {
        return SolverManager.create(RoutingSolverConfig.create(Duration.ofSeconds(60), Duration.ofSeconds(60)),
                new SolverManagerConfig().withParallelSolverCount(parallelSolvers));
    }

    @Bean
    SolutionManager<RoutePlan, HardMediumSoftScore> solutionManager(SolverManager<RoutePlan> solverManager) {
        return SolutionManager.create(solverManager);
    }
}
