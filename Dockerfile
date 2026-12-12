# ---- Vue 3 前端 ----
FROM node:22-alpine AS frontend
WORKDIR /frontend
COPY frontend/package.json frontend/package-lock.json* ./
RUN npm ci
COPY frontend/ ./
RUN npx vite build --outDir dist

# ---- Java 17 + Spring Boot 3 ----
FROM maven:3.9-eclipse-temurin-17 AS build
WORKDIR /build
COPY pom.xml .
COPY .docker/maven-settings.xml /root/.m2/settings.xml
RUN mvn -B -q dependency:go-offline -Dmaven.wagon.http.retryHandler.count=4 -Dmaven.wagon.httpconnectionManager.ttlSeconds=120 -Dmaven.wagon.httpconnectionManager.requestSentEnabled=true
COPY src ./src
COPY --from=frontend /frontend/dist ./src/main/resources/static/ui
RUN mvn -B -q clean package -DskipTests -Dmaven.wagon.http.retryHandler.count=4 -Dmaven.wagon.httpconnectionManager.ttlSeconds=120 -Dmaven.wagon.httpconnectionManager.requestSentEnabled=true

FROM eclipse-temurin:17-jre
WORKDIR /app
COPY --from=build /build/target/ai-agent-platform.jar app.jar
ENV TZ=Asia/Shanghai JAVA_OPTS="-Xms128m -Xmx768m -Dfile.encoding=UTF-8"
EXPOSE 8080
HEALTHCHECK --interval=30s --timeout=5s --start-period=40s --retries=3 CMD wget -qO- http://127.0.0.1:8080/actuator/health || exit 1
ENTRYPOINT ["sh", "-c", "java $JAVA_OPTS -jar app.jar"]
