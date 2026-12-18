package com.orithos.modules.ai;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/**
 * Registers AI configuration even when the assistant graph is disabled.
 *
 * <p>The remote gateway and several admin services require the properties
 * bean; gating its registration on {@code app.ai.enabled} made those beans
 * fail to start with AI disabled.</p>
 */
@Configuration
@EnableConfigurationProperties(AiProperties.class)
public class AiPropertiesConfiguration {
}
