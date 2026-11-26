package com.example.bulkheaddemo.web;

import com.example.bulkheaddemo.model.BulkheadConfig;
import com.example.bulkheaddemo.model.BulkheadConfigRequest;
import com.example.bulkheaddemo.service.BulkheadManager;
import com.example.bulkheaddemo.service.ConfigService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/admin")
public class AdminController {

    private final ConfigService configService;
    private final BulkheadManager bulkheads;

    public AdminController(ConfigService configService, BulkheadManager bulkheads) {
        this.configService = configService;
        this.bulkheads = bulkheads;
    }

    @GetMapping("/config")
    public BulkheadConfig config() {
        return configService.current();
    }

    @PutMapping("/config")
    public BulkheadConfig updateConfig(@RequestBody BulkheadConfigRequest request) {
        return configService.update(request);
    }

    @PostMapping("/reset")
    public ResponseEntity<Map<String, Object>> reset() {
        boolean reset = bulkheads.resetMetrics();
        if (!reset) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(Map.of("error", "Cannot reset while calls are in flight or queued"));
        }
        return ResponseEntity.ok(Map.of("reset", true));
    }
}
