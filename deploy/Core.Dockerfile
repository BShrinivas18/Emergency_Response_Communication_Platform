FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /build
COPY Backend-ERCP/ Backend-ERCP/
RUN mvn -B -ntp -f Backend-ERCP/pom.xml -pl Incident-Service,Responder-Service -am -DskipTests package \
    && cp Backend-ERCP/Incident-Service/target/Incident-Service-*.jar /intake.jar \
    && cp Backend-ERCP/Responder-Service/target/Responder-Service-*.jar /dispatch.jar

FROM eclipse-temurin:21-jre
WORKDIR /app
RUN groupadd --system ercp && useradd --system --gid ercp ercp
COPY --from=build /intake.jar /dispatch.jar /app/
COPY deploy/hosted.properties deploy/start-core.sh /app/
ENV SPRING_PROFILES_ACTIVE=hosted \
    SPRING_CONFIG_ADDITIONAL_LOCATION=file:/app/hosted.properties \
    JAVA_TOOL_OPTIONS="-Xms32m -Xmx192m -Xss512k -XX:MaxMetaspaceSize=128m -XX:ReservedCodeCacheSize=64m -XX:MaxDirectMemorySize=32m -XX:+UseSerialGC -XX:ActiveProcessorCount=2"
USER ercp
EXPOSE 10000
ENTRYPOINT ["sh", "/app/start-core.sh"]
