package com.test.backend.shared.application;

import com.test.backend.automation.domain.model.aggregates.UserProfile;
import com.test.backend.automation.infrastructure.persistence.jpa.repositories.UserProfileRepository;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

import java.util.Optional;

@Service
public class CurrentWorkspaceService {

    private final UserProfileRepository userProfileRepository;

    public CurrentWorkspaceService(UserProfileRepository userProfileRepository) {
        this.userProfileRepository = userProfileRepository;
    }

    public Optional<String> getCurrentUserEmail() {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated() || "anonymousUser".equals(authentication.getName())) {
            return Optional.empty();
        }
        return Optional.of(authentication.getName());
    }

    public Optional<Long> getCurrentWorkspaceId() {
        return getCurrentUserEmail()
                .flatMap(userProfileRepository::findByEmail)
                .map(UserProfile::getWorkspaceId);
    }

    public Optional<UserProfile> getCurrentUserProfile() {
        return getCurrentUserEmail()
                .flatMap(userProfileRepository::findByEmail);
    }

    public boolean isCurrentUserAdmin() {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.isAuthenticated() && auth.getAuthorities() != null && !auth.getAuthorities().isEmpty()) {
            return auth.getAuthorities().stream()
                    .anyMatch(a -> "ROLE_ADMIN".equalsIgnoreCase(a.getAuthority()));
        }
        return getCurrentUserProfile()
                .map(profile -> profile.getRole() != null && "Administrator".equalsIgnoreCase(profile.getRole().getName()))
                .orElse(false);
    }
}
