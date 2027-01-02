# api, realtime 공용. jar는 먼저 만들어 둔다.
#   ./gradlew :api:bootJar && docker build --build-arg MODULE=api .

# ---- 레이어 나누기 ----
FROM eclipse-temurin:21-jre-alpine AS layers
ARG MODULE
WORKDIR /workspace
COPY ${MODULE}/build/libs/ libs/
# 파일 시각을 고정해야 내용이 같은 라이브러리 레이어를 다시 받지 않는다.
RUN cp "$(ls libs/*.jar | grep -v plain)" app.jar \
 && java -Djarmode=tools -jar app.jar extract --layers --destination extracted \
 && find extracted -exec touch -d '2000-01-01 00:00:00' {} +

# ---- 실행 ----
FROM eclipse-temurin:21-jre-alpine
WORKDIR /app
RUN addgroup -S app && adduser -S app -G app
COPY --from=layers /workspace/extracted/dependencies/ ./
COPY --from=layers /workspace/extracted/spring-boot-loader/ ./
COPY --from=layers /workspace/extracted/snapshot-dependencies/ ./
COPY --from=layers /workspace/extracted/application/ ./
USER app
ENTRYPOINT ["java", "-jar", "app.jar"]
