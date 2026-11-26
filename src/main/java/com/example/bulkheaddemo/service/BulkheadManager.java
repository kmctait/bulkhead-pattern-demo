package com.example.bulkheaddemo.service;

import com.example.bulkheaddemo.config.BulkheadProperties;
import com.example.bulkheaddemo.core.Bulkhead;
import com.example.bulkheaddemo.core.BulkheadGroup;
import com.example.bulkheaddemo.core.Dependency;
import com.example.bulkheaddemo.core.IsolationMode;
import com.example.bulkheaddemo.model.GroupSnapshot;
import org.springframework.stereotype.Service;

import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Builds and resolves the three isolation layouts:
 *
 * <ul>
 *   <li>{@code shared} - one pool for every dependency (the failure mode)</li>
 *   <li>{@code bulkhead} - one pool per dependency (consumer-side isolation)</li>
 *   <li>{@code cell-a} / {@code cell-b} - per-dependency pools inside each cell
 *       (service-side / tenant isolation)</li>
 * </ul>
 */
@Service
public class BulkheadManager {

    private static final List<Dependency> DEPENDENCIES = List.of(Dependency.values());

    private final Map<String, BulkheadGroup> groups = new LinkedHashMap<>();
    private final Map<String, List<String>> cells = new LinkedHashMap<>();
    private final Map<String, String> tenantCells = new LinkedHashMap<>();

    private volatile int maxConcurrent;
    private volatile int maxQueue;
    private volatile long maxWaitMs;

    public BulkheadManager(BulkheadProperties properties) {
        validate(properties.maxConcurrent(), properties.maxQueue(), properties.maxWaitMs());

        this.maxConcurrent = properties.maxConcurrent();
        this.maxQueue = properties.maxQueue();
        this.maxWaitMs = properties.maxWaitMs();

        int sharedCapacity = maxConcurrent * DEPENDENCIES.size();
        int sharedQueue = maxQueue * DEPENDENCIES.size();
        Bulkhead shared = new Bulkhead("shared", sharedCapacity, sharedQueue, maxWaitMs);
        Map<Dependency, Bulkhead> sharedMap = new EnumMap<>(Dependency.class);
        DEPENDENCIES.forEach(dependency -> sharedMap.put(dependency, shared));
        groups.put("shared", new BulkheadGroup("shared", IsolationMode.SHARED.name(), sharedMap));

        groups.put("bulkhead",
                isolatedGroup("bulkhead", IsolationMode.BULKHEAD.name()));

        Map<String, BulkheadProperties.Cell> configuredCells =
                properties.cells() == null ? Map.of() : properties.cells();
        if (configuredCells.isEmpty()) {
            throw new IllegalArgumentException("At least one cell must be configured");
        }

        configuredCells.forEach((cellName, cell) -> {
            List<String> tenants = cell.tenants() == null ? List.of() : List.copyOf(cell.tenants());
            if (tenants.isEmpty()) {
                throw new IllegalArgumentException("Cell " + cellName + " must contain at least one tenant");
            }
            cells.put(cellName, tenants);
            groups.put(cellName, isolatedGroup(cellName, IsolationMode.CELL.name()));
            tenants.forEach(tenant -> {
                String previous = tenantCells.put(tenant, cellName);
                if (previous != null) {
                    throw new IllegalArgumentException(
                            "Tenant " + tenant + " appears in both " + previous + " and " + cellName);
                }
            });
        });
    }

    private BulkheadGroup isolatedGroup(String name, String mode) {
        Map<Dependency, Bulkhead> map = new EnumMap<>(Dependency.class);
        for (Dependency dependency : DEPENDENCIES) {
            map.put(dependency, new Bulkhead(
                    name + ":" + dependency.id(), maxConcurrent, maxQueue, maxWaitMs));
        }
        return new BulkheadGroup(name, mode, map);
    }

    public BulkheadGroup resolve(IsolationMode mode, String tenant) {
        return switch (mode) {
            case SHARED -> groups.get("shared");
            case BULKHEAD -> groups.get("bulkhead");
            case CELL -> {
                String cell = requireTenant(tenant);
                yield groups.get(cell);
            }
        };
    }

    public String requireTenant(String tenant) {
        String cell = tenantCells.get(tenant);
        if (cell == null) {
            throw new IllegalArgumentException("Unknown tenant: " + tenant);
        }
        return cell;
    }

    public synchronized void applyConfig(int newMaxConcurrent, int newMaxQueue, long newMaxWaitMs) {
        validate(newMaxConcurrent, newMaxQueue, newMaxWaitMs);

        Bulkhead shared = groups.get("shared").forDependency(Dependency.INVENTORY);
        shared.resize(newMaxConcurrent * DEPENDENCIES.size());
        shared.setMaxQueue(newMaxQueue * DEPENDENCIES.size());
        shared.setMaxWaitMs(newMaxWaitMs);

        for (Map.Entry<String, BulkheadGroup> entry : groups.entrySet()) {
            if ("shared".equals(entry.getKey())) {
                continue;
            }
            for (Bulkhead bulkhead : entry.getValue().distinctBulkheads()) {
                bulkhead.resize(newMaxConcurrent);
                bulkhead.setMaxQueue(newMaxQueue);
                bulkhead.setMaxWaitMs(newMaxWaitMs);
            }
        }

        this.maxConcurrent = newMaxConcurrent;
        this.maxQueue = newMaxQueue;
        this.maxWaitMs = newMaxWaitMs;
    }

    public List<GroupSnapshot> groupsSnapshot() {
        return groups.values().stream()
                .map(group -> new GroupSnapshot(
                        group.name(),
                        group.mode(),
                        group.distinctBulkheads().stream()
                                .map(bulkhead -> bulkhead.snapshot(group.name()))
                                .toList()))
                .toList();
    }

    public synchronized boolean resetMetrics() {
        List<Bulkhead> all = allBulkheads();
        if (all.stream().anyMatch(bulkhead -> !bulkhead.idle())) {
            return false;
        }
        all.forEach(Bulkhead::resetMetrics);
        return true;
    }

    public int totalInFlight() {
        return allBulkheads().stream().mapToInt(Bulkhead::inFlight).sum();
    }

    public int totalWaiting() {
        return allBulkheads().stream().mapToInt(Bulkhead::waiting).sum();
    }

    private List<Bulkhead> allBulkheads() {
        return groups.values().stream()
                .flatMap(group -> group.distinctBulkheads().stream())
                .distinct()
                .toList();
    }

    public int maxConcurrent() {
        return maxConcurrent;
    }

    public int maxQueue() {
        return maxQueue;
    }

    public long maxWaitMs() {
        return maxWaitMs;
    }

    public Map<String, List<String>> cells() {
        Map<String, List<String>> copy = new LinkedHashMap<>();
        cells.forEach((name, tenants) -> copy.put(name, List.copyOf(tenants)));
        return copy;
    }

    public Map<String, String> tenantCells() {
        return Map.copyOf(tenantCells);
    }

    private static void validate(int maxConcurrent, int maxQueue, long maxWaitMs) {
        if (maxConcurrent < 1 || maxConcurrent > 16) {
            throw new IllegalArgumentException("maxConcurrent must be between 1 and 16");
        }
        if (maxQueue < 0 || maxQueue > 100) {
            throw new IllegalArgumentException("maxQueue must be between 0 and 100");
        }
        if (maxWaitMs < 0 || maxWaitMs > 5_000) {
            throw new IllegalArgumentException("maxWaitMs must be between 0 and 5000");
        }
    }
}
