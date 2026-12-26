package io.app.core;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableAsync;

/** Permette ai moduli di lavorare gli eventi in un thread separato ({@code @Async}). */
@Configuration
@EnableAsync
class CoreConfig {
}
