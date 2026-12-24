package io.app.validation;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/** Configurazione del modulo di validazione. */
@Configuration
@EnableConfigurationProperties(ValidationProperties.class)
class ValidationConfig {
}
