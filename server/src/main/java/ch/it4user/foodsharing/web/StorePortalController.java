package ch.it4user.foodsharing.web;

import ch.it4user.foodsharing.domain.entity.StorePortalActivity;
import ch.it4user.foodsharing.domain.entity.StorePortalMessage;
import ch.it4user.foodsharing.domain.entity.StorePortalPickup;
import ch.it4user.foodsharing.domain.enumtype.StorePortalSyncStatus;
import ch.it4user.foodsharing.openapi.api.StorePortalApi;
import ch.it4user.foodsharing.openapi.model.CreateStorePortalRequest;
import ch.it4user.foodsharing.openapi.model.StorePortalAction;
import ch.it4user.foodsharing.openapi.model.StorePortalActivityItem;
import ch.it4user.foodsharing.openapi.model.StorePortalActor;
import ch.it4user.foodsharing.openapi.model.StorePortalConnectRequest;
import ch.it4user.foodsharing.openapi.model.StorePortalDetail;
import ch.it4user.foodsharing.openapi.model.StorePortalEmailSubscription;
import ch.it4user.foodsharing.openapi.model.StorePortalEmailSubscriptionRequest;
import ch.it4user.foodsharing.openapi.model.StorePortalEmailTokenRequest;
import ch.it4user.foodsharing.openapi.model.StorePortalOwnerNotification;
import ch.it4user.foodsharing.openapi.model.StorePortalOwnerNotificationRequest;
import ch.it4user.foodsharing.openapi.model.StorePortalInfoTextRequest;
import ch.it4user.foodsharing.openapi.model.StorePortalSettingsRequest;
import ch.it4user.foodsharing.openapi.model.TelegramChat;
import ch.it4user.foodsharing.openapi.model.StorePortalMessageItem;
import ch.it4user.foodsharing.openapi.model.StorePortalMessageRequest;
import ch.it4user.foodsharing.openapi.model.StorePortalOverview;
import ch.it4user.foodsharing.openapi.model.StorePortalPickupItem;
import ch.it4user.foodsharing.openapi.model.StorePortalDifferenceRequest;
import ch.it4user.foodsharing.domain.enumtype.StorePortalDifferenceResolution;
import ch.it4user.foodsharing.openapi.model.StorePortalPickupRequest;
import ch.it4user.foodsharing.openapi.model.StorePortalRemovePickupRequest;
import ch.it4user.foodsharing.openapi.model.StorePortalStore;
import ch.it4user.foodsharing.openapi.model.StorePortalSummary;
import ch.it4user.foodsharing.openapi.model.StorePortalWeeklySlot;
import ch.it4user.foodsharing.openapi.model.StorePortalWeeklySlotsRequest;
import ch.it4user.foodsharing.service.FoodsharingPickupApiClient;
import ch.it4user.foodsharing.service.StorePortalService;
import ch.it4user.foodsharing.service.StorePortalService.Editor;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class StorePortalController implements StorePortalApi {
    private final StorePortalService service;

    public StorePortalController(StorePortalService service) {
        this.service = service;
    }

    // ---------------------------------------------------------------- responsible person

    @Override
    public ResponseEntity<StorePortalOverview> getStorePortalOverview() {
        return ResponseEntity.ok(toOverview(service.overview()));
    }

    @Override
    public ResponseEntity<StorePortalOverview> connectStorePortalFoodsharing(StorePortalConnectRequest request) {
        return ResponseEntity.ok(toOverview(service.connect(request.getEmail(), request.getPassword())));
    }

    @Override
    public ResponseEntity<Void> disconnectStorePortalFoodsharing() {
        service.disconnect();
        return ResponseEntity.noContent().build();
    }

    @Override
    public ResponseEntity<StorePortalSummary> createStorePortal(CreateStorePortalRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(toSummary(service.create(request.getStoreId())));
    }

    @Override
    public ResponseEntity<StorePortalDetail> getStorePortal(UUID portalId, Boolean chatOpen) {
        return ResponseEntity.ok(toDetail(service.ownerDetail(portalId, Boolean.TRUE.equals(chatOpen))));
    }

    @Override
    public ResponseEntity<Void> deleteStorePortal(UUID portalId) {
        service.delete(portalId);
        return ResponseEntity.noContent().build();
    }

    @Override
    public ResponseEntity<StorePortalSummary> renewStorePortalToken(UUID portalId) {
        return ResponseEntity.ok(toSummary(service.renewToken(portalId)));
    }

    @Override
    public ResponseEntity<StorePortalSummary> revokeStorePortalToken(UUID portalId) {
        return ResponseEntity.ok(toSummary(service.revokeToken(portalId)));
    }

    @Override
    public ResponseEntity<StorePortalDetail> sendStorePortalOwnerMessage(UUID portalId, StorePortalMessageRequest request) {
        return ResponseEntity.ok(toDetail(service.ownerMessage(portalId, request.getBody())));
    }

    @Override
    public ResponseEntity<StorePortalDetail> syncStorePortalAsOwner(UUID portalId) {
        return ResponseEntity.ok(toDetail(service.ownerSync(portalId)));
    }

    @Override
    public ResponseEntity<StorePortalDetail> saveStorePortalWeeklySlotsAsOwner(UUID portalId, StorePortalWeeklySlotsRequest request) {
        List<FoodsharingPickupApiClient.RegularPickupSlot> slots = request.getSlots().stream()
                .map(slot -> new FoodsharingPickupApiClient.RegularPickupSlot(slot.getWeekday(), slot.getStartTime(), slot.getTotalSlots(), slot.getDescription()))
                .toList();
        return ResponseEntity.ok(toDetail(service.saveWeeklySlots(Editor.owner(portalId), slots, request.getValidFrom())));
    }

    @Override
    public ResponseEntity<StorePortalDetail> addStorePortalPickupAsOwner(UUID portalId, StorePortalPickupRequest request) {
        return ResponseEntity.ok(toDetail(service.addPickup(Editor.owner(portalId), toInstant(request.getPickupDate()), request.getTotalSlots(),
                request.getDescription(), request.getReason())));
    }

    @Override
    public ResponseEntity<StorePortalDetail> updateStorePortalPickupAsOwner(UUID portalId, UUID pickupId, StorePortalPickupRequest request) {
        return ResponseEntity.ok(toDetail(service.updatePickup(Editor.owner(portalId), pickupId, toInstant(request.getPickupDate()), request.getTotalSlots(),
                request.getDescription(), request.getReason())));
    }

    @Override
    public ResponseEntity<StorePortalDetail> removeStorePortalPickupAsOwner(UUID portalId, UUID pickupId, StorePortalRemovePickupRequest request) {
        return ResponseEntity.ok(toDetail(service.removePickup(Editor.owner(portalId), pickupId, request.getReason())));
    }

    @Override
    public ResponseEntity<StorePortalDetail> restoreStorePortalPickupAsOwner(UUID portalId, UUID pickupId) {
        return ResponseEntity.ok(toDetail(service.restorePickup(Editor.owner(portalId), pickupId)));
    }

    @Override
    public ResponseEntity<StorePortalDetail> resolveStorePortalPickupDifferenceAsOwner(UUID portalId, UUID pickupId, StorePortalDifferenceRequest request) {
        return ResponseEntity.ok(toDetail(service.resolvePickupDifference(Editor.owner(portalId), pickupId, toResolution(request))));
    }

    @Override
    public ResponseEntity<StorePortalDetail> resolveStorePortalWeeklyPlanDifferenceAsOwner(UUID portalId, StorePortalDifferenceRequest request) {
        return ResponseEntity.ok(toDetail(service.resolveWeeklyPlanDifference(Editor.owner(portalId), toResolution(request))));
    }

    @Override
    public ResponseEntity<StorePortalDetail> discardStorePortalPlannedWeeklySlotsAsOwner(UUID portalId) {
        return ResponseEntity.ok(toDetail(service.discardPlannedWeeklySlots(Editor.owner(portalId))));
    }

    @Override
    public ResponseEntity<StorePortalDetail> saveStorePortalSettings(UUID portalId, StorePortalSettingsRequest request) {
        return ResponseEntity.ok(toDetail(service.setWeeklyPlanHiddenForStore(portalId, Boolean.TRUE.equals(request.getWeeklyPlanHiddenForStore()))));
    }

    @Override
    public ResponseEntity<StorePortalDetail> saveStorePortalInfoText(UUID portalId, StorePortalInfoTextRequest request) {
        return ResponseEntity.ok(toDetail(service.setInfoText(portalId, request.getInfoText())));
    }

    @Override
    public ResponseEntity<StorePortalOwnerNotification> getMyStorePortalNotification(UUID portalId) {
        return ResponseEntity.ok(toOwnerNotification(service.myNotification(portalId)));
    }

    @Override
    public ResponseEntity<StorePortalOwnerNotification> saveMyStorePortalNotification(UUID portalId, StorePortalOwnerNotificationRequest request) {
        return ResponseEntity.ok(toOwnerNotification(service.saveMyNotification(portalId, Boolean.TRUE.equals(request.getEnabled()), request.getTelegramChatId())));
    }

    @Override
    public ResponseEntity<List<StorePortalEmailSubscription>> getStorePortalEmailSubscriptions(UUID portalId) {
        return ResponseEntity.ok(service.emailSubscriptions(portalId).stream().map(view -> {
            StorePortalEmailSubscription response = new StorePortalEmailSubscription();
            response.setId(view.id());
            response.setEmail(view.email());
            response.setConfirmedAt(toOffsetDateTime(view.confirmedAt()));
            return response;
        }).toList());
    }

    @Override
    public ResponseEntity<Void> deleteStorePortalEmailSubscription(UUID portalId, UUID subscriptionId) {
        service.deleteEmailSubscription(portalId, subscriptionId);
        return ResponseEntity.noContent().build();
    }

    // ---------------------------------------------------------------- store staff (secret link)

    @Override
    public ResponseEntity<Void> subscribeStorePortalEmail(String token, StorePortalEmailSubscriptionRequest request) {
        service.subscribeEmail(token, request.getEmail(), request.getLanguage());
        return ResponseEntity.noContent().build();
    }

    @Override
    public ResponseEntity<Void> unsubscribeStorePortalEmail(String token, StorePortalEmailSubscriptionRequest request) {
        service.unsubscribeEmail(token, request.getEmail());
        return ResponseEntity.noContent().build();
    }

    @Override
    public ResponseEntity<Void> confirmStorePortalEmail(StorePortalEmailTokenRequest request) {
        service.confirmEmail(request.getToken());
        return ResponseEntity.noContent().build();
    }

    @Override
    public ResponseEntity<Void> unsubscribeStorePortalEmailOneClick(String unsubscribeToken, String listUnsubscribe) {
        service.unsubscribeByToken(unsubscribeToken);
        return ResponseEntity.noContent().build();
    }

    @Override
    public ResponseEntity<Void> unsubscribeStorePortalEmailByToken(StorePortalEmailTokenRequest request) {
        service.unsubscribeByToken(request.getToken());
        return ResponseEntity.noContent().build();
    }

    @Override
    public ResponseEntity<StorePortalDetail> getPublicStorePortal(String token, Boolean chatOpen) {
        return ResponseEntity.ok(toDetail(service.storeDetail(token, Boolean.TRUE.equals(chatOpen))));
    }

    @Override
    public ResponseEntity<StorePortalDetail> saveStorePortalWeeklySlots(String token, StorePortalWeeklySlotsRequest request) {
        List<FoodsharingPickupApiClient.RegularPickupSlot> slots = request.getSlots().stream()
                .map(slot -> new FoodsharingPickupApiClient.RegularPickupSlot(slot.getWeekday(), slot.getStartTime(), slot.getTotalSlots(), slot.getDescription()))
                .toList();
        return ResponseEntity.ok(toDetail(service.saveWeeklySlots(Editor.store(token), slots, request.getValidFrom())));
    }

    @Override
    public ResponseEntity<StorePortalDetail> addStorePortalPickup(String token, StorePortalPickupRequest request) {
        return ResponseEntity.ok(toDetail(service.addPickup(Editor.store(token), toInstant(request.getPickupDate()), request.getTotalSlots(),
                request.getDescription(), request.getReason())));
    }

    @Override
    public ResponseEntity<StorePortalDetail> updateStorePortalPickup(String token, UUID pickupId, StorePortalPickupRequest request) {
        return ResponseEntity.ok(toDetail(service.updatePickup(Editor.store(token), pickupId, toInstant(request.getPickupDate()), request.getTotalSlots(),
                request.getDescription(), request.getReason())));
    }

    @Override
    public ResponseEntity<StorePortalDetail> removeStorePortalPickup(String token, UUID pickupId, StorePortalRemovePickupRequest request) {
        return ResponseEntity.ok(toDetail(service.removePickup(Editor.store(token), pickupId, request.getReason())));
    }

    @Override
    public ResponseEntity<StorePortalDetail> restoreStorePortalPickup(String token, UUID pickupId) {
        return ResponseEntity.ok(toDetail(service.restorePickup(Editor.store(token), pickupId)));
    }

    @Override
    public ResponseEntity<StorePortalDetail> resolveStorePortalPickupDifference(String token, UUID pickupId, StorePortalDifferenceRequest request) {
        return ResponseEntity.ok(toDetail(service.resolvePickupDifference(Editor.store(token), pickupId, toResolution(request))));
    }

    @Override
    public ResponseEntity<StorePortalDetail> resolveStorePortalWeeklyPlanDifference(String token, StorePortalDifferenceRequest request) {
        return ResponseEntity.ok(toDetail(service.resolveWeeklyPlanDifference(Editor.store(token), toResolution(request))));
    }

    @Override
    public ResponseEntity<StorePortalDetail> discardStorePortalPlannedWeeklySlots(String token) {
        return ResponseEntity.ok(toDetail(service.discardPlannedWeeklySlots(Editor.store(token))));
    }

    @Override
    public ResponseEntity<StorePortalDetail> sendStorePortalStoreMessage(String token, StorePortalMessageRequest request) {
        return ResponseEntity.ok(toDetail(service.storeMessage(token, request.getBody(), request.getAuthorName())));
    }

    @Override
    public ResponseEntity<StorePortalDetail> syncStorePortal(String token) {
        return ResponseEntity.ok(toDetail(service.storeSync(token)));
    }

    // ---------------------------------------------------------------- mapping

    private static StorePortalOverview toOverview(StorePortalService.OverviewView view) {
        StorePortalOverview response = new StorePortalOverview();
        response.setConnected(view.connected());
        response.setFoodsharingEmail(view.foodsharingEmail());
        response.setStoresError(view.storesError());
        response.setStores(view.stores().stream().map(store -> {
            StorePortalStore item = new StorePortalStore();
            item.setStoreId(store.storeId());
            item.setStoreName(store.storeName());
            item.setManaging(store.managing());
            item.setPortal(store.portal() == null ? null : toSummary(store.portal()));
            return item;
        }).toList());
        return response;
    }

    private static StorePortalSummary toSummary(StorePortalService.SummaryView view) {
        StorePortalSummary response = new StorePortalSummary();
        response.setId(view.id());
        response.setStoreId(view.storeId());
        response.setStoreName(view.storeName());
        response.setToken(view.token());
        response.setTokenCreatedAt(toOffsetDateTime(view.tokenCreatedAt()));
        response.setLastSyncAt(toOffsetDateTime(view.lastSyncAt()));
        response.setLastSyncError(view.lastSyncError());
        response.setLastPortalAccessAt(toOffsetDateTime(view.lastPortalAccessAt()));
        response.setUnreadMessages((int) view.unreadMessages());
        response.setPendingChanges((int) view.pendingChanges());
        response.setCreatedAt(toOffsetDateTime(view.createdAt()));
        response.setOwnerName(view.ownerName());
        response.setOwnedByMe(view.ownedByMe());
        return response;
    }

    private static StorePortalDetail toDetail(StorePortalService.DetailView view) {
        StorePortalDetail response = new StorePortalDetail();
        response.setId(view.portal().getId());
        response.setStoreId(view.portal().getStoreId());
        response.setStoreName(view.portal().getStoreName());
        response.setOwnerName(view.ownerName());
        response.setReleaseDays(view.releaseDays());
        response.setLastSyncAt(toOffsetDateTime(view.portal().getLastSyncAt()));
        response.setLastSyncError(view.portal().getLastSyncError());
        response.setWeeklySlots(view.weeklySlots().stream().map(StorePortalController::toWeeklySlot).toList());
        response.setPlannedWeeklySlotsFrom(view.plannedWeeklySlotsFrom());
        response.setPlannedWeeklySlots(view.plannedWeeklySlots().stream().map(StorePortalController::toWeeklySlot).toList());
        response.setPickups(view.pickups().stream().map(StorePortalController::toPickup).toList());
        response.setActivities(view.activities().stream().map(StorePortalController::toActivity).toList());
        response.setMessages(view.messages().stream().map(StorePortalController::toMessage).toList());
        response.setUnreadMessages((int) view.unreadMessages());
        response.setWeeklyPlanHidden(view.weeklyPlanHidden());
        response.setInfoText(view.portal().getInfoText());
        response.setFoodsharingWeeklySlots(view.foodsharingWeeklySlots().stream().map(slot -> {
            StorePortalWeeklySlot item = new StorePortalWeeklySlot();
            item.setWeekday(slot.isoWeekday());
            item.setStartTime(slot.startTime());
            item.setTotalSlots(slot.totalSlots());
            item.setDescription(slot.description());
            return item;
        }).toList());
        boolean planDiffers = view.foodsharingWeeklyPlanDiffers();
        response.setFoodsharingWeeklyPlanDiffers(planDiffers);
        response.setFoodsharingWeeklyPlanBy(planDiffers ? view.portal().getFoodsharingWeeklyPlanBy() : null);
        response.setFoodsharingWeeklyPlanAt(planDiffers ? toOffsetDateTime(view.portal().getFoodsharingWeeklyPlanAt()) : null);
        response.setRegularPickupsOff(view.portal().isRegularPickupsOff());
        return response;
    }

    private static StorePortalDifferenceResolution toResolution(StorePortalDifferenceRequest request) {
        return request == null || request.getResolution() == null ? null : StorePortalDifferenceResolution.valueOf(request.getResolution().getValue());
    }

    private static StorePortalOwnerNotification toOwnerNotification(StorePortalService.OwnerNotificationView view) {
        StorePortalOwnerNotification response = new StorePortalOwnerNotification();
        response.setEnabled(view.enabled());
        response.setTelegramChatId(view.telegramChatId());
        response.setTelegramAvailable(view.telegramAvailable());
        response.setTelegramChats(view.telegramChats().stream().map(chat -> {
            TelegramChat item = new TelegramChat();
            item.setId(chat.id());
            item.setTitle(chat.title());
            item.setType(chat.type());
            return item;
        }).toList());
        return response;
    }

    private static StorePortalWeeklySlot toWeeklySlot(ch.it4user.foodsharing.domain.entity.StorePortalWeeklySlot slot) {
        StorePortalWeeklySlot response = new StorePortalWeeklySlot();
        response.setWeekday(slot.getWeekday());
        response.setStartTime(slot.getStartTime());
        response.setTotalSlots(slot.getTotalSlots());
        response.setDescription(slot.getDescription());
        return response;
    }

    /** Only the number of sign-ups leaves the server, never who signed in. */
    private static StorePortalPickupItem toPickup(StorePortalPickup pickup) {
        StorePortalPickupItem response = new StorePortalPickupItem();
        response.setId(pickup.getId());
        response.setPickupDate(toOffsetDateTime(pickup.getPickupDate()));
        response.setScheduleDate(toOffsetDateTime(pickup.getScheduleDate()));
        boolean differentOnFoodsharing = pickup.getFoodsharingDate() != null && !pickup.getFoodsharingDate().equals(pickup.getPickupDate());
        response.setFoodsharingDate(differentOnFoodsharing ? toOffsetDateTime(pickup.getFoodsharingDate()) : null);
        response.setTotalSlots(pickup.getTotalSlots());
        response.setBookedSlots(pickup.isRemoved() ? 0 : pickup.getBookedSlots());
        response.setDescription(pickup.getDescription());
        response.setRemoved(pickup.isRemoved());
        response.setAdded(pickup.getScheduleDate() == null);
        response.setChanged(pickup.isManuallyChanged());
        response.setNote(pickup.getNote());
        response.setSyncStatus(ch.it4user.foodsharing.openapi.model.StorePortalSyncStatus.fromValue(
                (pickup.getSyncStatus() == null ? StorePortalSyncStatus.PENDING : pickup.getSyncStatus()).name()));
        response.setSyncMessage(pickup.getSyncMessage());
        response.setFoodsharingDifference(pickup.getFoodsharingDifference() == null ? null
                : ch.it4user.foodsharing.openapi.model.StorePortalFoodsharingDifference.fromValue(pickup.getFoodsharingDifference().name()));
        response.setFoodsharingDifferenceBy(pickup.getFoodsharingDifferenceBy());
        response.setFoodsharingDifferenceAt(toOffsetDateTime(pickup.getFoodsharingDifferenceAt()));
        return response;
    }

    private static StorePortalActivityItem toActivity(StorePortalActivity activity) {
        StorePortalActivityItem response = new StorePortalActivityItem();
        response.setId(activity.getId());
        response.setCreatedAt(toOffsetDateTime(activity.getCreatedAt()));
        response.setActor(StorePortalActor.fromValue(activity.getActor().name()));
        response.setActorName(activity.getActorName());
        response.setAction(StorePortalAction.fromValue(activity.getAction().name()));
        response.setPickupDate(toOffsetDateTime(activity.getPickupDate()));
        response.setNewPickupDate(toOffsetDateTime(activity.getNewPickupDate()));
        response.setTotalSlots(activity.getTotalSlots());
        response.setAffectedCount(activity.getAffectedCount());
        response.setReason(activity.getReason());
        response.setDetails(activity.getDetails());
        return response;
    }

    private static StorePortalMessageItem toMessage(StorePortalMessage message) {
        StorePortalMessageItem response = new StorePortalMessageItem();
        response.setId(message.getId());
        response.setCreatedAt(toOffsetDateTime(message.getCreatedAt()));
        response.setAuthor(StorePortalActor.fromValue(message.getAuthor().name()));
        response.setAuthorName(message.getAuthorName());
        response.setBody(message.getBody());
        return response;
    }

    private static Instant toInstant(OffsetDateTime value) {
        return value == null ? null : value.toInstant();
    }

    private static OffsetDateTime toOffsetDateTime(Instant value) {
        return value == null ? null : value.atOffset(ZoneOffset.UTC);
    }
}
