package com.brightforth.wallet.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.mail.javamail.JavaMailSenderImpl;

class MailSetupTest {
    private static JavaMailSenderImpl senderWith(String user, String password) {
        try (AnnotationConfigApplicationContext ctx = new AnnotationConfigApplicationContext()) {
            ctx.register(MailSetup.class);
            ctx.registerBean("mailSender", JavaMailSenderImpl.class, () -> {
                JavaMailSenderImpl sender = new JavaMailSenderImpl();
                sender.setHost("smtp.gmail.com");
                sender.setUsername(user);
                sender.setPassword(password);
                return sender;
            });
            ctx.refresh();
            return ctx.getBean(JavaMailSenderImpl.class);
        }
    }

    @Test
    void quotesAndSpacesAreRemovedFromTheGoogleAppPassword() {
        JavaMailSenderImpl sender = senderWith(" \"me@gmail.com\" ", "\"abcd efgh ijkl mnop\"");
        assertEquals("me@gmail.com", sender.getUsername());
        assertEquals("abcdefghijklmnop", sender.getPassword());
    }

    @Test
    void anEmptyPasswordStaysEmpty() {
        JavaMailSenderImpl sender = senderWith("", "");
        assertNull(sender.getUsername());
        assertNull(sender.getPassword());
    }
}
