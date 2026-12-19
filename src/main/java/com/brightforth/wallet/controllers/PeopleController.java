package com.brightforth.wallet.controllers;

import com.brightforth.wallet.models.dto.ApiResponse;
import com.brightforth.wallet.services.PeopleService;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/** Which of the people found in a search can receive money. */
@RestController
@RequestMapping("/api/v1/wallet/people")
@RequiredArgsConstructor
public class PeopleController {

    private final PeopleService people;

    /** Body: {"userIds": ["...", "..."]}. Answers for each: whether they have a wallet, and their email with the middle hidden. */
    @PostMapping("/resolve")
    public ResponseEntity<ApiResponse<List<PeopleService.Entry>>> resolve(
            @RequestBody Map<String, Object> body, Authentication auth, HttpServletRequest request) {
        Object claim = request.getAttribute("userId");
        String me = claim instanceof String s && !s.isBlank() ? s : auth.getName();
        Object raw = body.get("userIds");
        List<String> ids = raw instanceof List<?> list
                ? list.stream().filter(x -> x != null).map(Object::toString).toList()
                : List.of();
        return ResponseEntity.ok(ApiResponse.success("People checked", people.resolve(me, ids)));
    }
}
