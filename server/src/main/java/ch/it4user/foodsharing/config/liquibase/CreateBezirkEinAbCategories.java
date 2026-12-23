package ch.it4user.foodsharing.config.liquibase;

import ch.it4user.foodsharing.domain.entity.StandardEinAbCategory;
import ch.it4user.foodsharing.domain.enumtype.FairteilerVisitMode;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import liquibase.change.custom.CustomTaskChange;
import liquibase.database.Database;
import liquibase.database.jvm.JdbcConnection;
import liquibase.exception.CustomChangeException;
import liquibase.exception.ValidationErrors;
import liquibase.resource.ResourceAccessor;

/**
 * Gives every Bezirk its own copy of the categories that used to be fixed in the code, with rules as close as possible
 * to its old settings: all active categories in one group that needs the old maximum of EinAbs. Where a Fairteiler
 * visit was required, the Fairteiler cleaning becomes the visit category. Categories the Bezirk had switched off are
 * created as deleted ones, so the EinAbs in them stay valid and an admin can bring them back. Categories without booking
 * checks become voluntary ones, which count for nothing.
 *
 * <p>A cleaning used to be one of the EinAbs of the old maximum and now comes on top of the group. So that nobody loses
 * progress, the cleanings that exist already move to a deleted category of their own in the group
 * ({@link #EARLIER_CLEANING}).
 */
public class CreateBezirkEinAbCategories implements CustomTaskChange {

    /** {@code standard_code} of the category for the cleanings from before; see changelog 081. */
    static final String EARLIER_CLEANING = "FAIRTEILER_CLEANING_EARLIER";

    private record BezirkRow(UUID id, boolean uniqueTeacher, boolean uniqueCategory, int maximum, boolean visitRequired) {
    }

    private int created;

    @Override
    public void execute(Database database) throws CustomChangeException {
        Connection connection = ((JdbcConnection) database.getConnection()).getUnderlyingConnection();
        try {
            for (BezirkRow bezirk : loadBezirke(connection)) {
                createCategories(connection, bezirk);
            }
        } catch (Exception e) {
            throw new CustomChangeException("Creating the EinAb categories of the Bezirke failed", e);
        }
    }

    private List<BezirkRow> loadBezirke(Connection connection) throws SQLException {
        List<BezirkRow> bezirke = new ArrayList<>();
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT id, prevent_duplicate_teacher_bookings, prevent_duplicate_category_bookings, "
                        + "max_active_bookings_per_user, require_fairteiler_visit_by_third_einab FROM bezirke");
             ResultSet rows = statement.executeQuery()) {
            while (rows.next()) {
                bezirke.add(new BezirkRow(UUID.fromString(rows.getString(1)), rows.getBoolean(2), rows.getBoolean(3),
                        rows.getInt(4), rows.getBoolean(5)));
            }
        }
        return bezirke;
    }

    private void createCategories(Connection connection, BezirkRow bezirk) throws SQLException {
        Set<StandardEinAbCategory> disabled = loadCategories(connection, "bezirk_disabled_categories", bezirk.id());
        Set<StandardEinAbCategory> withoutChecks = loadCategories(connection, "bezirk_ignored_categories", bezirk.id());

        FairteilerVisitMode mode = !bezirk.visitRequired() ? FairteilerVisitMode.NONE
                : disabled.contains(StandardEinAbCategory.FAIRTEILER_CLEANING)
                || withoutChecks.contains(StandardEinAbCategory.FAIRTEILER_CLEANING) ? FairteilerVisitMode.DURING_EINAB
                : FairteilerVisitMode.EITHER;
        Set<StandardEinAbCategory> grouped = EnumSet.complementOf(copyOf(disabled));
        grouped.removeAll(withoutChecks);
        if (mode == FairteilerVisitMode.EITHER) {
            grouped.remove(StandardEinAbCategory.FAIRTEILER_CLEANING);
        }
        int required = Math.max(1, !bezirk.uniqueCategory() ? bezirk.maximum() : Math.min(bezirk.maximum(), grouped.size()));

        Timestamp now = Timestamp.from(Instant.now());
        UUID groupId = null;
        if (!grouped.isEmpty()) {
            groupId = UUID.randomUUID();
            try (PreparedStatement insert = connection.prepareStatement(
                    "INSERT INTO einab_category_groups (id, version, created_at, updated_at, bezirk_id, name, name_en, "
                            + "name_gws, required_count, sort_order) VALUES (?, 0, ?, ?, ?, ?, ?, ?, ?, 0)")) {
                insert.setObject(1, groupId);
                insert.setTimestamp(2, now);
                insert.setTimestamp(3, now);
                insert.setObject(4, bezirk.id());
                insert.setString(5, StandardEinAbCategory.GROUP_DE);
                insert.setString(6, StandardEinAbCategory.GROUP_EN);
                insert.setString(7, StandardEinAbCategory.GROUP_GWS);
                insert.setInt(8, required);
                insert.executeUpdate();
            }
        }
        try (PreparedStatement insert = connection.prepareStatement(
                "INSERT INTO einab_categories (id, version, created_at, updated_at, bezirk_id, name, name_en, name_gws, "
                        + "group_id, same_teacher_allowed, repeatable, online, fairteiler_visit, sort_order, deleted_at, "
                        + "standard_code, voluntary) VALUES (?, 0, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)")) {
            for (StandardEinAbCategory category : StandardEinAbCategory.values()) {
                boolean visit = mode == FairteilerVisitMode.EITHER && category == StandardEinAbCategory.FAIRTEILER_CLEANING;
                insert.setObject(1, UUID.randomUUID());
                insert.setTimestamp(2, now);
                insert.setTimestamp(3, now);
                insert.setObject(4, bezirk.id());
                insert.setString(5, category.de());
                insert.setString(6, category.en());
                insert.setString(7, category.gws());
                boolean voluntary = withoutChecks.contains(category);
                insert.setObject(8, visit || voluntary ? null : groupId, java.sql.Types.OTHER);
                insert.setBoolean(9, !bezirk.uniqueTeacher());
                insert.setBoolean(10, !visit && !voluntary && !bezirk.uniqueCategory());
                insert.setBoolean(11, category.online());
                insert.setBoolean(12, visit);
                insert.setInt(13, category.ordinal());
                insert.setTimestamp(14, disabled.contains(category) ? now : null);
                insert.setString(15, category.name());
                insert.setBoolean(16, voluntary);
                insert.executeUpdate();
                created++;
                if (visit && groupId != null && hasCleanings(connection, bezirk.id())) {
                    insert.setObject(1, UUID.randomUUID());
                    insert.setString(5, category.de() + " (bisher)");
                    insert.setString(6, category.en() + " (earlier)");
                    insert.setString(7, category.gws() + " (bisher)");
                    insert.setObject(8, groupId, java.sql.Types.OTHER);
                    insert.setBoolean(10, !bezirk.uniqueCategory());
                    insert.setBoolean(12, false);
                    insert.setTimestamp(14, now);
                    insert.setString(15, EARLIER_CLEANING);
                    insert.executeUpdate();
                    created++;
                }
            }
        }
        try (PreparedStatement update = connection.prepareStatement(
                "UPDATE bezirke SET fairteiler_visit_mode = ? WHERE id = ?")) {
            update.setString(1, mode.name());
            update.setObject(2, bezirk.id());
            update.executeUpdate();
        }
    }

    private static boolean hasCleanings(Connection connection, UUID bezirkId) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT COUNT(*) FROM einabs WHERE bezirk_id = ? AND category = 'FAIRTEILER_CLEANING'")) {
            statement.setObject(1, bezirkId);
            try (ResultSet rows = statement.executeQuery()) {
                return rows.next() && rows.getInt(1) > 0;
            }
        }
    }

    private static EnumSet<StandardEinAbCategory> copyOf(Set<StandardEinAbCategory> categories) {
        EnumSet<StandardEinAbCategory> copy = EnumSet.noneOf(StandardEinAbCategory.class);
        copy.addAll(categories);
        return copy;
    }

    private Set<StandardEinAbCategory> loadCategories(Connection connection, String table, UUID bezirkId)
            throws SQLException {
        Set<StandardEinAbCategory> categories = EnumSet.noneOf(StandardEinAbCategory.class);
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT category FROM " + table + " WHERE bezirk_id = ?")) {
            statement.setObject(1, bezirkId);
            try (ResultSet rows = statement.executeQuery()) {
                while (rows.next()) {
                    categories.add(StandardEinAbCategory.valueOf(rows.getString(1)));
                }
            }
        }
        return categories;
    }

    @Override
    public String getConfirmationMessage() {
        return "Created " + created + " EinAb categories";
    }

    @Override
    public void setUp() {
    }

    @Override
    public void setFileOpener(ResourceAccessor resourceAccessor) {
    }

    @Override
    public ValidationErrors validate(Database database) {
        return new ValidationErrors();
    }
}
