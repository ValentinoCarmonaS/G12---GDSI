package com.easyeat.auth.security;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Scheduler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.*;

class RateLimitingServiceTest {

    private RateLimitingService rateLimitingService;

    @BeforeEach
    void setUp() {
        rateLimitingService = new RateLimitingService();
    }

    @Test
    @DisplayName("Should not lock user when below 5 attempts")
    void shouldNotBeLockedInitially() {
        assertFalse(rateLimitingService.isLoginLocked("user@example.com", "192.168.1.1"));
    }

    @Test
    @DisplayName("Should lock account after 5 consecutive failed login attempts on email")
    void shouldLockAfter5FailuresOnEmail() {
        String email = "victim@example.com";
        String ip = "10.0.0.1";

        for (int i = 0; i < 4; i++) {
            rateLimitingService.recordLoginFailure(email, ip);
            assertFalse(rateLimitingService.isLoginLocked(email, ip));
        }

        rateLimitingService.recordLoginFailure(email, ip);
        assertTrue(rateLimitingService.isLoginLocked(email, ip));
    }

    @Test
    @DisplayName("Should reset failure count on successful login")
    void shouldResetFailureCountOnSuccess() {
        String email = "user@example.com";
        String ip = "10.0.0.2";

        for (int i = 0; i < 4; i++) {
            rateLimitingService.recordLoginFailure(email, ip);
        }

        rateLimitingService.resetLoginAttempts(email, ip);
        assertFalse(rateLimitingService.isLoginLocked(email, ip));

        // 1 more failure should not lock
        rateLimitingService.recordLoginFailure(email, ip);
        assertFalse(rateLimitingService.isLoginLocked(email, ip));
    }

    @Test
    @DisplayName("Should track failures for non-existent emails for anti-enumeration")
    void shouldTrackFailuresForNonExistentEmails() {
        String ghostEmail = "nonexistent@example.com";
        String ip = "10.0.0.3";

        for (int i = 0; i < 5; i++) {
            rateLimitingService.recordLoginFailure(ghostEmail, ip);
        }

        assertTrue(rateLimitingService.isLoginLocked(ghostEmail, ip));
    }

    @Test
    @DisplayName("Should lock client IP after 50 failures across different accounts")
    void shouldLockAfter50IpFailures() {
        String ip = "192.168.1.100";

        for (int i = 0; i < 50; i++) {
            rateLimitingService.recordLoginFailure("random" + i + "@example.com", ip);
        }

        assertTrue(rateLimitingService.isLoginLocked("anyemail@example.com", ip));
    }

    @Test
    @DisplayName("FR-006 / SC-005 / Edge Case 3: bounds email and IP structures to <= 10,000 entries under 50,000 distinct origins while keeping active attacker locked")
    void shouldBoundEntriesUnder50000DistinctOriginsAndPreserveActiveAttackerLock() {
        String activeAttackerEmail = "attacker@example.com";
        String activeAttackerIp = "203.0.113.99";

        for (int i = 0; i < RateLimitingService.MAX_EMAIL_ATTEMPTS; i++) {
            rateLimitingService.recordLoginFailure(activeAttackerEmail, activeAttackerIp);
        }
        for (int i = 0; i < RateLimitingService.MAX_IP_ATTEMPTS; i++) {
            rateLimitingService.recordLoginFailure("victim" + i + "@example.com", activeAttackerIp);
        }

        for (int i = 0; i < 50_000; i++) {
            rateLimitingService.recordLoginFailure("scan" + i + "@example.com", "198.51." + (i / 256) + "." + (i % 256));
            if (i % 5_000 == 0) {
                rateLimitingService.recordLoginFailure(activeAttackerEmail, activeAttackerIp);
            }
        }
        rateLimitingService.cleanUp();

        assertThat(rateLimitingService.estimatedEmailEntries()).isLessThanOrEqualTo(RateLimitingService.DEFAULT_MAX_EMAIL_ENTRIES);
        assertThat(rateLimitingService.estimatedIpEntries()).isLessThanOrEqualTo(RateLimitingService.DEFAULT_MAX_IP_ENTRIES);
        assertThat(rateLimitingService.isLoginLocked(activeAttackerEmail, "192.0.2.1")).isTrue();
        assertThat(rateLimitingService.isLoginLocked("clean@example.com", activeAttackerIp)).isTrue();
    }

    @Test
    @DisplayName("FR-006 / Edge Case 2: accepts configurable String limits and falls back to 10,000 on null, blank, non-numeric or <= 0")
    void shouldAcceptConfigurableLimitsAndFallbackDefensively() {
        RateLimitingService custom = new RateLimitingService("250", "500");
        assertThat(custom.getMaxEmailEntries()).isEqualTo(250L);
        assertThat(custom.getMaxIpEntries()).isEqualTo(500L);

        assertThat(new RateLimitingService(null, null).getMaxEmailEntries()).isEqualTo(10_000L);
        assertThat(new RateLimitingService("", "   ").getMaxIpEntries()).isEqualTo(10_000L);
        assertThat(new RateLimitingService("abc", "0").getMaxEmailEntries()).isEqualTo(10_000L);
        assertThat(new RateLimitingService("-5", "-10").getMaxIpEntries()).isEqualTo(10_000L);
    }

    @Test
    @DisplayName("FR-006 / D-06: enables proactive TTL purge via Scheduler.systemScheduler() on emailAttempts and ipAttempts")
    void shouldUseSystemSchedulerForProactiveTtlPurge() throws Exception {
        assertSystemSchedulerConfigured(rateLimitingService, "emailAttempts");
        assertSystemSchedulerConfigured(rateLimitingService, "ipAttempts");
    }

    private static void assertSystemSchedulerConfigured(Object target, String cacheFieldName) throws Exception {
        Field cacheField = target.getClass().getDeclaredField(cacheFieldName);
        cacheField.setAccessible(true);
        Cache<?, ?> cache = (Cache<?, ?>) cacheField.get(target);
        assertThat(cache.policy().expireAfterWrite()).isPresent();

        Field internalCacheField = cache.getClass().getDeclaredField("cache");
        internalCacheField.setAccessible(true);
        Object boundedLocalCache = internalCacheField.get(cache);

        Object pacer = invokeMethodInHierarchy(boundedLocalCache, "pacer");
        assertThat(pacer)
                .as("Caffeine cache '%s' debe tener Pacer activo con Scheduler.systemScheduler()", cacheFieldName)
                .isNotNull();
        Field schedulerField = pacer.getClass().getDeclaredField("scheduler");
        schedulerField.setAccessible(true);
        assertThat(schedulerField.get(pacer))
                .as("Caffeine cache '%s' debe usar Scheduler.systemScheduler()", cacheFieldName)
                .isEqualTo(Scheduler.systemScheduler());
    }

    private static Object invokeMethodInHierarchy(Object instance, String methodName) throws Exception {
        Class<?> current = instance.getClass();
        while (current != null) {
            try {
                java.lang.reflect.Method method = current.getDeclaredMethod(methodName);
                method.setAccessible(true);
                return method.invoke(instance);
            } catch (NoSuchMethodException ignored) {
                current = current.getSuperclass();
            }
        }
        throw new NoSuchMethodException(methodName);
    }
}
