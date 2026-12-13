package ch.it4user.foodsharing.web;

import ch.it4user.foodsharing.domain.entity.AdminDocument;
import ch.it4user.foodsharing.domain.entity.User;
import ch.it4user.foodsharing.openapi.api.DocumentApi;
import ch.it4user.foodsharing.openapi.model.AdminDocumentListResponse;
import ch.it4user.foodsharing.openapi.model.AdminDocumentRequest;
import ch.it4user.foodsharing.openapi.model.AdminDocumentResponse;
import ch.it4user.foodsharing.openapi.model.PublicDocumentResponse;
import ch.it4user.foodsharing.service.AdminDocumentService;
import ch.it4user.foodsharing.service.CurrentActorService;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

/** Internal documents for admins ("Dokumente" in the admin area). */
@RestController
public class AdminDocumentController implements DocumentApi {

    private final AdminDocumentService documentService;
    private final CurrentActorService currentActorService;

    public AdminDocumentController(AdminDocumentService documentService, CurrentActorService currentActorService) {
        this.documentService = documentService;
        this.currentActorService = currentActorService;
    }

    @Override
    public ResponseEntity<AdminDocumentListResponse> getAdminDocuments() {
        currentActorService.requireAdmin();
        return ResponseEntity.ok(new AdminDocumentListResponse().documents(
                documentService.list().stream().map(AdminDocumentController::toResponse).toList()));
    }

    @Override
    public ResponseEntity<AdminDocumentResponse> createAdminDocument(AdminDocumentRequest request) {
        User admin = currentActorService.requireAdmin();
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(toResponse(documentService.create(request.getTitle(), request.getContent(), admin)));
    }

    @Override
    public ResponseEntity<AdminDocumentResponse> updateAdminDocument(UUID documentId, AdminDocumentRequest request) {
        User admin = currentActorService.requireAdmin();
        return ResponseEntity.ok(toResponse(documentService.update(
                documentId, request.getTitle(), request.getContent(), request.getVersion(), admin)));
    }

    @Override
    public ResponseEntity<Void> deleteAdminDocument(UUID documentId) {
        currentActorService.requireAdmin();
        documentService.delete(documentId);
        return ResponseEntity.noContent().build();
    }

    @Override
    public ResponseEntity<AdminDocumentResponse> renewAdminDocumentShareLink(UUID documentId) {
        currentActorService.requireAdmin();
        return ResponseEntity.ok(toResponse(documentService.renewShareLink(documentId)));
    }

    @Override
    public ResponseEntity<AdminDocumentResponse> revokeAdminDocumentShareLink(UUID documentId) {
        currentActorService.requireAdmin();
        return ResponseEntity.ok(toResponse(documentService.revokeShareLink(documentId)));
    }

    @Override
    public ResponseEntity<PublicDocumentResponse> getPublicDocument(String token) {
        AdminDocument document = documentService.shared(token);
        // Only the text: no author names, ids or versions leave the admin area.
        return ResponseEntity.ok()
                .header("X-Robots-Tag", "noindex, nofollow")
                .header("Cache-Control", "no-store")
                .body(new PublicDocumentResponse()
                        .title(document.getTitle())
                        .content(document.getContent() == null ? "" : document.getContent())
                        .updatedAt(toOffsetDateTime(document.getUpdatedAt())));
    }

    private static AdminDocumentResponse toResponse(AdminDocument document) {
        return new AdminDocumentResponse()
                .id(document.getId())
                .title(document.getTitle())
                .content(document.getContent() == null ? "" : document.getContent())
                .version(document.getVersion())
                .shareToken(document.getShareToken())
                .createdAt(toOffsetDateTime(document.getCreatedAt()))
                .updatedAt(toOffsetDateTime(document.getUpdatedAt()))
                .createdByName(document.getCreatedBy() == null ? null : document.getCreatedBy().getName())
                .updatedByName(document.getUpdatedBy() == null ? null : document.getUpdatedBy().getName());
    }

    private static OffsetDateTime toOffsetDateTime(Instant instant) {
        return instant == null ? null : instant.atOffset(ZoneOffset.UTC);
    }
}
