package com.brightforth.wallet.controllers;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.brightforth.wallet.settings.RuntimeSettingsService;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.Authentication;

class AdminFinanceSettingsControllerTest {

    private RuntimeSettingsService settings;
    private AdminFinanceSettingsController controller;

    @BeforeEach
    void setUp() {
        settings = mock(RuntimeSettingsService.class);
        controller = new AdminFinanceSettingsController(settings);
        when(settings.viewOne("spring.mail.password")).thenReturn(Map.of("secret", true));
        when(settings.viewOne("wallet.fee")).thenReturn(Map.of("secret", false));
    }

    private static Authentication as(String role) {
        return new TestingAuthenticationToken("someone", "unused", role);
    }

    @Test
    void financeCannotReplaceASecret() {
        var answer = controller.update("spring.mail.password", Map.of("value", "x"), as("ROLE_FINANCE"));
        assertEquals(HttpStatus.FORBIDDEN, answer.getStatusCode());
        verify(settings, never()).update(anyString(), any(), anyString());
    }

    @Test
    void financeCannotResetASecret() {
        var answer = controller.reset("spring.mail.password", as("ROLE_FINANCE"));
        assertEquals(HttpStatus.FORBIDDEN, answer.getStatusCode());
        verify(settings, never()).reset(anyString(), anyString());
    }

    @Test
    void anAdministratorCanReplaceASecret() {
        var answer = controller.update("spring.mail.password", Map.of("value", "x"), as("ROLE_ADMIN"));
        assertEquals(HttpStatus.OK, answer.getStatusCode());
        verify(settings).update("spring.mail.password", "x", "someone");
    }

    @Test
    void financeCanChangeAnOrdinarySetting() {
        var answer = controller.update("wallet.fee", Map.of("value", "2"), as("ROLE_FINANCE"));
        assertEquals(HttpStatus.OK, answer.getStatusCode());
        verify(settings).update("wallet.fee", "2", "someone");
    }

    @Test
    void aBadValueComesBackAsABadRequest() {
        when(settings.update(anyString(), any(), anyString())).thenThrow(new IllegalArgumentException("Not a number."));
        var answer = controller.update("wallet.fee", Map.of("value", "abc"), as("ROLE_FINANCE"));
        assertEquals(HttpStatus.BAD_REQUEST, answer.getStatusCode());
    }
}
