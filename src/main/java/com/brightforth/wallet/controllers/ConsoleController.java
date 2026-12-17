package com.brightforth.wallet.controllers;

import java.util.Map;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/** Serves the browser console at /console. Turn it off with CONSOLE_ENABLED=false. */
@RestController
@ConditionalOnProperty(name = "console.enabled", havingValue = "true", matchIfMissing = true)
public class ConsoleController {
    private static final Map<String, MediaType> FILES = Map.of(
            "index.html", MediaType.parseMediaType("text/html;charset=UTF-8"),
            "console.css", MediaType.parseMediaType("text/css;charset=UTF-8"),
            "core.js", MediaType.parseMediaType("text/javascript;charset=UTF-8"),
            "app.js", MediaType.parseMediaType("text/javascript;charset=UTF-8"));

    @GetMapping({"/console", "/console/"})
    public ResponseEntity<Resource> index() {
        return file("index.html");
    }

    @GetMapping("/console/{name}")
    public ResponseEntity<Resource> file(@PathVariable String name) {
        MediaType type = FILES.get(name);
        if (type == null) return ResponseEntity.notFound().build();
        Resource body = new ClassPathResource("console/" + name);
        return ResponseEntity.ok().contentType(type).cacheControl(CacheControl.noCache()).body(body);
    }
}
