package com.example.bulkheaddemo.web;

import com.example.bulkheaddemo.core.IsolationMode;
import com.example.bulkheaddemo.model.BulkheadEvent;
import com.example.bulkheaddemo.model.CellScenario;
import com.example.bulkheaddemo.model.CheckoutResult;
import com.example.bulkheaddemo.model.ComparisonScenario;
import com.example.bulkheaddemo.model.IsolationScenario;
import com.example.bulkheaddemo.model.LoadSummary;
import com.example.bulkheaddemo.model.MetricsSnapshot;
import com.example.bulkheaddemo.service.CheckoutService;
import com.example.bulkheaddemo.service.EventLog;
import com.example.bulkheaddemo.service.LoadService;
import com.example.bulkheaddemo.service.MetricsService;
import com.example.bulkheaddemo.service.ScenarioService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api")
public class DemoController {

    private final CheckoutService checkoutService;
    private final LoadService loadService;
    private final ScenarioService scenarioService;
    private final MetricsService metricsService;
    private final EventLog eventLog;

    public DemoController(
            CheckoutService checkoutService,
            LoadService loadService,
            ScenarioService scenarioService,
            MetricsService metricsService,
            EventLog eventLog) {
        this.checkoutService = checkoutService;
        this.loadService = loadService;
        this.scenarioService = scenarioService;
        this.metricsService = metricsService;
        this.eventLog = eventLog;
    }

    @PostMapping("/checkout")
    public ResponseEntity<CheckoutResult> checkout(
            @RequestParam(defaultValue = "acme") String tenant,
            @RequestParam(defaultValue = "BULKHEAD") IsolationMode mode) {
        CheckoutResult result = checkoutService.checkout(tenant, mode);
        return ResponseEntity.status(result.success() ? 200 : 503)
                .header("X-Isolation-Mode", result.mode())
                .header("X-Cell", result.cell())
                .header("X-Degraded", String.valueOf(result.degraded()))
                .body(result);
    }

    @PostMapping("/load")
    public LoadSummary load(
            @RequestParam(defaultValue = "acme") String tenant,
            @RequestParam(defaultValue = "BULKHEAD") IsolationMode mode,
            @RequestParam(defaultValue = "12") int requests) {
        return loadService.run(mode, tenant, requests);
    }

    @PostMapping("/scenarios/isolation")
    public IsolationScenario isolation(
            @RequestParam(defaultValue = "acme") String tenant,
            @RequestParam(defaultValue = "SHARED") IsolationMode mode,
            @RequestParam(defaultValue = "12") int batchSize,
            @RequestParam(defaultValue = "12") int checkouts,
            @RequestParam(defaultValue = "1500") long slowRecommendationsMs) {
        return scenarioService.isolation(
                mode, tenant, batchSize, checkouts, slowRecommendationsMs);
    }

    @PostMapping("/scenarios/compare")
    public ComparisonScenario compare(
            @RequestParam(defaultValue = "acme") String tenant,
            @RequestParam(defaultValue = "12") int batchSize,
            @RequestParam(defaultValue = "12") int checkouts,
            @RequestParam(defaultValue = "1500") long slowRecommendationsMs) {
        return scenarioService.compare(
                tenant, batchSize, checkouts, slowRecommendationsMs);
    }

    @PostMapping("/scenarios/cells")
    public CellScenario cells(
            @RequestParam(defaultValue = "acme") String noisyTenant,
            @RequestParam(defaultValue = "initech") String cellMateTenant,
            @RequestParam(defaultValue = "globex") String quietTenant,
            @RequestParam(defaultValue = "16") int requests,
            @RequestParam(defaultValue = "1500") long slowRecommendationsMs) {
        return scenarioService.cells(
                noisyTenant, cellMateTenant, quietTenant, requests, slowRecommendationsMs);
    }

    @GetMapping("/metrics")
    public MetricsSnapshot metrics() {
        return metricsService.snapshot();
    }

    @GetMapping("/events")
    public List<BulkheadEvent> events(@RequestParam(defaultValue = "30") int limit) {
        return eventLog.recent(limit);
    }
}
