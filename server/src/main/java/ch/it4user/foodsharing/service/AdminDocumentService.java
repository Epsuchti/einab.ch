package ch.it4user.foodsharing.service;

import ch.it4user.foodsharing.domain.entity.AdminDocument;
import ch.it4user.foodsharing.domain.entity.User;
import ch.it4user.foodsharing.repository.AdminDocumentRepository;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Internal documents that all admins read and edit. */
@Service
public class AdminDocumentService {

    private static final SecureRandom RANDOM = new SecureRandom();

    private final AdminDocumentRepository repository;

    public AdminDocumentService(AdminDocumentRepository repository) {
        this.repository = repository;
    }

    @Transactional(readOnly = true)
    public List<AdminDocument> list() {
        return repository.findAllSorted();
    }

    @Transactional
    public AdminDocument create(String title, String content, User admin) {
        AdminDocument document = new AdminDocument();
        apply(document, title, content);
        document.setCreatedBy(admin);
        document.setUpdatedBy(admin);
        return repository.saveAndFlush(document);
    }

    /**
     * Saves a change. {@code version} is the version the admin started from: when someone else saved in between, the
     * change is refused instead of silently overwriting theirs.
     */
    @Transactional
    public AdminDocument update(UUID id, String title, String content, Long version, User admin) {
        AdminDocument document = require(id);
        if (version != null && version != document.getVersion()) {
            throw new ApiException(HttpStatus.CONFLICT, ApiErrorCode.ADMIN_DOCUMENT_CHANGED);
        }
        apply(document, title, content);
        document.setUpdatedBy(admin);
        return withNames(repository.saveAndFlush(document));
    }

    /** Creates the public link, or replaces it with a new one so the old link stops working. */
    @Transactional
    public AdminDocument renewShareLink(UUID id) {
        AdminDocument document = require(id);
        document.setShareToken(newToken());
        return withNames(repository.saveAndFlush(document));
    }

    /** Switches the public link off. */
    @Transactional
    public AdminDocument revokeShareLink(UUID id) {
        AdminDocument document = require(id);
        document.setShareToken(null);
        return withNames(repository.saveAndFlush(document));
    }

    /** The document behind a public link; anyone with the link may read it. */
    @Transactional(readOnly = true)
    public AdminDocument shared(String token) {
        return (token == null || token.isBlank() ? java.util.Optional.<AdminDocument>empty() : repository.findByShareToken(token))
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, ApiErrorCode.ADMIN_DOCUMENT_NOT_FOUND));
    }

    @Transactional
    public void delete(UUID id) {
        repository.delete(require(id));
    }

    /** The controller maps outside the transaction, so the author names are loaded here. */
    private static AdminDocument withNames(AdminDocument document) {
        if (document.getCreatedBy() != null) {
            document.getCreatedBy().getName();
        }
        if (document.getUpdatedBy() != null) {
            document.getUpdatedBy().getName();
        }
        return document;
    }

    /** 256 random bits, URL-safe: the link is the only thing that protects a shared document. */
    private static String newToken() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private AdminDocument require(UUID id) {
        return repository.findById(id)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, ApiErrorCode.ADMIN_DOCUMENT_NOT_FOUND));
    }

    private static void apply(AdminDocument document, String title, String content) {
        String trimmedTitle = title == null ? "" : title.trim();
        if (trimmedTitle.isEmpty() || trimmedTitle.length() > AdminDocument.MAX_TITLE_LENGTH) {
            throw new ApiException(HttpStatus.BAD_REQUEST, ApiErrorCode.VALIDATION_FAILED, List.of("title"));
        }
        if (content != null && content.length() > AdminDocument.MAX_CONTENT_LENGTH) {
            throw new ApiException(HttpStatus.BAD_REQUEST, ApiErrorCode.VALIDATION_FAILED, List.of("content"));
        }
        document.setTitle(trimmedTitle);
        document.setContent(content == null || content.isBlank() ? null : content);
    }
}
