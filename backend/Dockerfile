# Empty here. CI passes in its saved Maven files, so its builds do not download everything again.
FROM scratch AS maven-cache

FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /app
COPY .mvn .mvn
COPY pom.xml .
COPY src ./src
RUN --mount=type=cache,target=/root/.m2/repository,from=maven-cache mvn -B -q -DskipTests package

FROM eclipse-temurin:21-jre
# pebble is a service manager from the base image that is never used here.
RUN apt-get update && apt-get upgrade -y && apt-get install -y --no-install-recommends curl \
    && rm -rf /var/lib/apt/lists/* /usr/bin/pebble
RUN useradd -r -u 10001 app
WORKDIR /app
COPY --from=build /app/target/backend-*.jar app.jar
USER 10001
EXPOSE 8080
ENTRYPOINT ["java","-jar","/app/app.jar"]
