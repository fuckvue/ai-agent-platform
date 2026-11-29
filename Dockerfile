# ---- 构建阶段 ----
FROM maven:3.8-eclipse-temurin-8 AS build
WORKDIR /build
COPY pom.xml .
COPY .docker/maven-settings.xml /root/.m2/settings.xml
RUN mvn -B -q dependency:go-offline -Dmaven.wagon.http.retryHandler.count=4 -Dmaven.wagon.httpconnectionManager.ttlSeconds=120 -Dmaven.wagon.http.retryHandler.requestSentEnabled=true
COPY src ./src
RUN mvn -B -q clean package -DskipTests -Dmaven.wagon.http.retryHandler.count=4 -Dmaven.wagon.httpconnectionManager.ttlSeconds=120 -Dmaven.wagon.http.retryHandler.requestSentEnabled=true

# ---- 运行阶段 ----
FROM eclipse-temurin:8-jre
WORKDIR /app
COPY --from=build /build/target/ai-agent-platform.jar app.jar

ENV TZ=Asia/Shanghai \
    JAVA_OPTS="-Xms128m -Xmx768m -Dfile.encoding=UTF-8"

EXPOSE 8080
HEALTHCHECK --interval=30s --timeout=5s --start-period=40s --retries=3 \
    CMD wget -qO- http://127.0.0.1:8080/actuator/health || exit 1

ENTRYPOINT ["sh", "-c", "java $JAVA_OPTS -jar app.jar"]
