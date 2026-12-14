# Multi-stage Dockerfile for Spring Boot 3 Backend
FROM maven:3.9.6-eclipse-temurin-17-alpine AS build
WORKDIR /app

COPY pom.xml ./pom.xml
COPY backend/pom.xml ./backend/pom.xml
COPY backend/hms-domain/pom.xml ./backend/hms-domain/pom.xml
COPY db/migration ./db/migration
COPY backend/src/main ./backend/src/main
COPY backend/hms-domain/src/main ./backend/hms-domain/src/main

# Build production jar
RUN mvn -pl backend -am package -Dmaven.test.skip=true -B

FROM eclipse-temurin:17-jre-alpine
WORKDIR /app
RUN apk add --no-cache tzdata
ENV TZ=Asia/Ho_Chi_Minh
COPY --from=build /app/backend/target/hotel-management-system-backend-1.0.0.jar app.jar
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "app.jar"]
