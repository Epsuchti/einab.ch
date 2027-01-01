/**
 * Whether the server already runs a newer release than this open page. Set by AppUpdateService; kept in its own file so
 * plain functions such as resolveApiError can read it.
 */
export const releaseState = { updateReady: false };
