package com.orithos.modules.eftpos.dto;

public record EftposDispatchClaim(
        @io.swagger.v3.oas.annotations.media.Schema(description = "Payment attempt view.")
        EftposAttemptView attempt,
        @io.swagger.v3.oas.annotations.media.Schema(description = "Whether dispatch is authorized.", example = "true")
        boolean dispatchAuthorized) {
}
