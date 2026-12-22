package ch.it4user.foodsharing.domain.entity;

import ch.it4user.foodsharing.domain.enumtype.LanguageCode;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * The Bezirk's own cheat sheet ("Spickzettel") for EinAb-Geber:innen, shown on the help page instead of the app's
 * standard sheet: a Markdown text per language and/or a PDF ({@link BezirkCheatSheetPdf}).
 */
@Entity
@Table(name = "bezirk_cheat_sheets")
@Getter
@Setter
@NoArgsConstructor
public class BezirkCheatSheet extends BaseEntity {

    public static final int MAX_MARKDOWN_LENGTH = 1_000_000;

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "bezirk_id", nullable = false, unique = true)
    private Bezirk bezirk;

    /** German; also the fallback for a language without its own text. */
    @Column(length = MAX_MARKDOWN_LENGTH)
    private String markdown;

    @Column(name = "markdown_en", length = MAX_MARKDOWN_LENGTH)
    private String markdownEn;

    @Column(name = "markdown_gws", length = MAX_MARKDOWN_LENGTH)
    private String markdownGws;

    /** Null when there is no PDF. */
    @Column(name = "pdf_file_name", length = 200)
    private String pdfFileName;

    @Column(name = "pdf_size_bytes")
    private Integer pdfSizeBytes;

    /** The text in the given language; German, then any filled language, when that one is empty. "" when there is none. */
    public String markdown(LanguageCode language) {
        String own = switch (language == null ? LanguageCode.DE : language) {
            case EN -> markdownEn;
            case GWS -> markdownGws;
            case DE -> markdown;
        };
        for (String candidate : new String[] {own, markdown, markdownGws, markdownEn}) {
            if (candidate != null && !candidate.isBlank()) {
                return candidate;
            }
        }
        return "";
    }
}
