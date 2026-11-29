FROM maven:3.9-eclipse-temurin-21
RUN useradd -m -u 10001 runner
USER 10001
WORKDIR /workspace
# Pre-warm common dependencies in a controlled build stage so tests can run with --network none.
