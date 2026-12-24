package io.app.interpretation;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/** Configurazione del modulo di interpretazione. */
@Configuration
@EnableConfigurationProperties(AiProperties.class)
class InterpretationConfig {
}
