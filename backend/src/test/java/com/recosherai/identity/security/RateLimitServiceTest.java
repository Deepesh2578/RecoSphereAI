package com.recosherai.identity.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

import org.junit.jupiter.api.Test;

import com.recosherai.identity.config.SecurityProperties;

class RateLimitServiceTest {

    private final MutableClock clock = new MutableClock(Instant.parse("2026-01-01T00:00:00Z"));
    private final RateLimitService service = new RateLimitService(
            new SecurityProperties(
                    12, 3, 2, Duration.ofSeconds(60), 1000, null, null),
            clock);

    @Test
    void allowsRequestsUpToTheLimitAndBlocksTheNextOne() {
        assertThat(service.tryAcquire("client|login", 3)).isTrue();
        assertThat(service.tryAcquire("client|login", 3)).isTrue();
        assertThat(service.tryAcquire("client|login", 3)).isTrue();
        assertThat(service.tryAcquire("client|login", 3)).isFalse();
    }

    @Test
    void resetsAfterTheWindow() {
        assertThat(service.tryAcquire("client|login", 2)).isTrue();
        assertThat(service.tryAcquire("client|login", 2)).isTrue();
        assertThat(service.tryAcquire("client|login", 2)).isFalse();

        clock.advance(Duration.ofSeconds(61));

        assertThat(service.tryAcquire("client|login", 2)).isTrue();
    }

    @Test
    void isolatesKeys() {
        assertThat(service.tryAcquire("a|login", 1)).isTrue();
        assertThat(service.tryAcquire("a|login", 1)).isFalse();
        assertThat(service.tryAcquire("b|login", 1)).isTrue();
        assertThat(service.tryAcquire("a|register", 1)).isTrue();
    }

    @Test
    void reportsATrackedKeyCountAndAPositiveRetryDelay() {
        service.tryAcquire("a|login", 1);
        assertThat(service.trackedKeys()).isEqualTo(1);
        assertThat(service.retryAfterSeconds()).isEqualTo(60);
    }

    private static final class MutableClock extends Clock {

        private Instant instant;

        private MutableClock(Instant instant) {
            this.instant = instant;
        }

        private void advance(Duration duration) {
            instant = instant.plus(duration);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return instant;
        }
    }
}
