package com.desktopautomation.orchestrator.platform.profile;

import com.desktopautomation.orchestrator.platform.web.ResourceNotFoundException;
import org.springframework.stereotype.Service;

/** Resolves and validates the local tenant profile from an optional {@code X-Profile-Id} header. */
@Service
public class ProfileResolver {

    public static final String PROFILE_ID_HEADER = "X-Profile-Id";

    private final ProfileRepository profileRepository;

    public ProfileResolver(ProfileRepository profileRepository) {
        this.profileRepository = profileRepository;
    }

    public String resolveProfileId(String headerValue) {
        String candidate =
                headerValue == null || headerValue.isBlank()
                        ? ProfileRepository.DEFAULT_PROFILE_ID
                        : headerValue.trim();

        if (profileRepository.findById(candidate).isEmpty()) {
            throw new ResourceNotFoundException("Profile '" + candidate + "' was not found.");
        }
        return candidate;
    }
}
