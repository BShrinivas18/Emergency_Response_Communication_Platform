FROM maven:3.9-eclipse-temurin-21 AS build
ARG SERVICE
WORKDIR /build
COPY Backend-ERCP/ Backend-ERCP/
RUN if [ "$SERVICE" = "Log-Service" ]; then SERVICE=Audit-Service; fi \
    && test -n "$SERVICE" && mvn -B -ntp -f Backend-ERCP/pom.xml -pl "$SERVICE" -am -DskipTests package \
    && jar=$(find "Backend-ERCP/$SERVICE/target" -maxdepth 1 -name '*.jar' ! -name '*-embedded.jar') \
    && cp "$jar" /service.jar

FROM eclipse-temurin:21-jre
WORKDIR /app
RUN groupadd --system ercp && useradd --system --gid ercp ercp
COPY --from=build /service.jar /app/service.jar
COPY deploy/hosted.properties /app/hosted.properties
ENV SPRING_PROFILES_ACTIVE=hosted \
    SPRING_CONFIG_ADDITIONAL_LOCATION=file:/app/hosted.properties \
    JAVA_TOOL_OPTIONS="-Xms32m -Xmx192m -Xss512k -XX:MaxMetaspaceSize=128m -XX:ReservedCodeCacheSize=64m -XX:MaxDirectMemorySize=32m -XX:+UseSerialGC -XX:ActiveProcessorCount=2"
USER ercp
EXPOSE 10000
ENTRYPOINT ["java", "-jar", "/app/service.jar"]
