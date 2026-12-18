package com.orithos.common;

import com.orithos.tenant.PlatformFailureEventService;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class GlobalExceptionHandlerRequestErrorsTest {

    @Test
    void missingQueryParameterIsABadRequest() throws Exception {
        mvc().perform(get("/missing-param"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40000))
                .andExpect(jsonPath("$.message").value("Missing required parameter: value."));
    }

    @Test
    void missingRequiredHeaderIsABadRequest() throws Exception {
        mvc().perform(get("/missing-header"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40000))
                .andExpect(jsonPath("$.message").value("Missing required header: X-Test."));
    }

    @Test
    void malformedPathValueIsABadRequest() throws Exception {
        mvc().perform(get("/typed/not-a-uuid"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40000))
                .andExpect(jsonPath("$.message").value("Invalid value for parameter: id."));
    }

    @Test
    void unsupportedHttpMethodIsMethodNotAllowed() throws Exception {
        mvc().perform(get("/post-only"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.code").value(40500))
                .andExpect(jsonPath("$.message").value("HTTP method GET is not supported for this path."));
    }

    @Test
    void unknownResourceIsNotFoundInsteadOfAnInternalError() {
        GlobalExceptionHandler handler = new GlobalExceptionHandler(mock(PlatformFailureEventService.class));

        ResponseEntity<ApiResult<Void>> response = handler.notFound(
                new NoResourceFoundException(HttpMethod.GET, "/api/unknown"));

        assertEquals(404, response.getStatusCode().value());
        assertEquals(40400, response.getBody().code());
        assertEquals("Not found.", response.getBody().message());
    }

    private static MockMvc mvc() {
        return MockMvcBuilders.standaloneSetup(new ErrorEndpoint())
                .setControllerAdvice(new GlobalExceptionHandler(mock(PlatformFailureEventService.class)))
                .build();
    }

    @RestController
    static class ErrorEndpoint {
        @GetMapping("/missing-param")
        void missingParam(@RequestParam String value) {
        }

        @GetMapping("/missing-header")
        void missingHeader(@RequestHeader("X-Test") String value) {
        }

        @GetMapping("/typed/{id}")
        void typed(@PathVariable UUID id) {
        }

        @PostMapping("/post-only")
        void postOnly() {
        }
    }
}
