package com.example.bulkheaddemo.service;

import com.example.bulkheaddemo.model.BulkheadEvent;
import org.springframework.stereotype.Component;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;

@Component
public class EventLog {

    private static final int MAX_EVENTS = 200;

    private final Deque<BulkheadEvent> events = new ArrayDeque<>();

    public synchronized void add(BulkheadEvent event) {
        events.addFirst(event);
        while (events.size() > MAX_EVENTS) {
            events.removeLast();
        }
    }

    public synchronized List<BulkheadEvent> recent(int limit) {
        int capped = Math.max(1, Math.min(limit, MAX_EVENTS));
        return events.stream().limit(capped).toList();
    }
}
