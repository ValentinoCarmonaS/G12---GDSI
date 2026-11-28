package com.easyeat.auth.security;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.Scheduler;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

@Service
public class RateLimitingService {

    public static final int MAX_EMAIL_ATTEMPTS = 5;
    public static final int MAX_IP_ATTEMPTS = 50;
    public static final long DEFAULT_MAX_EMAIL_ENTRIES = 10_000L;
    public static final long DEFAULT_MAX_IP_ENTRIES = 10_000L;

    private final long maxEmailEntries;
    private final long maxIpEntries;
    private final Cache<String, AtomicInteger> emailAttempts;
    private final Cache<String, AtomicInteger> ipAttempts;

    public RateLimitingService() {
        this(String.valueOf(DEFAULT_MAX_EMAIL_ENTRIES), String.valueOf(DEFAULT_MAX_IP_ENTRIES));
    }

    @Autowired
    public RateLimitingService(
            @Value("${app.security.rate-limiting.login.max-email-entries:10000}") String maxEmailEntries,
            @Value("${app.security.rate-limiting.login.max-ip-entries:10000}") String maxIpEntries) {
        this.maxEmailEntries = resolveLimit(maxEmailEntries, DEFAULT_MAX_EMAIL_ENTRIES);
        this.maxIpEntries = resolveLimit(maxIpEntries, DEFAULT_MAX_IP_ENTRIES);

        this.emailAttempts = Caffeine.newBuilder()
                .maximumSize(this.maxEmailEntries)
                .expireAfterWrite(15, TimeUnit.MINUTES)
                .scheduler(Scheduler.systemScheduler())
                .build();

        this.ipAttempts = Caffeine.newBuilder()
                .maximumSize(this.maxIpEntries)
                .expireAfterWrite(1, TimeUnit.HOURS)
                .scheduler(Scheduler.systemScheduler())
                .build();
    }

    private static long resolveLimit(String rawValue, long defaultValue) {
        if (rawValue == null || rawValue.isBlank()) {
            return defaultValue;
        }
        try {
            long parsed = Long.parseLong(rawValue.trim());
            return parsed > 0 ? parsed : defaultValue;
        } catch (NumberFormatException e) {
            return defaultValue;
        }
    }

    public long getMaxEmailEntries() {
        return maxEmailEntries;
    }

    public long getMaxIpEntries() {
        return maxIpEntries;
    }

    public void cleanUp() {
        emailAttempts.cleanUp();
        ipAttempts.cleanUp();
    }

    public long estimatedEmailEntries() {
        return emailAttempts.estimatedSize();
    }

    public long estimatedIpEntries() {
        return ipAttempts.estimatedSize();
    }

    public boolean isLoginLocked(String email, String ip) {
        if (email != null && !email.isBlank()) {
            AtomicInteger count = emailAttempts.getIfPresent(normalize(email));
            if (count != null && count.get() >= MAX_EMAIL_ATTEMPTS) {
                return true;
            }
        }

        if (ip != null && !ip.isBlank()) {
            AtomicInteger count = ipAttempts.getIfPresent(ip.trim());
            if (count != null && count.get() >= MAX_IP_ATTEMPTS) {
                return true;
            }
        }

        return false;
    }

    public void recordLoginFailure(String email, String ip) {
        if (email != null && !email.isBlank()) {
            emailAttempts.asMap()
                    .computeIfAbsent(normalize(email), k -> new AtomicInteger(0))
                    .incrementAndGet();
        }

        if (ip != null && !ip.isBlank()) {
            ipAttempts.asMap()
                    .computeIfAbsent(ip.trim(), k -> new AtomicInteger(0))
                    .incrementAndGet();
        }
    }

    public void resetLoginAttempts(String email, String ip) {
        if (email != null && !email.isBlank()) {
            emailAttempts.invalidate(normalize(email));
        }
    }

    public void clear() {
        emailAttempts.invalidateAll();
        ipAttempts.invalidateAll();
    }

    private String normalize(String email) {
        return email.trim().toLowerCase();
    }
}
