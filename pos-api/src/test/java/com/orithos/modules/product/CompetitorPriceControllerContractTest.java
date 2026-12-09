package com.orithos.modules.product;

import jakarta.validation.constraints.Pattern;
import org.junit.jupiter.api.Test;

import java.lang.reflect.RecordComponent;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertTrue;

class CompetitorPriceControllerContractTest {
    @Test
    void sourcePermissionAcceptsAutomationAllowed() {
        RecordComponent accessMode = Arrays.stream(CompetitorPriceController.SourcePermissionRequest.class.getRecordComponents())
                .filter(component -> component.getName().equals("accessMode"))
                .findFirst()
                .orElseThrow();
        Pattern pattern = accessMode.getAccessor().getAnnotation(Pattern.class);
        assertTrue(pattern != null && pattern.regexp().contains("AUTOMATION_ALLOWED"),
                "AUTOMATION_ALLOWED must pass bean validation before the service can approve a source");
    }
}
