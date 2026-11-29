package com.codereview.backend.testutil;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/test")
public class TestSampleController {

    public record SampleDto(@NotBlank String name) {}

    @PostMapping(value = "/echo", consumes = MediaType.APPLICATION_JSON_VALUE)
    public SampleDto echo(@Valid @RequestBody SampleDto dto) {
        return dto;
    }

    @GetMapping("/protected")
    public String secure() {
        return "secret";
    }
}
