package ch.it4user.foodsharing.domain.enumtype;

/** Whether and how newcomers of a Bezirk do the mandatory Fairteiler visit. */
public enum FairteilerVisitMode {
    /** Not required. */
    NONE,
    /** During an EinAb that is marked "mit Fairteiler". */
    DURING_EINAB,
    /** As an EinAb of its own in the Bezirk's visit category. */
    OWN_CATEGORY,
    /** Either during an EinAb or as an EinAb in the visit category. */
    EITHER;

    /** A category of the Bezirk counts as the visit. */
    public boolean usesCategory() {
        return this == OWN_CATEGORY || this == EITHER;
    }

    /** EinAbs can be marked "mit Fairteiler". */
    public boolean duringEinAb() {
        return this == DURING_EINAB || this == EITHER;
    }
}
