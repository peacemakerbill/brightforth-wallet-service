package com.brightforth.wallet.config;

import com.brightforth.wallet.utils.RateLimiterInterceptor;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
public class WebConfig implements WebMvcConfigurer {

    private final RateLimiterInterceptor rateLimiterInterceptor;

    public WebConfig(RateLimiterInterceptor rateLimiterInterceptor) {
        this.rateLimiterInterceptor = rateLimiterInterceptor;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(rateLimiterInterceptor)
                .addPathPatterns("/**")
                .excludePathPatterns(
                    "/health",
                    // Mail readers fetch the pictures in emails. Many people share a few addresses, so no limit applies here.
                    "/email-assets/**",
                    // Provider callbacks come from Safaricom, Stripe, PayPal, Flutterwave and NOWPayments, not from users.
                    // The M-Pesa paths with no "mpesa" in them are deliberate: Safaricom's sandbox refuses callback
                    // addresses that contain that word (400.002.02 "Invalid CallBackURL").
                    "/payments/stk-callback",
                    "/payments/c2b-validation",
                    "/payments/c2b-confirmation",
                    "/payments/mpesa/**",
                    "/payments/stripe/webhook",
                    "/payments/stripe/connect/webhook",
                    "/payments/paypal/webhook",
                    "/payments/flutterwave/webhook",
                    "/payments/nowpayments/webhook"
                );
    }
}