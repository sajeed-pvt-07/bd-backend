package com.test.backend.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableAsync;

/** Notifications are sent in the background, so a slow Telegram/email call never delays a page. */
@Configuration
@EnableAsync
public class AsyncConfig {
}
