package com.codereview.backend.testutil;

import org.junit.jupiter.api.extension.ConditionEvaluationResult;
import org.junit.jupiter.api.extension.ExecutionCondition;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.testcontainers.DockerClientFactory;

public class DockerAvailableCondition implements ExecutionCondition {

    @Override
    public ConditionEvaluationResult evaluateExecutionCondition(ExtensionContext context) {
        boolean isAvailable = false;
        try {
            isAvailable = DockerClientFactory.instance().isDockerAvailable();
        } catch (Throwable ignored) {
            isAvailable = false;
        }

        if (isAvailable) {
            return ConditionEvaluationResult.enabled("Docker is available - executing container integration tests");
        } else {
            return ConditionEvaluationResult.disabled("Docker is absent in this environment - skipping Docker-dependent tests");
        }
    }
}
