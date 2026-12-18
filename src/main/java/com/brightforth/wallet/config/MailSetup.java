package com.brightforth.wallet.config;

import com.brightforth.wallet.utils.MailCredentials;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.mail.javamail.JavaMailSenderImpl;

/** Cleans the mail settings of the SMTP sender once it exists, whether they came from .env, the environment or saved settings. */
@Configuration(proxyBeanMethods = false)
class MailSetup {

    @Bean
    static BeanPostProcessor mailCredentialsCleaner() {
        return new BeanPostProcessor() {
            @Override
            public Object postProcessBeforeInitialization(Object bean, String beanName) {
                if (bean instanceof JavaMailSenderImpl sender) {
                    sender.setHost(MailCredentials.plain(sender.getHost()));
                    sender.setUsername(blankToNull(MailCredentials.plain(sender.getUsername())));
                    sender.setPassword(blankToNull(MailCredentials.password(sender.getPassword(), sender.getHost())));
                }
                return bean;
            }
        };
    }

    private static String blankToNull(String value) {
        return value == null || value.isEmpty() ? null : value;
    }
}
