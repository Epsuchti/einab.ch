package ch.it4user.foodsharing.service;

import ch.it4user.foodsharing.domain.entity.EinAb;
import ch.it4user.foodsharing.domain.entity.EinAbCategory;
import ch.it4user.foodsharing.domain.entity.EinAbCategoryGroup;
import ch.it4user.foodsharing.openapi.model.EinAbCategoryGroupName;
import java.util.Collection;
import java.util.List;

/** Categories as the app gets them. */
public final class CategoryApiMapper {

    private CategoryApiMapper() {
    }

    public static ch.it4user.foodsharing.openapi.model.EinAbCategory toCategory(EinAbCategory category) {
        return new ch.it4user.foodsharing.openapi.model.EinAbCategory()
                .id(category.getId())
                .name(category.getName())
                .nameEn(category.getNameEn())
                .nameGws(category.getNameGws())
                .online(category.isOnline())
                .fairteilerVisit(category.isFairteilerVisit());
    }

    /** The category of an EinAb; {@code online} is how this EinAb takes place, also when the category changed since. */
    public static ch.it4user.foodsharing.openapi.model.EinAbCategory toCategory(EinAb einAb) {
        return toCategory(einAb.getCategory()).online(einAb.isOnline());
    }

    public static List<ch.it4user.foodsharing.openapi.model.EinAbCategory> toCategories(
            Collection<EinAbCategory> categories) {
        return categories.stream().map(CategoryApiMapper::toCategory).toList();
    }

    public static EinAbCategoryGroupName toGroupName(EinAbCategoryGroup group) {
        return new EinAbCategoryGroupName()
                .id(group.getId())
                .name(group.getName())
                .nameEn(group.getNameEn())
                .nameGws(group.getNameGws());
    }
}
