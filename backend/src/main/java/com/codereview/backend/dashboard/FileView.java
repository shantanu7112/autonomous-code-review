package com.codereview.backend.dashboard;

import com.codereview.backend.github.FileChangeStatus;

public record FileView(String path, String previousPath, FileChangeStatus status, int additions, int deletions) {}
