package ch.it4user.foodsharing.domain.entity;

import ch.it4user.foodsharing.domain.enumtype.SupportAssigneeChange;
import ch.it4user.foodsharing.domain.enumtype.SupportCommentReporterMessage;
import ch.it4user.foodsharing.domain.enumtype.SupportRequestStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * An admin's comment on a support request, optionally also sent to the person who wrote it, or a reply the reporter
 * wrote on the reply page ({@link #fromReporter}).
 */
@Entity
@Table(name = "support_request_comments")
@Getter
@Setter
@NoArgsConstructor
public class SupportRequestComment extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "support_request_id", nullable = false)
    private SupportRequest supportRequest;

    /** Null once the admin's account is deleted; the name below stays. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "author_user_id")
    private User author;

    @Column(name = "author_name", length = 255)
    private String authorName;

    @Column(nullable = false, length = 4000)
    private String message;

    /** Set when this entry records a status change (then {@code message} is empty) instead of an admin's comment. */
    @Enumerated(EnumType.STRING)
    @Column(name = "status_change", length = 20)
    private SupportRequestStatus statusChange;

    /** Set when this entry hands the request over or removes its assignee. */
    @Enumerated(EnumType.STRING)
    @Column(name = "assignee_change", length = 20)
    private SupportAssigneeChange assigneeChange;

    /** The assignee after this entry (status and assignee entries), kept as text so it survives renames and deletions. */
    @Column(name = "assignee_name", length = 255)
    private String assigneeName;

    @Enumerated(EnumType.STRING)
    @Column(name = "reporter_message", nullable = false, length = 20)
    private SupportCommentReporterMessage reporterMessage = SupportCommentReporterMessage.NOT_SENT;

    /** Written by the reporter on the reply page; {@code author} is then null and {@code authorName} the reporter's name. */
    @Column(name = "from_reporter", nullable = false)
    private boolean fromReporter = false;
}
