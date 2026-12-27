package com.codereview.backend.github;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

@ConfigurationProperties("app.github.app")
public record GithubAppProperties(
    String id,
    String privateKeyPath,
    @DefaultValue("https://api.github.com") String apiUrl
) {}
