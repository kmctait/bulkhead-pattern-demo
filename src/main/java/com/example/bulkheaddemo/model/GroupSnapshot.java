package com.example.bulkheaddemo.model;

import com.example.bulkheaddemo.core.BulkheadSnapshot;

import java.util.List;

public record GroupSnapshot(
        String group,
        String mode,
        List<BulkheadSnapshot> bulkheads) {
}
