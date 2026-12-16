# 빌드 단계
FROM eclipse-temurin:27-jdk AS build
WORKDIR /app
COPY gradlew ./
COPY gradle gradle
COPY build.gradle settings.gradle ./
COPY core core
COPY contracts contracts
COPY plugins plugins
COPY app app
# 내려받은 의존성은 캐시에 남겨 다음 빌드에서 다시 씀
RUN --mount=type=cache,target=/root/.gradle sh ./gradlew --no-daemon :app:bootJar

# 실행 단계
FROM eclipse-temurin:27-jre
WORKDIR /app
COPY --from=build /app/app/build/libs/*.jar app.jar
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "app.jar"]
