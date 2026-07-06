package com.miraluh.authservice.user.dto;

import com.miraluh.authservice.user.User;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record UserResponse(
        UUID id,
        String email,
        String name,
        List<String> roles,
        boolean emailVerified,
        String provider,
        Instant createdAt
) {
    public static UserResponse from(User user) {
        return new UserResponse(
                user.getId(),
                user.getEmail(),
                user.getName(),
                user.roleList(),
                user.isEmailVerified(),
                user.getProvider(),
                user.getCreatedAt()
        );
    }
}
