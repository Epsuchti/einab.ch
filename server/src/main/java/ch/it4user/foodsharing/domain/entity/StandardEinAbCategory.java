package ch.it4user.foodsharing.domain.entity;

/** The categories a new Bezirk starts with (and every Bezirk had before each got its own). */
public enum StandardEinAbCategory {
    SUPERMARKET("Supermarkt", "Supermarket", "Supermärt"),
    TAKEOUT("Takeout", "Takeout", "Takeout"),
    MARKET("Markt", "Market", "Määrt"),
    BAKERY("Bäckerei", "Bakery", "Bäckerei"),
    RESTAURANT("Restaurant", "Restaurant", "Restaurant"),
    FAIRTEILER_CLEANING("Fairteiler-Reinigung", "Fairteiler cleaning", "Fairteiler-Putz"),
    MESSE("Messe", "Fair / event", "Messe"),
    GROSSABHOLUNG("Grossabholung", "Large pickup", "Grossabholig"),
    ONLINE("Online", "Online", "Online");

    /** Name of the group all of them start in. */
    public static final String GROUP_DE = "Alle Kategorien";
    public static final String GROUP_EN = "All categories";
    public static final String GROUP_GWS = "Alli Kategorie";

    private final String de;
    private final String en;
    private final String gws;

    StandardEinAbCategory(String de, String en, String gws) {
        this.de = de;
        this.en = en;
        this.gws = gws;
    }

    public String de() {
        return de;
    }

    public String en() {
        return en;
    }

    public String gws() {
        return gws;
    }

    public boolean online() {
        return this == ONLINE;
    }
}
