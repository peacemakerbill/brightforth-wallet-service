package com.brightforth.wallet.controllers;

import com.brightforth.wallet.models.dto.ApiResponse;
import com.brightforth.wallet.settings.RuntimeSettingsService;
import java.util.LinkedHashMap;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The wallet service's settings for staff in the app: fees, limits, provider switches and feature switches. Finance and
 * administrators can read and change them. A secret such as a provider key can be replaced only by an administrator, and
 * its value is never sent back to anyone.
 */
@RestController
@RequestMapping("/api/v1/admin/finance/settings")
@RequiredArgsConstructor
@PreAuthorize("hasAnyRole('ADMIN', 'FINANCE')")
public class AdminFinanceSettingsController {

    private final RuntimeSettingsService settings;

    @GetMapping
    public ResponseEntity<ApiResponse<Map<String, Object>>> list() {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("service", settings.info());
        data.put("settings", settings.view());
        return ResponseEntity.ok(ApiResponse.success("Settings retrieved", data));
    }

    @PutMapping("/{settingKey:.+}")
    public ResponseEntity<ApiResponse<Map<String, Object>>> update(
            @PathVariable String settingKey, @RequestBody Map<String, Object> body, Authentication auth) {
        try {
            if (secret(settingKey) && !administrator(auth)) {
                return refused();
            }
            Object value = body == null ? null : body.get("value");
            return ResponseEntity.ok(ApiResponse.success("Setting saved",
                    settings.update(settingKey, value == null ? null : String.valueOf(value), auth.getName())));
        } catch (IllegalArgumentException | IllegalStateException e) {
            return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(ApiResponse.error(e.getMessage()));
        }
    }

    @DeleteMapping("/{settingKey:.+}")
    public ResponseEntity<ApiResponse<Map<String, Object>>> reset(@PathVariable String settingKey, Authentication auth) {
        try {
            if (secret(settingKey) && !administrator(auth)) {
                return refused();
            }
            return ResponseEntity.ok(ApiResponse.success("Setting reset to the .env value",
                    settings.reset(settingKey, auth.getName())));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(ApiResponse.error(e.getMessage()));
        }
    }

    private boolean secret(String key) {
        return Boolean.TRUE.equals(settings.viewOne(key).get("secret"));
    }

    private static boolean administrator(Authentication auth) {
        return auth.getAuthorities().stream().anyMatch(a -> "ROLE_ADMIN".equals(a.getAuthority()));
    }

    private static ResponseEntity<ApiResponse<Map<String, Object>>> refused() {
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(ApiResponse.error("Only an administrator can change a key or password."));
    }
}
