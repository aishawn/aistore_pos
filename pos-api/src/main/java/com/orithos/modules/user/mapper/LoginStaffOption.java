package com.orithos.modules.user.mapper;

public record LoginStaffOption(
        Long id,
        String name,
        @io.swagger.v3.oas.annotations.media.Schema(description = "Login username.")
        String username) {}
