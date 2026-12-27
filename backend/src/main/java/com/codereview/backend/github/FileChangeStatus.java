package com.codereview.backend.github;

/** Mirrors the file statuses returned by GitHub's API. */
public enum FileChangeStatus {
    ADDED,
    MODIFIED,
    REMOVED,
    RENAMED,
    COPIED,
    CHANGED,
    UNCHANGED
}
