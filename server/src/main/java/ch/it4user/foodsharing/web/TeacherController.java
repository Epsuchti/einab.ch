package ch.it4user.foodsharing.web;

import ch.it4user.foodsharing.domain.entity.EinAb;
import ch.it4user.foodsharing.domain.entity.User;
import ch.it4user.foodsharing.openapi.api.TeacherApi;
import ch.it4user.foodsharing.openapi.model.BookingListResponse;
import ch.it4user.foodsharing.openapi.model.BookingCommentListResponse;
import ch.it4user.foodsharing.openapi.model.BookingCommentResponse;
import ch.it4user.foodsharing.openapi.model.CreateBookingCommentRequest;
import ch.it4user.foodsharing.openapi.model.IcalCandidateListResponse;
import ch.it4user.foodsharing.openapi.model.SlotCommentsListResponse;
import ch.it4user.foodsharing.openapi.model.SlotCommentsResponse;
import ch.it4user.foodsharing.openapi.model.SlotResponse;
import ch.it4user.foodsharing.openapi.model.TeacherCommentTodoListResponse;
import ch.it4user.foodsharing.openapi.model.UpdateTeacherMeRequest;
import ch.it4user.foodsharing.openapi.model.AssignTeacherBezirkRequest;
import ch.it4user.foodsharing.openapi.model.AssignTeacherToEinAbRequest;
import ch.it4user.foodsharing.openapi.model.TeacherAssignmentOptionListResponse;
import ch.it4user.foodsharing.openapi.model.TeacherEinAbListResponse;
import ch.it4user.foodsharing.openapi.model.TeacherEinAbResponse;
import ch.it4user.foodsharing.openapi.model.TeacherSelfResponse;
import ch.it4user.foodsharing.openapi.model.UpsertEinAbRequest;
import ch.it4user.foodsharing.openapi.model.Language;
import ch.it4user.foodsharing.openapi.model.PrivateInfoTemplateListResponse;
import ch.it4user.foodsharing.openapi.model.PrivateInfoTemplateResponse;
import ch.it4user.foodsharing.repository.SlotRepository;
import ch.it4user.foodsharing.openapi.model.NewcomerFunnelResponse;
import ch.it4user.foodsharing.service.CurrentActorService;
import ch.it4user.foodsharing.service.NewcomerProgressService;
import ch.it4user.foodsharing.service.TeacherIcalFeedService;
import ch.it4user.foodsharing.service.TeacherService;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class TeacherController implements TeacherApi {

    private final TeacherService teacherService;
    private final CurrentActorService currentActorService;
    private final SlotRepository slotRepository;
    private final ApiModelMapper mapper;
    private final TeacherIcalFeedService teacherIcalFeedService;
    private final NewcomerProgressService newcomerProgressService;

    public TeacherController(TeacherService teacherService,
                             CurrentActorService currentActorService,
                             SlotRepository slotRepository,
                             ApiModelMapper mapper,
                             TeacherIcalFeedService teacherIcalFeedService,
                             NewcomerProgressService newcomerProgressService) {
        this.newcomerProgressService = newcomerProgressService;
        this.teacherService = teacherService;
        this.currentActorService = currentActorService;
        this.slotRepository = slotRepository;
        this.mapper = mapper;
        this.teacherIcalFeedService = teacherIcalFeedService;
    }

    @Override
    public ResponseEntity<TeacherSelfResponse> getTeacherMe() {
        User teacher = currentActorService.requireTeacher();
        return ResponseEntity.ok(mapper.toTeacherSelfResponse(
                teacher,
                teacherService.getIcalCandidates(teacher),
                teacherIcalFeedService.getFeedLink(teacher)));
    }

    @Override
    public ResponseEntity<NewcomerFunnelResponse> getTeacherNewcomerFunnel(String bezirkSlug, Integer days) {
        User teacher = currentActorService.requireTeacher();
        return ResponseEntity.ok(mapper.toNewcomerFunnelResponse(
                newcomerProgressService.getFunnel(bezirkSlug, days, false, java.util.Optional.of(teacher))));
    }

    @Override
    public ResponseEntity<PrivateInfoTemplateListResponse> getTeacherPrivateInfoTemplates() {
        PrivateInfoTemplateListResponse response = new PrivateInfoTemplateListResponse();
        response.setTemplates(teacherService.findPrivateInfoTemplates(currentActorService.requireTeacher()).stream()
                .map(template -> {
                    PrivateInfoTemplateResponse item = new PrivateInfoTemplateResponse();
                    item.setCategory(ch.it4user.foodsharing.openapi.model.EinAbCategory.valueOf(template.getCategory().name()));
                    item.setStoreName(template.getStoreName());
                    item.setStoreKey(template.getStoreKey());
                    item.setContent(template.getContent());
                    item.setUpdatedAt(template.getUpdatedAt().atOffset(java.time.ZoneOffset.UTC));
                    return item;
                })
                .toList());
        return ResponseEntity.ok(response);
    }

    @Override
    public ResponseEntity<TeacherSelfResponse> updateTeacherMe(UpdateTeacherMeRequest updateTeacherMeRequest) {
        User teacher = currentActorService.requireTeacher();
        User updated = teacherService.updateProfile(
                teacher,
                null,
                updateTeacherMeRequest.getIcalLink(),
                mapLanguage(updateTeacherMeRequest.getLanguage()));
        return ResponseEntity.ok(mapper.toTeacherSelfResponse(
                updated,
                teacherService.getIcalCandidates(updated),
                teacherIcalFeedService.getFeedLink(updated)));
    }

    @Override
    public ResponseEntity<ch.it4user.foodsharing.openapi.model.TeacherResponse> assignTeacherBezirk(
            AssignTeacherBezirkRequest request) {
        return ResponseEntity.ok(mapper.toTeacherResponse(
                teacherService.assignBezirk(currentActorService.requireTeacher(), request.getBezirkSlug())));
    }

    @Override
    public ResponseEntity<TeacherEinAbListResponse> getTeacherEinAbs(String bezirkSlug, Integer page, Integer size, Boolean pastOnly) {
        User teacher = currentActorService.requireTeacher();
        org.springframework.data.domain.Page<EinAb> einAbs = teacherService.findTeacherEinAbs(
                bezirkSlug, teacher, page == null ? 0 : page, size == null ? 20 : size, pastOnly != null && pastOnly);
        return ResponseEntity.ok(mapTeacherEinAbs(einAbs));
    }

    @Override
    public ResponseEntity<TeacherEinAbResponse> createTeacherEinAb(String bezirkSlug, UpsertEinAbRequest upsertEinAbRequest) {
        User teacher = currentActorService.requireTeacher();
        EinAb einAb = teacherService.createEinAb(
                bezirkSlug,
                teacher,
                ch.it4user.foodsharing.domain.enumtype.EinAbCategory.valueOf(upsertEinAbRequest.getCategory().getValue()),
                toInstant(upsertEinAbRequest.getStartDateTime()),
                upsertEinAbRequest.getLocation(),
                upsertEinAbRequest.getPublicLocation(),
                upsertEinAbRequest.getBusinessName(),
                upsertEinAbRequest.getPrivateAddress(),
                upsertEinAbRequest.getPublicGeneralLocation(),
                upsertEinAbRequest.getOnlineCallLink() == null ? null : upsertEinAbRequest.getOnlineCallLink().toString(),
                upsertEinAbRequest.getPrivateInfo(),
                upsertEinAbRequest.getPublicInfo(),
                Boolean.TRUE.equals(upsertEinAbRequest.getSavePrivateInfoAsTemplate()),
                upsertEinAbRequest.getVisitFairteiler(),
                upsertEinAbRequest.getSlotCount(),
                upsertEinAbRequest.getMinimumPickupCount()
        );
        return ResponseEntity.status(201).body(mapTeacherEinAb(einAb));
    }

    @Override
    public ResponseEntity<TeacherEinAbResponse> updateTeacherEinAb(
            String bezirkSlug,
            UUID einAbId,
            UpsertEinAbRequest upsertEinAbRequest) {
        User teacher = currentActorService.requireTeacher();
        EinAb einAb = teacherService.updateEinAb(
                bezirkSlug,
                teacher,
                einAbId,
                ch.it4user.foodsharing.domain.enumtype.EinAbCategory.valueOf(upsertEinAbRequest.getCategory().getValue()),
                toInstant(upsertEinAbRequest.getStartDateTime()),
                upsertEinAbRequest.getLocation(),
                upsertEinAbRequest.getPublicLocation(),
                upsertEinAbRequest.getBusinessName(),
                upsertEinAbRequest.getPrivateAddress(),
                upsertEinAbRequest.getPublicGeneralLocation(),
                upsertEinAbRequest.getOnlineCallLink() == null ? null : upsertEinAbRequest.getOnlineCallLink().toString(),
                upsertEinAbRequest.getPrivateInfo(),
                upsertEinAbRequest.getPublicInfo(),
                Boolean.TRUE.equals(upsertEinAbRequest.getSavePrivateInfoAsTemplate()),
                upsertEinAbRequest.getVisitFairteiler(),
                upsertEinAbRequest.getSlotCount(),
                upsertEinAbRequest.getMinimumPickupCount(),
                currentActorService.canManageUsers()
        );
        return ResponseEntity.ok(mapTeacherEinAb(einAb));
    }

    @Override
    public ResponseEntity<TeacherEinAbResponse> createTeacherHistoricalEinAb(
            String bezirkSlug, UUID bookingUserId, ch.it4user.foodsharing.openapi.model.CreateHistoricalEinAbRequest request) {
        // The giver is always the signed-in teacher; the request cannot name another one.
        User teacher = currentActorService.requireTeacher();
        EinAb einAb = teacherService.recordSpontaneousEinAb(
                bezirkSlug,
                teacher,
                bookingUserId,
                ch.it4user.foodsharing.domain.enumtype.EinAbCategory.valueOf(request.getCategory().getValue()),
                toInstant(request.getStartDateTime()),
                request.getBusinessName(),
                Boolean.TRUE.equals(request.getVisitFairteiler()),
                request.getComment());
        return ResponseEntity.status(org.springframework.http.HttpStatus.CREATED).body(mapTeacherEinAb(einAb));
    }

    @Override
    public ResponseEntity<ch.it4user.foodsharing.openapi.model.BookingUserOptionListResponse> searchTeacherBookingUsers(
            String bezirkSlug, String query) {
        User teacher = currentActorService.requireTeacher();
        ch.it4user.foodsharing.openapi.model.BookingUserOptionListResponse response =
                new ch.it4user.foodsharing.openapi.model.BookingUserOptionListResponse();
        response.setUsers(teacherService.searchBookingUsers(bezirkSlug, teacher, query).stream()
                .map(user -> {
                    ch.it4user.foodsharing.openapi.model.BookingUserOption option =
                            new ch.it4user.foodsharing.openapi.model.BookingUserOption();
                    option.setId(user.getId());
                    option.setName(user.getName());
                    option.setFoodsharingId(user.getFoodsharingId());
                    return option;
                })
                .toList());
        return ResponseEntity.ok(response);
    }

    @Override
    public ResponseEntity<TeacherAssignmentOptionListResponse> getTeacherAssignableTeachers(String bezirkSlug) {
        User teacher = currentActorService.requireTeacher();
        TeacherAssignmentOptionListResponse response = new TeacherAssignmentOptionListResponse();
        response.setTeachers(teacherService.findAssignableTeachers(bezirkSlug, teacher).stream()
                .map(mapper::toTeacherAssignmentOption)
                .toList());
        return ResponseEntity.ok(response);
    }

    @Override
    public ResponseEntity<Void> deleteTeacherEinAb(String bezirkSlug, UUID einAbId) {
        teacherService.deleteEinAb(
                bezirkSlug,
                currentActorService.requireTeacher(),
                einAbId,
                currentActorService.canManageUsers());
        return ResponseEntity.noContent().build();
    }

    @Override
    public ResponseEntity<BookingListResponse> getTeacherBookings(String bezirkSlug, Integer page, Integer size) {
        return ResponseEntity.ok(mapper.toBookingListResponse(
                teacherService.findTeacherBookings(
                        bezirkSlug,
                        currentActorService.requireTeacher(),
                        page == null ? 0 : page,
                        size == null ? 20 : size)));
    }

    @Override
    public ResponseEntity<BookingCommentResponse> addTeacherSlotComment(
            String bezirkSlug,
            UUID slotId,
            CreateBookingCommentRequest createBookingCommentRequest) {
        return ResponseEntity.status(201).body(mapper.toBookingCommentResponse(
                teacherService.addSlotComment(
                        bezirkSlug,
                        currentActorService.requireTeacher(),
                        slotId,
                        createBookingCommentRequest.getComment())));
    }

    @Override
    public ResponseEntity<BookingCommentResponse> updateOwnComment(UUID commentId, CreateBookingCommentRequest request) {
        return ResponseEntity.ok(mapper.toBookingCommentResponse(
                teacherService.updateOwnComment(currentActorService.requireTeacher(), commentId, request.getComment())));
    }

    @Override
    public ResponseEntity<Void> deleteOwnComment(UUID commentId) {
        teacherService.deleteOwnComment(currentActorService.requireTeacher(), commentId);
        return ResponseEntity.noContent().build();
    }

    @Override
    public ResponseEntity<BookingCommentListResponse> getTeacherSlotEarlierComments(String bezirkSlug, UUID slotId) {
        return ResponseEntity.ok(mapper.toBookingCommentListResponse(
                teacherService.findEarlierSlotComments(
                        bezirkSlug,
                        currentActorService.requireTeacher(),
                        slotId)));
    }

    @Override
    public ResponseEntity<SlotCommentsListResponse> getTeacherSlotsComments(String bezirkSlug, List<UUID> slotIds) {
        Map<UUID, List<ch.it4user.foodsharing.domain.entity.BookingComment>> commentsBySlotId = teacherService.findSlotsComments(
                bezirkSlug, currentActorService.requireTeacher(), slotIds);
        SlotCommentsListResponse response = new SlotCommentsListResponse();
        response.setSlots(commentsBySlotId.entrySet().stream().map(entry -> {
            SlotCommentsResponse slotComments = new SlotCommentsResponse();
            slotComments.setSlotId(entry.getKey());
            slotComments.setComments(entry.getValue().stream().map(mapper::toBookingCommentResponse).toList());
            return slotComments;
        }).toList());
        return ResponseEntity.ok(response);
    }

    @Override
    public ResponseEntity<TeacherCommentTodoListResponse> getTeacherCommentTodos(String bezirkSlug) {
        TeacherCommentTodoListResponse response = new TeacherCommentTodoListResponse();
        response.setEinAbs(teacherService.findCommentTodos(bezirkSlug, currentActorService.requireTeacher()).entrySet().stream()
                .map(entry -> mapper.toTeacherEinAbResponse(entry.getKey(), entry.getValue()))
                .toList());
        return ResponseEntity.ok(response);
    }

    @Override
    public ResponseEntity<BookingCommentListResponse> getTeacherSlotComments(String bezirkSlug, UUID slotId) {
        return ResponseEntity.ok(mapper.toBookingCommentListResponse(
                teacherService.findSlotComments(
                        bezirkSlug,
                        currentActorService.requireTeacher(),
                        slotId)));
    }

    @Override
    public ResponseEntity<IcalCandidateListResponse> getTeacherIcalCandidates(
            Integer page,
            Integer size) {
        User teacher = currentActorService.requireTeacher();
        List<ch.it4user.foodsharing.openapi.model.IcalCandidate> candidates = teacherService.getIcalCandidates(teacher);
        int safePage = page == null ? 0 : Math.max(page, 0);
        int safeSize = size == null ? 20 : Math.min(Math.max(size, 1), 100);
        int fromIndex = Math.min(safePage * safeSize, candidates.size());
        int toIndex = Math.min(fromIndex + safeSize, candidates.size());
        org.springframework.data.domain.Page<ch.it4user.foodsharing.openapi.model.IcalCandidate> candidatePage =
                new org.springframework.data.domain.PageImpl<>(
                        candidates.subList(fromIndex, toIndex),
                        org.springframework.data.domain.PageRequest.of(safePage, safeSize),
                        candidates.size());
        return ResponseEntity.ok(mapper.toIcalCandidateListResponse(candidatePage));
    }

    @Override
    public ResponseEntity<String> getTeacherIcalFeed(String token) {
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType("text/calendar; charset=UTF-8"))
                .body(teacherIcalFeedService.renderFeed(token));
    }

    @Override
    public ResponseEntity<String> downloadTeacherEinAbIcal(String bezirkSlug, UUID einAbId) {
        EinAb einAb = teacherService.findTeacherEinAb(
                bezirkSlug,
                currentActorService.requireTeacher(),
                einAbId,
                currentActorService.canManageUsers());
        return ResponseEntity.ok()
                .header("Content-Disposition", "attachment; filename=einab-" + einAbId + ".ics")
                .contentType(MediaType.parseMediaType("text/calendar; charset=UTF-8"))
                .body(teacherIcalFeedService.renderEinAb(einAb));
    }

    @Override
    public ResponseEntity<SlotResponse> cancelTeacherSlotBooking(
            String bezirkSlug, UUID slotId,
            ch.it4user.foodsharing.openapi.model.CancelTeacherSlotBookingRequest request) {
        return ResponseEntity.ok(mapper.toSlotResponse(
                teacherService.cancelBookedSlot(
                        bezirkSlug,
                        currentActorService.requireTeacher(),
                        slotId,
                        currentActorService.canManageUsers(),
                        request == null ? null : request.getReason())));
    }

    @Override
    public ResponseEntity<SlotResponse> countTeacherSlotBooking(String bezirkSlug, UUID slotId) {
        return ResponseEntity.ok(mapper.toSlotResponse(
                teacherService.countCancelledSlot(
                        bezirkSlug,
                        currentActorService.requireTeacher(),
                        slotId,
                        currentActorService.canManageUsers())));
    }

    @Override
    public ResponseEntity<SlotResponse> setTeacherSlotFairteilerVisit(
            String bezirkSlug,
            UUID slotId,
            ch.it4user.foodsharing.openapi.model.FairteilerVisitRequest request) {
        return ResponseEntity.ok(mapper.toSlotResponse(
                teacherService.setFairteilerVisited(
                        bezirkSlug,
                        currentActorService.requireTeacher(),
                        slotId,
                        Boolean.TRUE.equals(request.getVisited()),
                        currentActorService.canManageUsers())));
    }

    @Override
    public ResponseEntity<TeacherEinAbResponse> assignTeacherToEinAb(
            String bezirkSlug,
            UUID einAbId,
            AssignTeacherToEinAbRequest request) {
        EinAb einAb = teacherService.assignTeacherToEinAb(
                        bezirkSlug,
                        currentActorService.requireTeacher(),
                        einAbId,
                        request.getTeacherId());
        return ResponseEntity.ok(mapper.toTeacherEinAbResponse(
                einAb,
                slotRepository.findAllByEinAbOrderByCreatedAtAsc(einAb)));
    }

    private TeacherEinAbListResponse mapTeacherEinAbs(org.springframework.data.domain.Page<EinAb> einAbs) {
        Map<UUID, List<ch.it4user.foodsharing.domain.entity.Slot>> slotsByEinAb = slotRepository
                .findAllByEinAbInOrderByEinAbStartDateTimeAsc(einAbs.getContent())
                .stream()
                .collect(Collectors.groupingBy(slot -> slot.getEinAb().getId()));
        return mapper.toTeacherEinAbListResponse(new org.springframework.data.domain.PageImpl<>(
                einAbs.getContent().stream()
                .map(einAb -> mapper.toTeacherEinAbResponse(einAb, slotsByEinAb.getOrDefault(einAb.getId(), List.of())))
                .toList(),
                einAbs.getPageable(),
                einAbs.getTotalElements()));
    }

    private TeacherEinAbResponse mapTeacherEinAb(EinAb einAb) {
        Map<UUID, List<ch.it4user.foodsharing.domain.entity.Slot>> slotsByEinAb = slotRepository
                .findAllByEinAbInOrderByEinAbStartDateTimeAsc(List.of(einAb))
                .stream()
                .collect(Collectors.groupingBy(slot -> slot.getEinAb().getId()));
        return mapper.toTeacherEinAbResponse(einAb, slotsByEinAb.getOrDefault(einAb.getId(), List.of()));
    }

    private ch.it4user.foodsharing.domain.enumtype.LanguageCode mapLanguage(Language language) {
        return ch.it4user.foodsharing.domain.enumtype.LanguageCode.fromCode(language == null ? "de" : language.getValue());
    }

    private java.time.Instant toInstant(OffsetDateTime value) {
        return value == null ? null : value.toInstant();
    }

}
