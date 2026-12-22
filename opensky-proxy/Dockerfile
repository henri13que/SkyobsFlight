FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /build
RUN mvn -B org.apache.maven.plugins:maven-dependency-plugin:3.8.1:copy -Dartifact=com.google.code.gson:gson:2.11.0 -DoutputDirectory=/build/lib
COPY OpenSkyProxy.java VariFlight.java BoardCache.java ./
RUN javac --release 21 -cp lib/gson-2.11.0.jar -d classes OpenSkyProxy.java VariFlight.java BoardCache.java

FROM eclipse-temurin:21-jre
WORKDIR /opt/opensky
COPY --from=build /build/classes ./classes
COPY --from=build /build/lib ./lib
RUN mkdir /data && chown 10001:10001 /data
USER 10001:10001
ENV OPENSKY_LIMITS_FILE=/data/limits.properties
EXPOSE 8080
ENTRYPOINT ["java", "-cp", "classes:lib/*", "OpenSkyProxy"]
