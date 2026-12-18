package com.orithos.modules.payment;

import java.util.List;

public record RetailPaymentMethodResponse(
        @io.swagger.v3.oas.annotations.media.Schema(description = "Whether native POS is enabled.", example = "true")
        boolean nativePosEnabled,
        @io.swagger.v3.oas.annotations.media.Schema(description = "Register payment method assignments.")
        List<RegisterPaymentMethodView> assignments) {}
