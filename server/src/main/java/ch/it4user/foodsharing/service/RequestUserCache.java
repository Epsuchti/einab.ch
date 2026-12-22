package ch.it4user.foodsharing.service;

import ch.it4user.foodsharing.domain.entity.User;
import jakarta.persistence.PostRemove;
import jakarta.persistence.PostUpdate;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;

/**
 * Keeps the signed-in user for the rest of one HTTP request, so the authentication filter and the permission checks
 * in controllers do not each load the same row again. Only used outside transactions: inside one, callers get a
 * managed entity from the repository as before. Any update or delete of a user clears the cache (see the JPA
 * callbacks below, registered on {@link User}), so a request never sees a user older than its last change.
 */
public class RequestUserCache {

    private static final String ATTRIBUTE = RequestUserCache.class.getName();

    public static Optional<User> get(String foodsharingId, Supplier<Optional<User>> loader) {
        Map<String, User> cache = cache(true);
        if (cache == null || foodsharingId == null || TransactionSynchronizationManager.isActualTransactionActive()) {
            return loader.get();
        }
        String key = foodsharingId.toLowerCase(Locale.ROOT);
        User cached = cache.get(key);
        if (cached != null) {
            return Optional.of(cached);
        }
        Optional<User> loaded = loader.get();
        loaded.ifPresent(user -> cache.put(key, user));
        return loaded;
    }

    /** Remembers a user loaded elsewhere in this request, e.g. by the authentication filter. */
    public static void put(User user) {
        Map<String, User> cache = cache(true);
        if (cache != null && user != null && user.getFoodsharingId() != null) {
            cache.put(user.getFoodsharingId().toLowerCase(Locale.ROOT), user);
        }
    }

    public static void clear() {
        RequestAttributes attributes = RequestContextHolder.getRequestAttributes();
        if (attributes != null) {
            attributes.removeAttribute(ATTRIBUTE, RequestAttributes.SCOPE_REQUEST);
        }
    }

    @PostUpdate
    @PostRemove
    void userChanged(User user) {
        clear();
    }

    @SuppressWarnings("unchecked")
    private static Map<String, User> cache(boolean create) {
        RequestAttributes attributes = RequestContextHolder.getRequestAttributes();
        if (attributes == null) {
            return null;
        }
        Object existing = attributes.getAttribute(ATTRIBUTE, RequestAttributes.SCOPE_REQUEST);
        if (existing instanceof Map<?, ?> map) {
            return (Map<String, User>) map;
        }
        if (!create) {
            return null;
        }
        Map<String, User> created = new HashMap<>();
        attributes.setAttribute(ATTRIBUTE, created, RequestAttributes.SCOPE_REQUEST);
        return created;
    }
}
