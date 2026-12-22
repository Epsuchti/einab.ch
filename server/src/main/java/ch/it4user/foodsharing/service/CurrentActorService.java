package ch.it4user.foodsharing.service;

import ch.it4user.foodsharing.domain.entity.User;
import ch.it4user.foodsharing.domain.enumtype.UserPermission;
import ch.it4user.foodsharing.repository.UserRepository;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

import java.util.Optional;

@Service
public class CurrentActorService {

    private final UserRepository userRepository;

    public CurrentActorService(UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    public String requireEmail() {
        return requirePrincipal();
    }

    public String requireFoodsharingId() {
        return requirePrincipal();
    }

    public Optional<User> findCurrentUser() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated()
                || authentication instanceof AnonymousAuthenticationToken) {
            return Optional.empty();
        }
        return currentUser(authentication.getName()).filter(User::isActive);
    }

    private String requirePrincipal() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated()
                || authentication instanceof AnonymousAuthenticationToken) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, ApiErrorCode.AUTHENTICATION_REQUIRED);
        }
        return authentication.getName();
    }

    public User requireTeacher() {
        return currentUser(requireFoodsharingId())
                .filter(user -> hasPermission(user, UserPermission.CAN_GIVE_EIN_ABS))
                .orElseThrow(() -> new ApiException(HttpStatus.FORBIDDEN, ApiErrorCode.TEACHER_ACCOUNT_REQUIRED));
    }

    public User requireAdmin() {
        return requirePermission(UserPermission.CAN_MANAGE_USERS);
    }

    public User requireAutomationUser() {
        return currentUser(requireFoodsharingId())
                .filter(user -> hasPermission(user, UserPermission.CAN_USE_AUTOMATIONS)
                        || hasPermission(user, UserPermission.CAN_SEE_USER_PICKUP_COUNT_GROUPING)
                        || hasPermission(user, UserPermission.CAN_SEE_ALL_AUTOMATION_DECISIONS))
                .orElseThrow(() -> new ApiException(HttpStatus.FORBIDDEN, ApiErrorCode.ACCESS_DENIED));
    }

    public User requireAutomationSlotApprovalUser() {
        return requirePermission(UserPermission.CAN_USE_AUTOMATIONS);
    }

    /** Exemptions are part of the Bezirk settings, but also belong to the automations. */
    public User requireCleaningExemptionUser() {
        return currentUser(requireFoodsharingId())
                .filter(user -> hasPermission(user, UserPermission.CAN_MANAGE_USERS)
                        || hasPermission(user, UserPermission.CAN_USE_AUTOMATIONS))
                .orElseThrow(() -> new ApiException(HttpStatus.FORBIDDEN, ApiErrorCode.ACCESS_DENIED));
    }

    public User requirePermission(UserPermission permission) {
        return currentUser(requireFoodsharingId())
                .filter(user -> hasPermission(user, permission))
                .orElseThrow(() -> new ApiException(HttpStatus.FORBIDDEN, ApiErrorCode.ACCESS_DENIED));
    }

    public boolean hasPermission(UserPermission permission) {
        return currentUser(requireFoodsharingId())
                .map(user -> hasPermission(user, permission))
                .orElse(false);
    }

    private boolean hasPermission(User user, UserPermission permission) {
        return switch (permission) {
            case CAN_GIVE_EIN_ABS -> user.isCanGiveEinAbs();
            case CAN_MANAGE_USERS -> user.isCanManageUsers();
            case CAN_USE_AUTOMATIONS -> user.isCanUseAutomations();
            case CAN_SEE_USER_PICKUP_COUNT_GROUPING -> user.isCanSeeUserPickupCountGrouping();
            case CAN_SEE_ALL_AUTOMATION_DECISIONS -> user.isCanSeeAllAutomationDecisions();
            case CAN_MANAGE_SURVEYS -> user.isCanManageSurveys();
            case CAN_MANAGE_STORE_PORTALS -> user.isCanManageStorePortals();
        };
    }

    /** Loaded once per request (see {@link RequestUserCache}). */
    private Optional<User> currentUser(String foodsharingId) {
        return RequestUserCache.get(foodsharingId, () -> userRepository.findByFoodsharingIdIgnoreCase(foodsharingId));
    }

    public boolean canManageUsers() {
        return hasPermission(UserPermission.CAN_MANAGE_USERS);
    }
}
