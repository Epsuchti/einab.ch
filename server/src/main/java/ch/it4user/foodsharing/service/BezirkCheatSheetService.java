package ch.it4user.foodsharing.service;

import ch.it4user.foodsharing.domain.entity.Bezirk;
import ch.it4user.foodsharing.domain.entity.BezirkCheatSheet;
import ch.it4user.foodsharing.domain.entity.BezirkCheatSheetPdf;
import ch.it4user.foodsharing.repository.BezirkCheatSheetPdfRepository;
import ch.it4user.foodsharing.repository.BezirkCheatSheetRepository;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** The Bezirk's own cheat sheet for EinAb-Geber:innen: Markdown texts and an optional PDF. */
@Service
public class BezirkCheatSheetService {

    private static final byte[] PDF_HEADER = "%PDF-".getBytes(StandardCharsets.US_ASCII);
    private static final int MAX_FILE_NAME_LENGTH = 200;
    private static final String DEFAULT_FILE_NAME = "Spickzettel.pdf";

    private final BezirkCheatSheetRepository cheatSheetRepository;
    private final BezirkCheatSheetPdfRepository pdfRepository;
    private final BezirkService bezirkService;

    public BezirkCheatSheetService(BezirkCheatSheetRepository cheatSheetRepository,
                                   BezirkCheatSheetPdfRepository pdfRepository,
                                   BezirkService bezirkService) {
        this.cheatSheetRepository = cheatSheetRepository;
        this.pdfRepository = pdfRepository;
        this.bezirkService = bezirkService;
    }

    /** An empty sheet when the Bezirk has none. */
    @Transactional(readOnly = true)
    public BezirkCheatSheet get(String bezirkSlug) {
        return cheatSheetRepository.findByBezirk(bezirkService.requireActive(bezirkSlug)).orElseGet(BezirkCheatSheet::new);
    }

    @Transactional(readOnly = true)
    public byte[] pdf(String bezirkSlug) {
        return pdfRepository.findByBezirk(bezirkService.requireActive(bezirkSlug))
                .map(BezirkCheatSheetPdf::getData)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, ApiErrorCode.RESOURCE_NOT_FOUND));
    }

    /** A null or blank text clears that language. */
    @Transactional
    public BezirkCheatSheet updateTexts(String bezirkSlug, String markdown, String markdownEn, String markdownGws) {
        if (Stream.of(markdown, markdownEn, markdownGws)
                .anyMatch(text -> text != null && text.length() > BezirkCheatSheet.MAX_MARKDOWN_LENGTH)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, ApiErrorCode.VALIDATION_FAILED,
                    List.of("The cheat sheet is too long."));
        }
        BezirkCheatSheet sheet = getOrCreate(bezirkService.requireActive(bezirkSlug));
        sheet.setMarkdown(blankToNull(markdown));
        sheet.setMarkdownEn(blankToNull(markdownEn));
        sheet.setMarkdownGws(blankToNull(markdownGws));
        return cheatSheetRepository.saveAndFlush(sheet);
    }

    /** Replaces the current PDF, if there is one. */
    @Transactional
    public BezirkCheatSheet uploadPdf(String bezirkSlug, String fileName, byte[] data) {
        if (data == null || data.length < PDF_HEADER.length || data.length > BezirkCheatSheetPdf.MAX_BYTES
                || !Arrays.equals(data, 0, PDF_HEADER.length, PDF_HEADER, 0, PDF_HEADER.length)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, ApiErrorCode.CHEAT_SHEET_PDF_INVALID, List.of("data"));
        }
        Bezirk bezirk = bezirkService.requireActive(bezirkSlug);
        BezirkCheatSheetPdf pdf = pdfRepository.findByBezirk(bezirk).orElseGet(BezirkCheatSheetPdf::new);
        pdf.setBezirk(bezirk);
        pdf.setData(data);
        pdfRepository.save(pdf);
        BezirkCheatSheet sheet = getOrCreate(bezirk);
        sheet.setPdfFileName(cleanFileName(fileName));
        sheet.setPdfSizeBytes(data.length);
        return cheatSheetRepository.saveAndFlush(sheet);
    }

    @Transactional
    public BezirkCheatSheet deletePdf(String bezirkSlug) {
        Bezirk bezirk = bezirkService.requireActive(bezirkSlug);
        pdfRepository.findByBezirk(bezirk).ifPresent(pdfRepository::delete);
        BezirkCheatSheet sheet = getOrCreate(bezirk);
        sheet.setPdfFileName(null);
        sheet.setPdfSizeBytes(null);
        return cheatSheetRepository.saveAndFlush(sheet);
    }

    private BezirkCheatSheet getOrCreate(Bezirk bezirk) {
        return cheatSheetRepository.findByBezirk(bezirk).orElseGet(() -> {
            BezirkCheatSheet sheet = new BezirkCheatSheet();
            sheet.setBezirk(bezirk);
            return sheet;
        });
    }

    private static String blankToNull(String text) {
        return text == null || text.isBlank() ? null : text;
    }

    /** Without path parts and control characters, and always ending in .pdf. */
    private static String cleanFileName(String fileName) {
        String name = fileName == null ? "" : fileName.replaceAll("[\\p{Cntrl}/\\\\:*?\"<>|]", " ").trim();
        if (name.toLowerCase(java.util.Locale.ROOT).endsWith(".pdf")) {
            name = name.substring(0, name.length() - 4).trim();
        }
        if (name.isEmpty()) {
            return DEFAULT_FILE_NAME;
        }
        return name.substring(0, Math.min(name.length(), MAX_FILE_NAME_LENGTH - 4)) + ".pdf";
    }
}
