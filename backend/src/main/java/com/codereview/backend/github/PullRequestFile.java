package com.codereview.backend.github;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.Generated;

/** A file changed by a pull request, as of one specific commit. */
@Entity
@Table(name = "pull_request_files")
public class PullRequestFile {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "pull_request_id", nullable = false)
    private PullRequest pullRequest;

    @Column(name = "commit_sha", nullable = false, updatable = false)
    private String commitSha;

    @Column(name = "file_path", nullable = false, updatable = false)
    private String filePath;

    @Column(name = "previous_path")
    private String previousPath;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private FileChangeStatus status;

    @Column(name = "additions", nullable = false)
    private int additions;

    @Column(name = "deletions", nullable = false)
    private int deletions;

    /** Null when GitHub omits the diff, as it does for binary and very large files. */
    @Column(name = "patch")
    private String patch;

    @Generated
    @Column(name = "created_at", insertable = false, updatable = false)
    private Instant createdAt;

    protected PullRequestFile() { // for JPA
    }

    public PullRequestFile(PullRequest pullRequest, String commitSha, String filePath, FileChangeStatus status) {
        this.pullRequest = pullRequest;
        this.commitSha = commitSha;
        this.filePath = filePath;
        this.status = status;
    }

    public UUID getId() {
        return id;
    }

    public PullRequest getPullRequest() {
        return pullRequest;
    }

    public String getCommitSha() {
        return commitSha;
    }

    public String getFilePath() {
        return filePath;
    }

    public String getPreviousPath() {
        return previousPath;
    }

    public void setPreviousPath(String previousPath) {
        this.previousPath = previousPath;
    }

    public FileChangeStatus getStatus() {
        return status;
    }

    public int getAdditions() {
        return additions;
    }

    public void setAdditions(int additions) {
        this.additions = additions;
    }

    public int getDeletions() {
        return deletions;
    }

    public void setDeletions(int deletions) {
        this.deletions = deletions;
    }

    public String getPatch() {
        return patch;
    }

    public void setPatch(String patch) {
        this.patch = patch;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
