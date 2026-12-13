package com.akhil.skipq.dto;

import com.akhil.skipq.entity.Role;
import com.akhil.skipq.entity.User;

public record UserResponse(
        Long id,
        String name,
        String email,
        Role role
) {
    public static UserResponse from(User user) {
        return new UserResponse(
                user.getId(),
                user.getName(),
                user.getEmail(),
                user.getRole()
        );
    }
}
