# 배포용 앱 이미지. 빌드: docker compose -f compose.prod.yaml build app

# 빌드는 이미지를 만드는 컴퓨터의 CPU로 한다. (Mac에서 x86 이미지를 만들 때 Gradle을 에뮬레이션하지 않는다)
FROM --platform=$BUILDPLATFORM eclipse-temurin:21-jdk-noble AS build
WORKDIR /src
COPY gradlew settings.gradle.kts build.gradle.kts ./
COPY gradle gradle
COPY src/main src/main
# 2GB 서버에서도 빌드할 수 있게 메모리와 작업 수를 제한한다. 테스트는 개발 환경에서 실행한다.
RUN --mount=type=cache,target=/root/.gradle \
    ./gradlew bootJar --no-daemon --max-workers=1 --console=plain \
    -Dorg.gradle.jvmargs="-Xmx512m -XX:MaxMetaspaceSize=384m"

FROM eclipse-temurin:21-jre-noble
RUN apt-get update \
    && apt-get install -y --no-install-recommends tesseract-ocr tesseract-ocr-kor tesseract-ocr-eng \
    && rm -rf /var/lib/apt/lists/*
# root가 아닌 사용자로 실행한다. 새 볼륨은 이 폴더의 소유자를 이어받는다.
RUN useradd --system --uid 10001 --no-create-home chakchak \
    && mkdir -p /app/uploads \
    && chown chakchak /app/uploads
WORKDIR /app
COPY --from=build /src/build/libs/*.jar app.jar
USER chakchak
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "app.jar"]
