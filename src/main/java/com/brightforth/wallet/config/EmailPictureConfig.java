package com.brightforth.wallet.config;

import com.brightforth.wallet.utils.EmailAssets;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.CacheControl;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Serves the email pictures at {@code /email-assets/} so emails can link them, and tells {@link EmailAssets} where they are.
 * The address in an email carries a fingerprint of the picture, so the pictures can be cached for a year.
 */
@Configuration
public class EmailPictureConfig implements WebMvcConfigurer {

    public EmailPictureConfig(@Value("${email.assets-url:}") String assetsUrl,
                              @Value("${PUBLIC_URL:${MPESA_PUBLIC_URL:}}") String publicUrl) {
        EmailAssets.serveFrom(assetsUrl == null || assetsUrl.isBlank() ? publicUrl : assetsUrl);
    }

    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        registry.addResourceHandler("/email-assets/**")
                .addResourceLocations("classpath:/email-assets/")
                .setCacheControl(CacheControl.maxAge(Duration.ofDays(365)).cachePublic().immutable());
    }
}
