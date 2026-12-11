package ch.it4user.foodsharing.service;

import ch.it4user.foodsharing.domain.entity.FoodsharingAdminConnection;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/**
 * Decides which Foodsharing stores an automation account may automate: the stores it is responsible for and, when the
 * account is Botschafter (region admin), all stores with an established cooperation in the regions it is Botschafter
 * of. Foodsharing grants Botschafter the same store rights as a store manager ({@code mayEditStore}), except in
 * regions with a store coordination working group, which is checked with {@link #requireAutomatableStore}.
 */
@Service
public class FoodsharingStoreAccessService {
    private static final Logger log = LoggerFactory.getLogger(FoodsharingStoreAccessService.class);
    private static final Duration AMBASSADOR_STORES_TTL = Duration.ofMinutes(10);
    private static final Duration MANAGED_STORES_TTL = Duration.ofMinutes(10);

    private final FoodsharingPickupApiClient client;
    private final Map<UUID, AmbassadorStores> ambassadorStoresByConnection = new ConcurrentHashMap<>();
    private final Map<UUID, AmbassadorStores> managedStoresByConnection = new ConcurrentHashMap<>();
    private record EditPermission(Instant loadedAt, boolean mayEdit) {}
    private final Map<String, EditPermission> mayEditByConnectionAndStore = new ConcurrentHashMap<>();

    public FoodsharingStoreAccessService(FoodsharingPickupApiClient client) {
        this.client = client;
    }

    /** Stores the account manages, followed by the Botschafter region stores it does not manage. */
    public List<FoodsharingPickupModels.Store> accessibleStores(FoodsharingAdminConnection connection) {
        Map<Long, FoodsharingPickupModels.Store> stores = new LinkedHashMap<>();
        loadManagedStores(connection).forEach(store -> stores.put(store.id(), store));
        ambassadorStores(connection).forEach(store -> stores.putIfAbsent(store.id(), store));
        return List.copyOf(stores.values());
    }

    /**
     * Throws unless the account may create an automation for the store. Botschafter stores are confirmed with
     * Foodsharing's own store permissions, so a region whose stores are run by a coordination group is refused.
     */
    public void requireAutomatableStore(FoodsharingAdminConnection connection, long storeId) {
        FoodsharingPickupModels.Store store = accessibleStores(connection).stream()
                .filter(candidate -> candidate.id() == storeId)
                .findFirst()
                .orElseThrow(() -> new ApiException(HttpStatus.BAD_REQUEST, ApiErrorCode.VALIDATION_FAILED,
                        List.of("Automations are only possible for stores you are responsible for or Botschafter of.")));
        if (store.isManaging()) {
            return;
        }
        if (!client.mayEditStore(connection, storeId)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, ApiErrorCode.VALIDATION_FAILED,
                    List.of("Foodsharing does not allow this account to manage the store (e.g. a store coordination group is responsible for it)."));
        }
    }

    /**
     * Stores the account manages, read from Foodsharing now. Pages that list stores use it, so what they show is
     * current; the result also refreshes the cache that {@link #cachedManagedStoreIds} reads.
     */
    public List<FoodsharingPickupModels.Store> loadManagedStores(FoodsharingAdminConnection connection) {
        List<FoodsharingPickupModels.Store> stores = client.stores(connection).stream()
                .filter(FoodsharingPickupModels.Store::isManaging)
                .toList();
        if (connection.getId() != null) {
            managedStoresByConnection.put(connection.getId(), new AmbassadorStores(Instant.now(), stores));
        }
        return stores;
    }

    /**
     * IDs of the stores the account manages, from the last read when it is younger than {@link #MANAGED_STORES_TTL};
     * asks Foodsharing only otherwise. For permission checks on every request. Empty when Foodsharing fails and
     * nothing is cached.
     */
    public java.util.Set<Long> cachedManagedStoreIds(FoodsharingAdminConnection connection) {
        AmbassadorStores cached = connection.getId() == null ? null : managedStoresByConnection.get(connection.getId());
        List<FoodsharingPickupModels.Store> stores;
        if (cached != null && cached.loadedAt().isAfter(Instant.now().minus(MANAGED_STORES_TTL))) {
            stores = cached.stores();
        } else {
            try {
                stores = loadManagedStores(connection);
            } catch (RuntimeException exception) {
                log.warn("Could not read the stores of account {}: {}", connection.getFoodsharingEmail(), exception.getMessage());
                stores = cached == null ? List.of() : cached.stores();
            }
        }
        return stores.stream().map(FoodsharingPickupModels.Store::id).collect(java.util.stream.Collectors.toUnmodifiableSet());
    }

    /** IDs of the Botschafter region stores of the account, cached like {@link #accessibleStores}. */
    public java.util.Set<Long> cachedAmbassadorStoreIds(FoodsharingAdminConnection connection) {
        return ambassadorStores(connection).stream().map(FoodsharingPickupModels.Store::id)
                .collect(java.util.stream.Collectors.toUnmodifiableSet());
    }

    /**
     * Whether the account may manage the store: it is a store manager, or Botschafter of the store's region and
     * Foodsharing lets it edit the store (not where a store coordination group is responsible). Answers from the
     * caches; asks Foodsharing only for what is missing or older than 10 minutes.
     */
    public boolean cachedCanManageStore(FoodsharingAdminConnection connection, long storeId) {
        if (cachedManagedStoreIds(connection).contains(storeId)) {
            return true;
        }
        return cachedAmbassadorStoreIds(connection).contains(storeId) && cachedMayEditStore(connection, storeId);
    }

    /** Foodsharing's {@code mayEditStore} for the account, cached; false (and not cached) when Foodsharing fails. */
    public boolean cachedMayEditStore(FoodsharingAdminConnection connection, long storeId) {
        String key = connection.getId() + ":" + storeId;
        EditPermission cached = connection.getId() == null ? null : mayEditByConnectionAndStore.get(key);
        if (cached != null && cached.loadedAt().isAfter(Instant.now().minus(AMBASSADOR_STORES_TTL))) {
            return cached.mayEdit();
        }
        try {
            boolean mayEdit = client.mayEditStore(connection, storeId);
            if (connection.getId() != null) {
                mayEditByConnectionAndStore.put(key, new EditPermission(Instant.now(), mayEdit));
            }
            return mayEdit;
        } catch (RuntimeException exception) {
            log.warn("Could not read the store permissions of account {} for store {}: {}", connection.getFoodsharingEmail(), storeId, exception.getMessage());
            return cached != null && cached.mayEdit();
        }
    }

    /** Drops the cached stores, e.g. after the account was (re)connected. */
    public void forget(FoodsharingAdminConnection connection) {
        if (connection.getId() != null) {
            ambassadorStoresByConnection.remove(connection.getId());
            managedStoresByConnection.remove(connection.getId());
            String prefix = connection.getId() + ":";
            mayEditByConnectionAndStore.keySet().removeIf(key -> key.startsWith(prefix));
        }
    }

    private List<FoodsharingPickupModels.Store> ambassadorStores(FoodsharingAdminConnection connection) {
        UUID key = connection.getId();
        Instant now = Instant.now();
        AmbassadorStores cached = key == null ? null : ambassadorStoresByConnection.get(key);
        if (cached != null && cached.loadedAt().isAfter(now.minus(AMBASSADOR_STORES_TTL))) {
            return cached.stores();
        }
        List<Long> regionIds;
        try {
            regionIds = client.ambassadorRegionIds(connection);
        } catch (RuntimeException exception) {
            log.warn("Could not read Botschafter regions of account {}: {}", connection.getFoodsharingEmail(), exception.getMessage());
            return cached == null ? List.of() : cached.stores();
        }
        List<FoodsharingPickupModels.Store> stores = new ArrayList<>();
        for (long regionId : regionIds) {
            try {
                stores.addAll(client.regionStores(connection, regionId));
            } catch (RuntimeException exception) {
                log.warn("Could not load stores of Botschafter region {} for account {}: {}", regionId, connection.getFoodsharingEmail(), exception.getMessage());
                return cached == null ? List.copyOf(stores) : cached.stores();
            }
        }
        if (!regionIds.isEmpty()) {
            log.debug("Account {} is Botschafter of regions {} with {} stores", connection.getFoodsharingEmail(), regionIds, stores.size());
        }
        List<FoodsharingPickupModels.Store> result = List.copyOf(stores);
        if (key != null) {
            ambassadorStoresByConnection.put(key, new AmbassadorStores(now, result));
        }
        return result;
    }

    private record AmbassadorStores(Instant loadedAt, List<FoodsharingPickupModels.Store> stores) {}
}
