package ch.it4user.foodsharing.web;

import ch.it4user.foodsharing.domain.entity.BezirkCheatSheet;
import ch.it4user.foodsharing.domain.enumtype.LanguageCode;
import ch.it4user.foodsharing.openapi.api.CheatSheetApi;
import ch.it4user.foodsharing.openapi.model.AdminCheatSheetResponse;
import ch.it4user.foodsharing.openapi.model.CheatSheetPdfInfo;
import ch.it4user.foodsharing.openapi.model.CheatSheetPdfUploadRequest;
import ch.it4user.foodsharing.openapi.model.CheatSheetResponse;
import ch.it4user.foodsharing.openapi.model.UpdateCheatSheetRequest;
import ch.it4user.foodsharing.service.BezirkCheatSheetService;
import ch.it4user.foodsharing.service.CurrentActorService;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

/** The Bezirk's own cheat sheet: read by EinAb-Geber:innen on the help page, edited by admins in the Bezirk settings. */
@RestController
public class CheatSheetController implements CheatSheetApi {

    private final BezirkCheatSheetService cheatSheetService;
    private final CurrentActorService currentActorService;

    public CheatSheetController(BezirkCheatSheetService cheatSheetService, CurrentActorService currentActorService) {
        this.cheatSheetService = cheatSheetService;
        this.currentActorService = currentActorService;
    }

    @Override
    public ResponseEntity<CheatSheetResponse> getCheatSheet(String bezirkSlug, String language) {
        currentActorService.requireTeacher();
        BezirkCheatSheet sheet = cheatSheetService.get(bezirkSlug);
        return ResponseEntity.ok(new CheatSheetResponse()
                .markdown(sheet.markdown(LanguageCode.fromCode(language)))
                .pdf(toPdfInfo(sheet)));
    }

    @Override
    public ResponseEntity<Resource> getCheatSheetPdf(String bezirkSlug) {
        // Admins check the uploaded file from the settings, also when they give no EinAbs themselves.
        if (!currentActorService.canManageUsers()) {
            currentActorService.requireTeacher();
        }
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_PDF)
                .cacheControl(CacheControl.noStore())
                .body(new ByteArrayResource(cheatSheetService.pdf(bezirkSlug)));
    }

    @Override
    public ResponseEntity<AdminCheatSheetResponse> getAdminCheatSheet(String bezirkSlug) {
        currentActorService.requireAdmin();
        return ResponseEntity.ok(toAdmin(cheatSheetService.get(bezirkSlug)));
    }

    @Override
    public ResponseEntity<AdminCheatSheetResponse> updateAdminCheatSheet(String bezirkSlug, UpdateCheatSheetRequest request) {
        currentActorService.requireAdmin();
        return ResponseEntity.ok(toAdmin(cheatSheetService.updateTexts(
                bezirkSlug, request.getMarkdown(), request.getMarkdownEn(), request.getMarkdownGws())));
    }

    @Override
    public ResponseEntity<AdminCheatSheetResponse> uploadAdminCheatSheetPdf(String bezirkSlug, CheatSheetPdfUploadRequest request) {
        currentActorService.requireAdmin();
        return ResponseEntity.ok(toAdmin(cheatSheetService.uploadPdf(bezirkSlug, request.getFileName(), request.getData())));
    }

    @Override
    public ResponseEntity<AdminCheatSheetResponse> deleteAdminCheatSheetPdf(String bezirkSlug) {
        currentActorService.requireAdmin();
        return ResponseEntity.ok(toAdmin(cheatSheetService.deletePdf(bezirkSlug)));
    }

    private static AdminCheatSheetResponse toAdmin(BezirkCheatSheet sheet) {
        return new AdminCheatSheetResponse()
                .markdown(orEmpty(sheet.getMarkdown()))
                .markdownEn(orEmpty(sheet.getMarkdownEn()))
                .markdownGws(orEmpty(sheet.getMarkdownGws()))
                .pdf(toPdfInfo(sheet));
    }

    private static CheatSheetPdfInfo toPdfInfo(BezirkCheatSheet sheet) {
        return sheet.getPdfFileName() == null ? null
                : new CheatSheetPdfInfo().fileName(sheet.getPdfFileName()).sizeBytes(sheet.getPdfSizeBytes());
    }

    private static String orEmpty(String text) {
        return text == null ? "" : text;
    }
}
