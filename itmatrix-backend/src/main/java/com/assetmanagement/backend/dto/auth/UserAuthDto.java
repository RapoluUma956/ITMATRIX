package com.assetmanagement.backend.dto.auth;

import java.util.List;
import java.util.Map;

public record UserAuthDto(
        Long id,
        String employeeCode,
        String firstName,
        String lastName,
        String email,
        String designation,
        String status,
        List<String> roles,
        Map<String, Object> permissions,
        Map<String, String> dataScopes,
        String profileImage
) {
    public UserAuthDto(
            Long id,
            String employeeCode,
            String firstName,
            String lastName,
            String email,
            String designation,
            String status,
            List<String> roles,
            Map<String, Object> permissions
    ) {
        this(id, employeeCode, firstName, lastName, email, designation, status, roles, permissions, Map.of(), null);
    }

    public UserAuthDto(
            Long id,
            String employeeCode,
            String firstName,
            String lastName,
            String email,
            String designation,
            String status,
            List<String> roles,
            Map<String, Object> permissions,
            Map<String, String> dataScopes
    ) {
        this(id, employeeCode, firstName, lastName, email, designation, status, roles, permissions, dataScopes, null);
    }
}
