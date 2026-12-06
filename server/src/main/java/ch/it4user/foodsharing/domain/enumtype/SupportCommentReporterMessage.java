package ch.it4user.foodsharing.domain.enumtype;

/** Whether an admin comment on a support request was also sent to the person who wrote the request. */
public enum SupportCommentReporterMessage {
    /** Kept for the admins only. */
    NOT_SENT,
    SENT,
    /** Sending on Foodsharing failed; the comment is kept for the admins. */
    FAILED
}
