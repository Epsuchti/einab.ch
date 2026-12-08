package ch.it4user.foodsharing.service;

import ch.it4user.foodsharing.domain.entity.StorePortal;
import ch.it4user.foodsharing.domain.entity.StorePortalActivity;
import ch.it4user.foodsharing.domain.enumtype.StorePortalAction;
import ch.it4user.foodsharing.domain.enumtype.StorePortalActor;
import ch.it4user.foodsharing.repository.StorePortalActivityRepository;
import java.time.Instant;
import org.springframework.stereotype.Service;

/** Writes the activity log of company portals (in the transaction of the caller). */
@Service
public class StorePortalActivityLog {
    private final StorePortalActivityRepository repository;

    public StorePortalActivityLog(StorePortalActivityRepository repository) {
        this.repository = repository;
    }

    public Entry entry(StorePortal portal, StorePortalActor actor, StorePortalAction action) {
        return new Entry(portal, actor, action);
    }

    /** Builder of one log entry; {@link #save()} writes it. */
    public final class Entry {
        private final StorePortalActivity activity = new StorePortalActivity();

        private Entry(StorePortal portal, StorePortalActor actor, StorePortalAction action) {
            activity.setPortal(portal);
            activity.setActor(actor);
            activity.setAction(action);
        }

        public Entry actorName(String name) { activity.setActorName(StorePortalSyncService.truncate(name, 255)); return this; }
        public Entry pickupDate(Instant date) { activity.setPickupDate(date); return this; }
        public Entry newPickupDate(Instant date) { activity.setNewPickupDate(date); return this; }
        public Entry totalSlots(Integer slots) { activity.setTotalSlots(slots); return this; }
        public Entry affectedCount(Integer count) { activity.setAffectedCount(count); return this; }
        public Entry reason(String reason) { activity.setReason(StorePortalSyncService.truncate(StorePortalSyncService.emptyToNull(reason), 500)); return this; }
        public Entry details(String details) { activity.setDetails(StorePortalSyncService.truncate(details, 2000)); return this; }

        public StorePortalActivity save() {
            return repository.save(activity);
        }
    }
}
