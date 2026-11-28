package com.easyeat.auth.cache;

import com.easyeat.auth.domain.User;
import com.easyeat.auth.repository.UserRepository;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.Scheduler;
import jakarta.persistence.PostPersist;
import jakarta.persistence.PostRemove;
import jakarta.persistence.PostUpdate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Optional;
import java.util.UUID;

/**
 * Bounded Caffeine cache for authenticated user session state (FR-005, D-05, D-06; Spec 029 FR-003).
 * Holds up to 2000 users by default (configurable via app.cache.user-session.max-size) with a 5-minute
 * write TTL, never caching Optional.empty(), and evicts synchronously on mutations reinforced by a JPA
 * entity listener.
 */
@Component
public class UserSessionCache {

    public static final long MAX_SIZE = 2000L;
    public static final long TTL_MINUTES = 5L;

    private static volatile UserSessionCache activeInstance;

    private final UserRepository userRepository;
    private final long maxSize;
    private final Cache<UUID, User> cache;

    public UserSessionCache(UserRepository userRepository) {
        this(userRepository, String.valueOf(MAX_SIZE));
    }

    @Autowired
    public UserSessionCache(
            UserRepository userRepository,
            @Value("${app.cache.user-session.max-size:2000}") String maxSize) {
        this.userRepository = userRepository;
        this.maxSize = resolveMaxSize(maxSize);
        this.cache = Caffeine.newBuilder()
                .maximumSize(this.maxSize)
                .expireAfterWrite(Duration.ofMinutes(TTL_MINUTES))
                .scheduler(Scheduler.systemScheduler())
                .build();
        activeInstance = this;
    }

    private static long resolveMaxSize(String rawMaxSize) {
        if (rawMaxSize == null || rawMaxSize.isBlank()) {
            return MAX_SIZE;
        }
        try {
            long parsed = Long.parseLong(rawMaxSize.trim());
            return parsed > 0 ? parsed : MAX_SIZE;
        } catch (NumberFormatException e) {
            return MAX_SIZE;
        }
    }

    public long getMaxSize() {
        return maxSize;
    }

    public void cleanUp() {
        cache.cleanUp();
    }

    public long estimatedSize() {
        return cache.estimatedSize();
    }

    public Optional<User> getById(UUID userId) {
        if (userId == null) {
            return Optional.empty();
        }
        User cached = cache.getIfPresent(userId);
        if (cached != null) {
            return Optional.of(cached);
        }
        Optional<User> loaded = userRepository.findById(userId);
        loaded.ifPresent(user -> cache.put(userId, user));
        return loaded;
    }

    public void evict(UUID userId) {
        if (userId != null) {
            cache.invalidate(userId);
        }
    }

    public void evictAll() {
        cache.invalidateAll();
    }

    /**
     * JPA entity listener safety net ensuring direct repository writes evict cached sessions.
     */
    public static class UserEntityListener {

        @PostPersist
        @PostUpdate
        @PostRemove
        public void onUserChange(User user) {
            UserSessionCache instance = activeInstance;
            if (instance != null && user != null) {
                instance.evict(user.getId());
            }
        }
    }
}
