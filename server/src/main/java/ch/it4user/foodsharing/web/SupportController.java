package ch.it4user.foodsharing.web;

import ch.it4user.foodsharing.domain.entity.SupportRequest;
import ch.it4user.foodsharing.openapi.api.SupportApi;
import ch.it4user.foodsharing.openapi.model.SupportClientPlatform;
import ch.it4user.foodsharing.openapi.model.SupportCommentReporterMessage;
import ch.it4user.foodsharing.openapi.model.SupportRequestCommentCreateRequest;
import ch.it4user.foodsharing.openapi.model.SupportRequestAssignRequest;
import ch.it4user.foodsharing.openapi.model.SupportRequestAssignee;
import ch.it4user.foodsharing.openapi.model.SupportRequestCategory;
import ch.it4user.foodsharing.openapi.model.SupportRequestCreateRequest;
import ch.it4user.foodsharing.openapi.model.SupportRequestListResponse;
import ch.it4user.foodsharing.openapi.model.SupportRequestResponse;
import ch.it4user.foodsharing.openapi.model.SupportRequestStatus;
import ch.it4user.foodsharing.openapi.model.SupportRequestStatusUpdateRequest;
import ch.it4user.foodsharing.service.SupportRequestService;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class SupportController implements SupportApi {

    private final SupportRequestService supportRequestService;
    private final HttpServletRequest httpRequest;

    public SupportController(SupportRequestService supportRequestService, HttpServletRequest httpRequest) {
        this.supportRequestService = supportRequestService;
        this.httpRequest = httpRequest;
    }

    @Override
    public ResponseEntity<SupportRequestResponse> createSupportRequest(SupportRequestCreateRequest request) {
        SupportRequest created = supportRequestService.create(new SupportRequestService.NewSupportRequest(
                request.getCategory() == null ? null
                        : ch.it4user.foodsharing.domain.enumtype.SupportRequestCategory.valueOf(request.getCategory().getValue()),
                request.getMessage(),
                request.getBezirkSlug(),
                request.getContactFoodsharingId(),
                request.getContactName(),
                request.getClientVersion(),
                request.getPlatform() == null ? null
                        : ch.it4user.foodsharing.domain.enumtype.SupportClientPlatform.valueOf(request.getPlatform().getValue()),
                request.getPageUrl(),
                request.getUserAgent()), httpRequest.getRemoteAddr());
        return ResponseEntity.status(HttpStatus.CREATED).body(toResponse(created));
    }

    @Override
    public ResponseEntity<SupportRequestListResponse> listSupportRequests(SupportRequestStatus status, Boolean assignedToMe, Integer page, Integer size) {
        Page<SupportRequest> result = supportRequestService.list(
                status == null ? null : ch.it4user.foodsharing.domain.enumtype.SupportRequestStatus.valueOf(status.getValue()),
                Boolean.TRUE.equals(assignedToMe), page == null ? 0 : page, size == null ? 20 : size);
        SupportRequestListResponse response = new SupportRequestListResponse();
        java.util.Map<UUID, List<ch.it4user.foodsharing.domain.entity.SupportRequestComment>> comments =
                supportRequestService.comments(result.getContent().stream().map(SupportRequest::getId).toList());
        response.setRequests(result.getContent().stream()
                .map(request -> toResponse(request, comments.getOrDefault(request.getId(), List.of()))).toList());
        response.setPage(result.getNumber());
        response.setSize(result.getSize());
        response.setTotalElements(result.getTotalElements());
        response.setTotalPages(result.getTotalPages());
        SupportRequestService.Counts counts = supportRequestService.counts();
        response.setOpenCount(counts.open());
        response.setInProgressCount(counts.inProgress());
        response.setMyCount(counts.mine());
        return ResponseEntity.ok(response);
    }

    @Override
    public ResponseEntity<SupportRequestResponse> assignSupportRequest(UUID supportRequestId, SupportRequestAssignRequest request) {
        return ResponseEntity.ok(withComments(supportRequestService.assign(supportRequestId, request.getAssigneeUserId())));
    }

    @Override
    public ResponseEntity<ch.it4user.foodsharing.openapi.model.SupportRequestComment> addSupportRequestComment(UUID supportRequestId,
            SupportRequestCommentCreateRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(toComment(supportRequestService.addComment(supportRequestId,
                request.getMessage(), Boolean.TRUE.equals(request.getSendToReporter()))));
    }

    private SupportRequestResponse withComments(SupportRequest request) {
        return toResponse(request, supportRequestService.comments(List.of(request.getId())).getOrDefault(request.getId(), List.of()));
    }

    private static ch.it4user.foodsharing.openapi.model.SupportRequestComment toComment(ch.it4user.foodsharing.domain.entity.SupportRequestComment comment) {
        ch.it4user.foodsharing.openapi.model.SupportRequestComment response = new ch.it4user.foodsharing.openapi.model.SupportRequestComment();
        response.setId(comment.getId());
        response.setAuthorName(comment.getAuthorName());
        response.setMessage(comment.getMessage());
        response.setCreatedAt(toOffsetDateTime(comment.getCreatedAt()));
        response.setReporterMessage(SupportCommentReporterMessage.fromValue(comment.getReporterMessage().name()));
        response.setStatusChange(comment.getStatusChange() == null ? null : SupportRequestStatus.fromValue(comment.getStatusChange().name()));
        response.setAssigneeChange(comment.getAssigneeChange() == null ? null
                : ch.it4user.foodsharing.openapi.model.SupportAssigneeChange.fromValue(comment.getAssigneeChange().name()));
        response.setAssigneeName(comment.getAssigneeName());
        response.setFromReporter(comment.isFromReporter());
        return response;
    }

    @Override
    public ResponseEntity<ch.it4user.foodsharing.openapi.model.SupportReplyThreadResponse> getSupportReplyThread(String replyToken) {
        return ResponseEntity.ok(toThread(supportRequestService.replyThread(replyToken)));
    }

    @Override
    public ResponseEntity<ch.it4user.foodsharing.openapi.model.SupportReplyThreadResponse> replyToSupportRequest(String replyToken,
            ch.it4user.foodsharing.openapi.model.SupportReplyCreateRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(toThread(
                supportRequestService.reply(replyToken, request.getMessage(), httpRequest.getRemoteAddr())));
    }

    private static ch.it4user.foodsharing.openapi.model.SupportReplyThreadResponse toThread(SupportRequestService.ReplyThread thread) {
        SupportRequest request = thread.request();
        ch.it4user.foodsharing.openapi.model.SupportReplyThreadResponse response = new ch.it4user.foodsharing.openapi.model.SupportReplyThreadResponse();
        response.setCategory(SupportRequestCategory.fromValue(request.getCategory().name()));
        response.setMessage(thread.showRequestText() ? request.getMessage() : null);
        response.setStatus(SupportRequestStatus.fromValue(request.getStatus().name()));
        response.setCreatedAt(toOffsetDateTime(request.getCreatedAt()));
        response.setEntries(thread.entries().stream().map(entry -> {
            ch.it4user.foodsharing.openapi.model.SupportReplyEntry item = new ch.it4user.foodsharing.openapi.model.SupportReplyEntry();
            item.setCreatedAt(toOffsetDateTime(entry.getCreatedAt()));
            item.setAuthorName(entry.getAuthorName());
            item.setMessage(entry.getMessage());
            item.setFromReporter(entry.isFromReporter());
            item.setStatusChange(entry.getStatusChange() == null ? null : SupportRequestStatus.fromValue(entry.getStatusChange().name()));
            return item;
        }).toList());
        return response;
    }

    @Override
    public ResponseEntity<List<SupportRequestAssignee>> listSupportRequestAssignees() {
        return ResponseEntity.ok(supportRequestService.assignees().stream().map(user -> {
            SupportRequestAssignee assignee = new SupportRequestAssignee();
            assignee.setUserId(user.getId());
            assignee.setName(user.getName() == null ? user.getFoodsharingId() : user.getName());
            return assignee;
        }).toList());
    }

    @Override
    public ResponseEntity<SupportRequestResponse> updateSupportRequestStatus(UUID supportRequestId,
            SupportRequestStatusUpdateRequest request) {
        return ResponseEntity.ok(withComments(supportRequestService.updateStatus(supportRequestId,
                ch.it4user.foodsharing.domain.enumtype.SupportRequestStatus.valueOf(request.getStatus().getValue()))));
    }

    private static SupportRequestResponse toResponse(SupportRequest request) {
        return toResponse(request, List.of());
    }

    private static SupportRequestResponse toResponse(SupportRequest request, List<ch.it4user.foodsharing.domain.entity.SupportRequestComment> comments) {
        SupportRequestResponse response = new SupportRequestResponse();
        response.setComments(comments.stream().map(SupportController::toComment).toList());
        response.setId(request.getId());
        response.setCategory(SupportRequestCategory.fromValue(request.getCategory().name()));
        response.setMessage(request.getMessage());
        response.setStatus(SupportRequestStatus.fromValue(request.getStatus().name()));
        response.setCreatedAt(toOffsetDateTime(request.getCreatedAt()));
        response.setDoneAt(toOffsetDateTime(request.getDoneAt()));
        response.setDoneByName(request.getDoneByName());
        response.setAssigneeUserId(request.getAssignee() == null ? null : request.getAssignee().getId());
        response.setAssigneeName(request.getAssignee() == null ? null : request.getAssignee().getName());
        response.setFoodsharingId(request.getContactFoodsharingId());
        response.setSignedIn(request.getUser() != null);
        response.setUserName(request.getContactName());
        response.setPhoneNumber(request.getUser() == null ? null : request.getUser().getPhoneNumber());
        response.setBezirkName(request.getBezirk() == null ? null : request.getBezirk().getName());
        response.setClientVersion(request.getClientVersion());
        response.setServerVersion(request.getServerVersion());
        response.setPlatform(request.getPlatform() == null ? null : SupportClientPlatform.fromValue(request.getPlatform().name()));
        response.setPageUrl(request.getPageUrl());
        response.setUserAgent(request.getUserAgent());
        return response;
    }

    private static OffsetDateTime toOffsetDateTime(Instant value) {
        return value == null ? null : OffsetDateTime.ofInstant(value, ZoneOffset.UTC);
    }
}
