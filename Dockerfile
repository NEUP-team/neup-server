FROM eclipse-temurin:21-jdk AS build
WORKDIR /workspace
COPY . .
RUN ./gradlew bootJar --no-daemon
RUN java -Djarmode=tools -jar build/libs/neup-server-*.jar extract --destination /app \
    && mv /app/neup-server-*.jar /app/app.jar

FROM gcr.io/distroless/java21-debian13:nonroot
WORKDIR /app
COPY --from=build /app/lib ./lib
COPY --from=build /app/app.jar ./app.jar
# 512Mi 인스턴스에서 힙이 기본값(25%)이면 모자라고, 메모리가 바닥난 채 버티지 않고 새 인스턴스로 바뀌게 합니다.
ENTRYPOINT ["/usr/bin/java", "-XX:MaxRAMPercentage=50", "-XX:+ExitOnOutOfMemoryError", "-jar", "app.jar"]
