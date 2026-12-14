package ch.it4user.foodsharing.service;

import ch.it4user.foodsharing.config.AppVersionResolver;
import ch.it4user.foodsharing.domain.entity.Bezirk;
import ch.it4user.foodsharing.domain.entity.SupportRequest;
import ch.it4user.foodsharing.domain.entity.SupportRequestComment;
import ch.it4user.foodsharing.domain.enumtype.SupportAssigneeChange;
import ch.it4user.foodsharing.domain.enumtype.SupportCommentReporterMessage;
import ch.it4user.foodsharing.domain.entity.User;
import ch.it4user.foodsharing.domain.enumtype.LanguageCode;
import ch.it4user.foodsharing.domain.enumtype.SupportClientPlatform;
import ch.it4user.foodsharing.domain.enumtype.SupportRequestCategory;
import ch.it4user.foodsharing.domain.enumtype.SupportRequestStatus;
import ch.it4user.foodsharing.repository.BezirkRepository;
import ch.it4user.foodsharing.repository.SupportRequestCommentRepository;
import ch.it4user.foodsharing.repository.SupportRequestRepository;
import ch.it4user.foodsharing.repository.UserRepository;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Support requests from the help page. Each new request is sent as a Foodsharing message to the admins of the
 * sender's Bezirk (all admins when the Bezirk has none), and listed on the admins' support page.
 */
@Service
public class SupportRequestService {

    private static final Logger log = LoggerFactory.getLogger(SupportRequestService.class);
    private static final int MAX_REQUESTS_PER_IP = 5;
    /** Replies on the reply page, per request: a conversation, so far more than new requests, but still bounded. */
    private static final int MAX_REPLIES_PER_REQUEST = 30;
    private static final Duration RATE_WINDOW = Duration.ofHours(1);
    private static final java.security.SecureRandom SECURE_RANDOM = new java.security.SecureRandom();

    private final SupportRequestRepository supportRequestRepository;
    private final SupportRequestCommentRepository commentRepository;
    private final UserRepository userRepository;
    private final BezirkRepository bezirkRepository;
    private final CurrentActorService currentActorService;
    private final AppVersionResolver appVersionResolver;
    private final ApplicationEventPublisher eventPublisher;
    private final FoodsharingMessageService foodsharingMessageService;
    private final MessageTemplateService messageTemplateService;
    private final AppProperties appProperties;
    private final Map<String, Deque<Instant>> requestsByIp = new ConcurrentHashMap<>();
    private final Map<String, Deque<Instant>> repliesByToken = new ConcurrentHashMap<>();

    public SupportRequestService(SupportRequestRepository supportRequestRepository, SupportRequestCommentRepository commentRepository, UserRepository userRepository,
            BezirkRepository bezirkRepository, CurrentActorService currentActorService, AppVersionResolver appVersionResolver,
            ApplicationEventPublisher eventPublisher, FoodsharingMessageService foodsharingMessageService,
            MessageTemplateService messageTemplateService, AppProperties appProperties) {
        this.supportRequestRepository = supportRequestRepository;
        this.commentRepository = commentRepository;
        this.userRepository = userRepository;
        this.bezirkRepository = bezirkRepository;
        this.currentActorService = currentActorService;
        this.appVersionResolver = appVersionResolver;
        this.eventPublisher = eventPublisher;
        this.foodsharingMessageService = foodsharingMessageService;
        this.messageTemplateService = messageTemplateService;
        this.appProperties = appProperties;
    }

    public record NewSupportRequest(SupportRequestCategory category, String message, String bezirkSlug,
            String contactFoodsharingId, String contactName, String clientVersion, SupportClientPlatform platform,
            String pageUrl, String userAgent) {
    }

    @Transactional
    public SupportRequest create(NewSupportRequest input, String clientIp) {
        User user = currentActorService.findCurrentUser().orElse(null);
        String message = trimToNull(input.message(), 4000);
        String contactFoodsharingId = user != null ? user.getFoodsharingId() : trimToNull(input.contactFoodsharingId(), 64);
        if (message == null || input.category() == null || contactFoodsharingId == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, ApiErrorCode.VALIDATION_FAILED,
                    List.of(message == null ? "message" : input.category() == null ? "category" : "contactFoodsharingId"));
        }
        checkRate(clientIp);

        SupportRequest request = new SupportRequest();
        request.setUser(user);
        request.setContactFoodsharingId(contactFoodsharingId);
        request.setContactName(user != null ? user.getName() : trimToNull(input.contactName(), 255));
        String bezirkSlug = trimToNull(input.bezirkSlug(), 100);
        Bezirk userBezirk = user == null || user.getBezirk() == null || !user.getBezirk().isActive() ? null : user.getBezirk();
        request.setBezirk(bezirkSlug == null ? userBezirk : bezirkRepository.findBySlugAndActiveTrue(bezirkSlug).orElse(userBezirk));
        request.setCategory(input.category());
        request.setMessage(message);
        request.setStatus(SupportRequestStatus.OPEN);
        request.setClientVersion(trimToNull(input.clientVersion(), 50));
        request.setServerVersion(trimToNull(appVersionResolver.resolve(), 50));
        request.setPlatform(input.platform());
        request.setPageUrl(trimToNull(input.pageUrl(), 500));
        request.setUserAgent(trimToNull(input.userAgent(), 500));
        SupportRequest saved = supportRequestRepository.save(request);
        eventPublisher.publishEvent(new SupportRequestCreatedEvent(saved.getId()));
        return saved;
    }

    /** Tells the Bezirk admins on Foodsharing. A failed message never fails the request; it is still on the support page. */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    @Transactional(readOnly = true, propagation = org.springframework.transaction.annotation.Propagation.REQUIRES_NEW)
    public void notifyAdmins(SupportRequestCreatedEvent event) {
        SupportRequest request = supportRequestRepository.findById(event.supportRequestId()).orElse(null);
        if (request == null) {
            return;
        }
        Bezirk bezirk = request.getBezirk();
        List<User> admins = bezirkAdmins(bezirk);
        String supportUrl = supportUrl(bezirk, admins);
        for (User admin : admins) {
            if (admin.getFoodsharingId() == null || admin.getFoodsharingId().equalsIgnoreCase(request.getContactFoodsharingId())) {
                continue;
            }
            LanguageCode language = admin.getPreferredLanguage() == null ? LanguageCode.DE : admin.getPreferredLanguage();
            try {
                foodsharingMessageService.send(admin.getFoodsharingId(),
                        messageTemplateService.supportRequestSubject(language, request.getCategory()),
                        messageTemplateService.supportRequestBody(language, request, bezirk == null ? null : bezirk.getName(), supportUrl));
            } catch (RuntimeException exception) {
                log.warn("Could not tell admin {} about support request {}: {}", admin.getFoodsharingId(), request.getId(), exception.getMessage());
            }
        }
    }

    /** The Bezirk's admins, or all admins when the request has no Bezirk or the Bezirk has none. */
    private List<User> bezirkAdmins(Bezirk bezirk) {
        List<User> admins = bezirk == null ? List.of() : userRepository.findAllByCanManageUsersTrueAndActiveTrueAndBezirk(bezirk);
        return admins.isEmpty() ? userRepository.findAllByCanManageUsersTrueAndActiveTrue() : admins;
    }

    private String supportUrl(Bezirk bezirk, List<User> admins) {
        return appProperties.getFrontend().getBaseUrl() + "/bezirke/"
                + (bezirk != null ? bezirk.getSlug() : admins.stream().map(User::getBezirk).filter(b -> b != null && b.isActive()).map(Bezirk::getSlug).findFirst().orElse(""))
                + "/admin?tab=support";
    }

    /** The reporter's view of a request on the reply page: the request and the entries the reporter got or wrote. */
    public record ReplyThread(SupportRequest request, List<SupportRequestComment> entries) {
        /** The request text is shown only when it was sent signed in; see {@link MessageTemplateService} for why. */
        public boolean showRequestText() {
            return request.getUser() != null;
        }
    }

    @Transactional(readOnly = true)
    public ReplyThread replyThread(String token) {
        SupportRequest request = findByToken(token);
        List<SupportRequestComment> entries = commentRepository.findAllForRequests(List.of(request.getId())).stream()
                .filter(entry -> entry.isFromReporter() || entry.getReporterMessage() == SupportCommentReporterMessage.SENT)
                .toList();
        return new ReplyThread(loaded(request), entries);
    }

    /**
     * Stores the reporter's reply from the reply page and tells the admins: the assignee, or the Bezirk's admins when
     * nobody has taken the request. A done request opens again (in progress when it still has an assignee).
     */
    @Transactional
    public ReplyThread reply(String token, String message, String clientIp) {
        SupportRequest request = findByToken(token);
        String text = trimToNull(message, 4000);
        if (text == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, ApiErrorCode.VALIDATION_FAILED, List.of("message"));
        }
        // Own limit per request, apart from the per-IP limit for new requests: replies are a conversation.
        checkRate(repliesByToken, request.getReplyToken(), MAX_REPLIES_PER_REQUEST);
        SupportRequestComment reply = new SupportRequestComment();
        reply.setSupportRequest(request);
        reply.setAuthorName(request.getContactName() == null ? request.getContactFoodsharingId() : request.getContactName());
        reply.setMessage(text);
        reply.setFromReporter(true);
        commentRepository.save(reply);
        if (request.getStatus() == SupportRequestStatus.DONE) {
            request.setStatus(request.getAssignee() == null ? SupportRequestStatus.OPEN : SupportRequestStatus.IN_PROGRESS);
            request.setDoneAt(null);
            request.setDoneByName(null);
        }
        eventPublisher.publishEvent(new SupportRequestReplyEvent(request.getId(), reply.getId()));
        return replyThread(token);
    }

    /** Tells the admins about a reply. A failed message never fails the reply; it is on the support page. */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    @Transactional(readOnly = true, propagation = org.springframework.transaction.annotation.Propagation.REQUIRES_NEW)
    public void notifyAdminsOfReply(SupportRequestReplyEvent event) {
        SupportRequest request = supportRequestRepository.findById(event.supportRequestId()).orElse(null);
        SupportRequestComment reply = commentRepository.findById(event.commentId()).orElse(null);
        if (request == null || reply == null) {
            return;
        }
        Bezirk bezirk = request.getBezirk();
        List<User> bezirkAdmins = bezirkAdmins(bezirk);
        List<User> recipients = request.getAssignee() != null && request.getAssignee().isActive()
                ? List.of(request.getAssignee()) : bezirkAdmins;
        String supportUrl = supportUrl(bezirk, bezirkAdmins);
        for (User admin : recipients) {
            if (admin.getFoodsharingId() == null || admin.getFoodsharingId().equalsIgnoreCase(request.getContactFoodsharingId())) {
                continue;
            }
            LanguageCode language = admin.getPreferredLanguage() == null ? LanguageCode.DE : admin.getPreferredLanguage();
            try {
                foodsharingMessageService.send(admin.getFoodsharingId(),
                        messageTemplateService.supportReplySubject(language),
                        messageTemplateService.supportReplyBody(language, request, reply.getMessage(), supportUrl));
            } catch (RuntimeException exception) {
                log.warn("Could not tell admin {} about the reply to support request {}: {}", admin.getFoodsharingId(), request.getId(), exception.getMessage());
            }
        }
    }

    private SupportRequest findByToken(String token) {
        String value = token == null ? null : token.trim();
        if (value == null || value.isEmpty() || value.length() > 64) {
            throw new ApiException(HttpStatus.NOT_FOUND, ApiErrorCode.RESOURCE_NOT_FOUND);
        }
        return supportRequestRepository.findByReplyToken(value)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, ApiErrorCode.RESOURCE_NOT_FOUND));
    }

    /** Link to the reporter's reply page; creates the request's secret token on first use. */
    private String replyUrl(SupportRequest request) {
        if (request.getReplyToken() == null) {
            byte[] bytes = new byte[24];
            SECURE_RANDOM.nextBytes(bytes);
            request.setReplyToken(java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(bytes));
            supportRequestRepository.saveAndFlush(request);
        }
        return appProperties.getFrontend().getBaseUrl() + "/support/" + request.getReplyToken();
    }

    /** Counts for the support page and the menu badge. {@code mine}: open requests plus the ones in progress assigned to the admin. */
    public record Counts(long open, long inProgress, long mine) {
    }

    /** {@code assignedToMe}: only requests assigned to the signed-in admin. */
    @Transactional(readOnly = true)
    public Page<SupportRequest> list(SupportRequestStatus status, boolean assignedToMe, int page, int size) {
        User admin = currentActorService.requireAdmin();
        return supportRequestRepository.findPage(status, assignedToMe ? admin.getId() : null,
                PageRequest.of(Math.max(page, 0), Math.min(Math.max(size, 1), 100)));
    }

    @Transactional(readOnly = true)
    public Counts counts() {
        User admin = currentActorService.requireAdmin();
        long open = supportRequestRepository.countByStatus(SupportRequestStatus.OPEN);
        long inProgress = supportRequestRepository.countByStatus(SupportRequestStatus.IN_PROGRESS);
        long mineInProgress = supportRequestRepository.countByStatusAndAssigneeId(SupportRequestStatus.IN_PROGRESS, admin.getId());
        return new Counts(open, inProgress, open + mineInProgress);
    }

    /** Admins a request can be assigned to, by name. */
    @Transactional(readOnly = true)
    public List<User> assignees() {
        currentActorService.requireAdmin();
        return userRepository.findAllByCanManageUsersTrueAndActiveTrue().stream()
                .sorted(java.util.Comparator.comparing(User::getName, java.util.Comparator.nullsLast(String.CASE_INSENSITIVE_ORDER)))
                .toList();
    }

    /**
     * OPEN takes the request back from its admin. IN_PROGRESS keeps the assignee, or assigns the request to the admin
     * who takes it. DONE keeps the assignee, so it shows who worked on it.
     */
    @Transactional
    public SupportRequest updateStatus(UUID id, SupportRequestStatus status) {
        User admin = currentActorService.requireAdmin();
        SupportRequest request = find(id);
        SupportRequestStatus previous = request.getStatus();
        User previousAssignee = request.getAssignee();
        request.setStatus(status);
        if (status == SupportRequestStatus.DONE) {
            request.setDoneAt(Instant.now());
            request.setDoneByName(admin.getName());
        } else {
            request.setDoneAt(null);
            request.setDoneByName(null);
        }
        if (status == SupportRequestStatus.OPEN) {
            request.setAssignee(null);
        } else if (status == SupportRequestStatus.IN_PROGRESS && request.getAssignee() == null) {
            request.setAssignee(admin);
        }
        logChange(request, admin, previous, previousAssignee);
        return loaded(request);
    }

    /**
     * Assigns the request to an admin, or unassigns it with {@code null}. Assigning an open request puts it in progress;
     * unassigning one in progress opens it again. A done request stays done.
     */
    @Transactional
    public SupportRequest assign(UUID id, UUID assigneeUserId) {
        User admin = currentActorService.requireAdmin();
        SupportRequest request = find(id);
        SupportRequestStatus previous = request.getStatus();
        User previousAssignee = request.getAssignee();
        if (assigneeUserId == null) {
            request.setAssignee(null);
            if (request.getStatus() == SupportRequestStatus.IN_PROGRESS) {
                request.setStatus(SupportRequestStatus.OPEN);
            }
        } else {
            User assignee = userRepository.findById(assigneeUserId)
                    .filter(user -> user.isActive() && user.isCanManageUsers())
                    .orElseThrow(() -> new ApiException(HttpStatus.BAD_REQUEST, ApiErrorCode.VALIDATION_FAILED, List.of("assigneeUserId")));
            request.setAssignee(assignee);
            if (request.getStatus() == SupportRequestStatus.OPEN) {
                request.setStatus(SupportRequestStatus.IN_PROGRESS);
            }
        }
        logChange(request, admin, previous, previousAssignee);
        return loaded(request);
    }

    /** Comments of the given requests, oldest first, by request id. */
    @Transactional(readOnly = true)
    public Map<UUID, List<SupportRequestComment>> comments(java.util.Collection<UUID> requestIds) {
        currentActorService.requireAdmin();
        if (requestIds.isEmpty()) {
            return Map.of();
        }
        return commentRepository.findAllForRequests(requestIds).stream()
                .collect(java.util.stream.Collectors.groupingBy(comment -> comment.getSupportRequest().getId(),
                        java.util.LinkedHashMap::new, java.util.stream.Collectors.toList()));
    }

    /**
     * Adds an admin comment. With {@code sendToReporter} it is also sent to the reporter as a Foodsharing message; the
     * comment records whether that worked, so the admins always see what the reporter got. A failed message keeps the comment.
     */
    @Transactional
    public SupportRequestComment addComment(UUID id, String message, boolean sendToReporter) {
        User admin = currentActorService.requireAdmin();
        SupportRequest request = find(id);
        String text = trimToNull(message, 4000);
        if (text == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, ApiErrorCode.VALIDATION_FAILED, List.of("message"));
        }
        SupportRequestComment comment = new SupportRequestComment();
        comment.setSupportRequest(request);
        comment.setAuthor(admin);
        comment.setAuthorName(admin.getName());
        comment.setMessage(text);
        comment.setReporterMessage(sendToReporter ? sendToReporter(request, admin, text) : SupportCommentReporterMessage.NOT_SENT);
        return commentRepository.save(comment);
    }

    private SupportCommentReporterMessage sendToReporter(SupportRequest request, User admin, String text) {
        LanguageCode language = reporterLanguage(request);
        return send(request, messageTemplateService.supportCommentSubject(language),
                messageTemplateService.supportCommentBody(language, request, admin.getName(), text, replyUrl(request)));
    }

    /**
     * Records a status or assignee change as an entry in the request's history. Taking a request (IN_PROGRESS) and
     * finishing it (DONE) also tell the reporter, and the entry records whether that message went out; reopening and
     * handing over stay internal. The in-progress message goes out only once per request, so moving a request back and
     * forth does not repeat it.
     */
    private void logChange(SupportRequest request, User admin, SupportRequestStatus previousStatus, User previousAssignee) {
        SupportRequestStatus status = request.getStatus();
        User assignee = request.getAssignee();
        boolean statusChanged = status != previousStatus;
        boolean assigneeChanged = !java.util.Objects.equals(previousAssignee == null ? null : previousAssignee.getId(),
                assignee == null ? null : assignee.getId());
        if (!statusChanged && !assigneeChanged) {
            return;
        }
        SupportRequestComment entry = new SupportRequestComment();
        entry.setSupportRequest(request);
        entry.setAuthor(admin);
        entry.setAuthorName(admin.getName());
        entry.setMessage("");
        entry.setStatusChange(statusChanged ? status : null);
        entry.setAssigneeChange(!assigneeChanged ? null : assignee == null ? SupportAssigneeChange.UNASSIGNED : SupportAssigneeChange.ASSIGNED);
        entry.setAssigneeName(assignee == null ? null : assignee.getName());
        entry.setReporterMessage(statusChanged && status != SupportRequestStatus.OPEN ? tellReporter(request, admin, status) : SupportCommentReporterMessage.NOT_SENT);
        commentRepository.save(entry);
    }

    private SupportCommentReporterMessage tellReporter(SupportRequest request, User admin, SupportRequestStatus status) {
        boolean alreadyTold = status == SupportRequestStatus.IN_PROGRESS
                && commentRepository.findAllForRequests(List.of(request.getId())).stream()
                        .anyMatch(entry -> entry.getStatusChange() == SupportRequestStatus.IN_PROGRESS
                                && entry.getReporterMessage() == SupportCommentReporterMessage.SENT);
        if (alreadyTold) {
            return SupportCommentReporterMessage.NOT_SENT;
        }
        String handlerName = status == SupportRequestStatus.IN_PROGRESS && request.getAssignee() != null
                ? request.getAssignee().getName() : admin.getName();
        LanguageCode language = reporterLanguage(request);
        return send(request, messageTemplateService.supportStatusSubject(language, status),
                messageTemplateService.supportStatusBody(language, request, handlerName, status, replyUrl(request)));
    }

    private static LanguageCode reporterLanguage(SupportRequest request) {
        return request.getUser() == null || request.getUser().getPreferredLanguage() == null
                ? LanguageCode.DE : request.getUser().getPreferredLanguage();
    }

    /** Sends a Foodsharing message to the reporter. A failure is logged and returned, never thrown. */
    private SupportCommentReporterMessage send(SupportRequest request, String subject, String body) {
        try {
            foodsharingMessageService.send(request.getContactFoodsharingId(), subject, body);
            return SupportCommentReporterMessage.SENT;
        } catch (RuntimeException exception) {
            log.warn("Could not send support message for request {} to {}: {}", request.getId(), request.getContactFoodsharingId(), exception.getMessage());
            return SupportCommentReporterMessage.FAILED;
        }
    }

    private SupportRequest find(UUID id) {
        return supportRequestRepository.findById(id)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, ApiErrorCode.RESOURCE_NOT_FOUND));
    }

    /** Loads the lazy relations inside the transaction; the controller maps them afterwards. */
    private static SupportRequest loaded(SupportRequest request) {
        if (request.getUser() != null) {
            request.getUser().getPhoneNumber();
        }
        if (request.getBezirk() != null) {
            request.getBezirk().getName();
        }
        if (request.getAssignee() != null) {
            request.getAssignee().getName();
        }
        return request;
    }

    private void checkRate(String clientIp) {
        checkRate(requestsByIp, clientIp, MAX_REQUESTS_PER_IP);
    }

    /** At most {@code max} entries per key within {@link #RATE_WINDOW}; a null key is not limited. */
    private static void checkRate(Map<String, Deque<Instant>> entriesByKey, String key, int max) {
        if (key == null) {
            return;
        }
        Instant now = Instant.now();
        Instant windowStart = now.minus(RATE_WINDOW);
        boolean[] allowed = {true};
        entriesByKey.compute(key, (ignored, entries) -> {
            Deque<Instant> queue = entries == null ? new ArrayDeque<>() : entries;
            while (!queue.isEmpty() && queue.peekFirst().isBefore(windowStart)) {
                queue.pollFirst();
            }
            if (queue.size() >= max) {
                allowed[0] = false;
            } else {
                queue.addLast(now);
            }
            return queue;
        });
        entriesByKey.entrySet().removeIf(entry -> entry.getValue().isEmpty());
        if (!allowed[0]) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, ApiErrorCode.TOO_MANY_SUPPORT_REQUESTS);
        }
    }

    private static String trimToNull(String value, int maxLength) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        return trimmed.length() > maxLength ? trimmed.substring(0, maxLength) : trimmed;
    }
}
