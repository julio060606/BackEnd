package com.chasquifly.service.impl;

import com.chasquifly.dto.user.UpdateUserProfileRequest;
import com.chasquifly.dto.user.UserProfileDto;
import com.chasquifly.exception.ResourceNotFoundException;
import com.chasquifly.model.User;
import com.chasquifly.repository.NotificationQueueRepository;
import com.chasquifly.repository.UserRepository;
import com.chasquifly.repository.UserTripRepository;
import com.chasquifly.service.UserProfileService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
@RequiredArgsConstructor
public class UserProfileServiceImpl implements UserProfileService {

    private final UserRepository userRepository;
    private final UserTripRepository userTripRepository;
    private final NotificationQueueRepository notificationQueueRepository;

    @Override
    @Transactional(readOnly = true)
    public UserProfileDto getMyProfile(UUID userId) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("Usuario no encontrado con ID: " + userId));
        return mapToProfileDto(user);
    }

    @Override
    @Transactional
    public UserProfileDto updateMyProfile(UUID userId, UpdateUserProfileRequest request) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("Usuario no encontrado con ID: " + userId));

        if (request.getFirstName() != null && !request.getFirstName().isBlank()) {
            user.setFirstName(request.getFirstName().trim());
        }
        if (request.getLastName() != null && !request.getLastName().isBlank()) {
            user.setLastName(request.getLastName().trim());
        }
        if (request.getPhone() != null) {
            String cleanPhone = request.getPhone().trim();
            user.setPhone(cleanPhone.isEmpty() ? null : cleanPhone);
        }

        User updated = userRepository.save(user);
        return mapToProfileDto(updated);
    }

    private UserProfileDto mapToProfileDto(User user) {
        return UserProfileDto.builder()
                .id(user.getId())
                .email(user.getEmail())
                .firstName(user.getFirstName())
                .lastName(user.getLastName())
                .phone(user.getPhone())
                .role(user.getRole())
                .createdAt(user.getCreatedAt())
                .savedTripsCount(userTripRepository.countByUserId(user.getId()))
                .activeTrackedTripsCount(userTripRepository.countByUserIdAndPersonalizedTrackingTrue(user.getId()))
                .unreadAlertsCount(notificationQueueRepository.countByUserIdAndIsReadFalse(user.getId()))
                .build();
    }
}
