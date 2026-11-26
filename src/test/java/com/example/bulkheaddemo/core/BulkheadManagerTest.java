package com.example.bulkheaddemo.core;

import com.example.bulkheaddemo.config.BulkheadProperties;
import com.example.bulkheaddemo.service.BulkheadManager;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BulkheadManagerTest {

    private static BulkheadManager manager() {
        return new BulkheadManager(new BulkheadProperties(
                4, 8, 300, 1000,
                Map.of("inventory", 80L, "pricing", 120L, "recommendations", 1500L),
                Map.of(
                        "cell-a", new BulkheadProperties.Cell(List.of("acme", "initech")),
                        "cell-b", new BulkheadProperties.Cell(List.of("globex", "umbrella")))));
    }

    @Test
    void sharedGroupUsesOnePoolAndBulkheadGroupUsesOnePerDependency() {
        BulkheadManager manager = manager();

        BulkheadGroup shared = manager.resolve(IsolationMode.SHARED, "acme");
        BulkheadGroup bulkhead = manager.resolve(IsolationMode.BULKHEAD, "acme");

        assertThat(shared.distinctBulkheads()).hasSize(1);
        assertThat(shared.forDependency(Dependency.INVENTORY))
                .isSameAs(shared.forDependency(Dependency.PRICING));
        assertThat(bulkhead.distinctBulkheads()).hasSize(3);
        assertThat(bulkhead.forDependency(Dependency.INVENTORY))
                .isNotSameAs(bulkhead.forDependency(Dependency.PRICING));
    }

    @Test
    void cellModeResolvesTheTenantsCell() {
        BulkheadManager manager = manager();

        assertThat(manager.resolve(IsolationMode.CELL, "acme").name()).isEqualTo("cell-a");
        assertThat(manager.resolve(IsolationMode.CELL, "initech").name()).isEqualTo("cell-a");
        assertThat(manager.resolve(IsolationMode.CELL, "globex").name()).isEqualTo("cell-b");
        assertThat(manager.requireTenant("umbrella")).isEqualTo("cell-b");
    }

    @Test
    void sharedCapacityMatchesTheTotalOfThePerDependencyPools() {
        BulkheadManager manager = manager();

        int shared = manager.resolve(IsolationMode.SHARED, "acme")
                .forDependency(Dependency.INVENTORY).maxConcurrent();
        int isolated = manager.resolve(IsolationMode.BULKHEAD, "acme")
                .distinctBulkheads().stream().mapToInt(Bulkhead::maxConcurrent).sum();

        assertThat(shared).isEqualTo(isolated);
    }

    @Test
    void resizingUpdatesEveryPool() {
        BulkheadManager manager = manager();
        manager.applyConfig(6, 10, 200);

        Bulkhead shared = manager.resolve(IsolationMode.SHARED, "acme")
                .forDependency(Dependency.INVENTORY);
        Bulkhead isolated = manager.resolve(IsolationMode.BULKHEAD, "acme")
                .forDependency(Dependency.INVENTORY);

        assertThat(shared.maxConcurrent()).isEqualTo(18);
        assertThat(shared.maxQueue()).isEqualTo(30);
        assertThat(isolated.maxConcurrent()).isEqualTo(6);
        assertThat(isolated.maxQueue()).isEqualTo(10);
        assertThat(isolated.maxWaitMs()).isEqualTo(200);
    }

    @Test
    void rejectsUnknownTenantsAndDuplicateCellMembership() {
        BulkheadManager manager = manager();
        assertThatThrownBy(() -> manager.requireTenant("nobody"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Unknown tenant");

        assertThatThrownBy(() -> new BulkheadManager(new BulkheadProperties(
                4, 8, 300, 1000,
                Map.of(),
                Map.of("a", new BulkheadProperties.Cell(List.of("same")),
                        "b", new BulkheadProperties.Cell(List.of("same"))))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("appears in both");
    }
}
