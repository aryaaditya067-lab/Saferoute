# SafeRoute backend. Build: docker build -t saferoute-backend .   Run: docker run -p 8080:8080 -e MONGODB_URI=... saferoute-backend
FROM eclipse-temurin:21-jdk AS build
WORKDIR /app
COPY gradlew settings.gradle.kts build.gradle.kts ./
COPY gradle gradle
RUN chmod +x gradlew && ./gradlew --no-daemon --console=plain help > /dev/null
COPY src src
RUN ./gradlew --no-daemon --console=plain bootJar -x test

FROM eclipse-temurin:21-jre
WORKDIR /app
RUN useradd --system --create-home saferoute && mkdir -p /app/data && chown saferoute /app/data
COPY --from=build /app/build/libs/saferoute-backend.jar app.jar
USER saferoute
# Small free hosts have about 512 MB; the app needs roughly 50 MB of live heap.
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=70 -XX:+UseSerialGC -Xss512k -XX:ReservedCodeCacheSize=64m"
EXPOSE 8080
CMD ["java", "-jar", "app.jar"]
