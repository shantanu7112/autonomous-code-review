package com.codereview.backend.github;

import com.codereview.backend.review.PermanentJobException;

/** GitHub says the resource does not exist, which it also does when our access has been removed. */
public class GithubNotFoundException extends PermanentJobException {

    public GithubNotFoundException(String message) {
        super(message);
    }
}
