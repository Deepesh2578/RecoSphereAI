package com.recosherai.identity.security;

import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.stereotype.Service;

import com.recosherai.identity.config.SecurityProperties;

/**
 * Small in-memory fixed-window limiter for authentication endpoints. It is
 * deliberately process-local: it resets on restart and does not coordinate
 * across instances. That is adequate for this single-node local build and is
 * documented as a limitation.
 */
@Service
public class RateLimitService {

    private final SecurityProperties properties;
    private final Clock clock;
    private final Map<String, Window> windows = new ConcurrentHashMap<>();

    public RateLimitService(SecurityProperties properties, Clock clock) {
        this.properties = properties;
        this.clock = clock;
    }

    public boolean tryAcquire(String key, int limit) {
        Instant now = clock.instant();
        if (!windows.containsKey(key) && windows.size() >= properties.rateLimitMaxKeys()) {
            purgeExpired(now);
            if (windows.size() >= properties.rateLimitMaxKeys()) {
                return false;
            }
        }

        Window updated = windows.compute(key, (ignored, existing) -> {
            if (existing == null || !now.isBefore(
                    existing.start().plus(properties.rateLimitWindow()))) {
                return new Window(now, 1);
            }
            return new Window(existing.start(), existing.count() + 1);
        });
        return updated.count() <= limit;
    }

    public long retryAfterSeconds() {
        return Math.max(1, properties.rateLimitWindow().toSeconds());
    }

    int trackedKeys() {
        return windows.size();
    }

    private void purgeExpired(Instant now) {
        windows.entrySet().removeIf(entry ->
                !now.isBefore(entry.getValue().start()
                        .plus(properties.rateLimitWindow())));
    }

    private record Window(Instant start, int count) {
    }
}
