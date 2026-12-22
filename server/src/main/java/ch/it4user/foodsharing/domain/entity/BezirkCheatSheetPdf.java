package ch.it4user.foodsharing.domain.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** The bytes of a Bezirk's cheat sheet PDF; name and size are on {@link BezirkCheatSheet}. */
@Entity
@Table(name = "bezirk_cheat_sheet_pdfs")
@Getter
@Setter
@NoArgsConstructor
public class BezirkCheatSheetPdf extends BaseEntity {

    public static final int MAX_BYTES = 10 * 1024 * 1024;

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "bezirk_id", nullable = false, unique = true)
    private Bezirk bezirk;

    @JdbcTypeCode(SqlTypes.VARBINARY)
    @Column(nullable = false, length = MAX_BYTES)
    private byte[] data;
}
