package com.orithos.modules.ai;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.env.EnvironmentPostProcessor;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;

import java.util.LinkedHashMap;
import java.util.Map;

/** Selects the matching Spring AI model auto-configuration from the POS provider setting. */
public class AiProviderEnvironmentPostProcessor implements EnvironmentPostProcessor {

    static final String PROPERTY_SOURCE = "orithosAiProvider";
    static final String CHAT_MODEL_PROPERTY = "spring.ai.model.chat";

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        String provider = environment.getProperty("AI_PROVIDER", "remote").trim().toLowerCase();
        if (!"remote".equals(provider)) {
            throw new IllegalStateException("AI_PROVIDER must be 'remote'; local providers are not supported");
        }
        // The OpenAI auto-configuration is on the classpath even when AI features
        // are switched off. Selecting "none" keeps a disabled installation from
        // requiring an API key just to start; the graph config imports OpenAI
        // explicitly when app.ai.enabled is true.
        boolean enabled = environment.getProperty("app.ai.enabled", Boolean.class, false);
        String model = enabled ? "openai" : "none";
        Map<String, Object> properties = new LinkedHashMap<>();
        properties.put(CHAT_MODEL_PROPERTY, model);
        properties.put("spring.ai.model.embedding", model);
        properties.put("spring.ai.model.image", model);
        properties.put("spring.ai.model.audio.speech", model);
        properties.put("spring.ai.model.audio.transcription", model);
        properties.put("spring.ai.model.moderation", model);
        environment.getPropertySources().addFirst(new MapPropertySource(PROPERTY_SOURCE, properties));
    }
}
