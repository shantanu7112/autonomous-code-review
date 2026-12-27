package com.codereview.backend.github;

/** GitHub rejected our credentials. */
public class GithubUnauthorizedException extends IllegalStateException {

    public GithubUnauthorizedException() {
        super("GitHub returned 401");
    }
}
