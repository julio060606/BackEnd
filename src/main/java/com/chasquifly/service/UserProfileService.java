package com.chasquifly.service;

import com.chasquifly.dto.user.UpdateUserProfileRequest;
import com.chasquifly.dto.user.UserProfileDto;

import java.util.UUID;

public interface UserProfileService {

    UserProfileDto getMyProfile(UUID userId);

    UserProfileDto updateMyProfile(UUID userId, UpdateUserProfileRequest request);
}
