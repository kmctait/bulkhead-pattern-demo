package com.example.bulkheaddemo.model;

public record CellScenario(
        String noisyTenant,
        String cellMateTenant,
        String quietTenant,
        String noisyCell,
        String cellMateCell,
        String quietCell,
        long slowRecommendationsMs,
        LoadSummary noisyLoad,
        CheckoutResult cellMateCheckout,
        CheckoutResult quietCheckout,
        long wallMs,
        String verdict) {
}
