package com.orithos.config;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.type.filter.AnnotationTypeFilter;
import org.springframework.web.bind.annotation.RestController;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;

class ApiDocumentationTest {

    @Test
    void everyRestControllerIsAssignedToACuratedDocumentationTag() throws Exception {
        ClassPathScanningCandidateComponentProvider scanner =
                new ClassPathScanningCandidateComponentProvider(false);
        scanner.addIncludeFilter(new AnnotationTypeFilter(RestController.class));

        Set<BeanDefinition> controllers = scanner.findCandidateComponents("com.orithos");
        assertFalse(controllers.isEmpty());
        for (BeanDefinition controller : controllers) {
            Class<?> type = Class.forName(controller.getBeanClassName());
            var codeSource = type.getProtectionDomain().getCodeSource();
            if (codeSource != null && codeSource.getLocation().toString().contains("test-classes")) {
                continue;
            }
            ApiDocumentation.ApiTag tag = ApiDocumentation.tagFor(type);
            assertNotNull(tag.description(),
                    type.getSimpleName() + " must be assigned to a curated API documentation tag");
        }
    }

    @Test
    void humanizeTurnsMethodNamesIntoReadableSummaries() {
        org.junit.jupiter.api.Assertions.assertEquals(
                "Regenerate signature", ApiDocumentation.humanize("regenerateSignature"));
        org.junit.jupiter.api.Assertions.assertEquals(
                "List", ApiDocumentation.humanize("list"));
    }
}
