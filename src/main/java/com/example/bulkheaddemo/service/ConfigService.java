package com.example.bulkheaddemo.service;

import com.example.bulkheaddemo.model.BulkheadConfig;
import com.example.bulkheaddemo.model.BulkheadConfigRequest;
import org.springframework.stereotype.Service;

@Service
public class ConfigService {

    private final BulkheadManager bulkheads;
    private final DependencySimulator simulator;

    public ConfigService(BulkheadManager bulkheads, DependencySimulator simulator) {
        this.bulkheads = bulkheads;
        this.simulator = simulator;
    }

    public BulkheadConfig current() {
        return new BulkheadConfig(
                bulkheads.maxConcurrent(),
                bulkheads.maxQueue(),
                bulkheads.maxWaitMs(),
                simulator.downstreamTimeoutMs(),
                simulator.snapshot(),
                bulkheads.cells(),
                bulkheads.tenantCells());
    }

    public BulkheadConfig update(BulkheadConfigRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("Configuration body is required");
        }
        simulator.validateUpdate(request.latencies(), request.downstreamTimeoutMs());
        bulkheads.applyConfig(request.maxConcurrent(), request.maxQueue(), request.maxWaitMs());
        simulator.update(request.latencies(), request.downstreamTimeoutMs());
        return current();
    }
}
