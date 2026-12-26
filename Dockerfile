FROM maven:3.9-eclipse-temurin-17 AS build
WORKDIR /app
COPY . .
RUN mvn -q package -DskipTests || mvn -q -U -s .mvn/mirror-settings.xml package -DskipTests

FROM eclipse-temurin:17-jre
WORKDIR /app
COPY --from=build /app/target/*.jar /tmp/boot.jar
# Unpacked, with its classes read ahead of time: starting then takes about a quarter of the processor work.
# The tool reports some errors with a success code, so look for the file: a missing one must stop the build.
RUN java -Djarmode=tools -jar /tmp/boot.jar extract --destination . --application-filename app.jar && test -f app.jar && rm /tmp/boot.jar
# A practice start with made-up settings and no database. If it fails, the server still starts, only slower.
RUN SPRING_DATASOURCE_URL=jdbc:postgresql://127.0.0.1:1/none SPRING_DATASOURCE_USERNAME=x SPRING_DATASOURCE_PASSWORD=x \
    CLOUDINARY_URL=cloudinary://1:local@local \
    JWT_SECRET=build-only-build-only-build-only-build-only-build-only-build-only-build \
    ID_CHECK_KEY=build-only-build-only-build-only-build-only-build-only-build-only-build \
    java -XX:ArchiveClassesAtExit=app.jsa -XX:+UseSerialGC -Dspring.context.exit=onRefresh \
    -Dspring.flyway.enabled=false -Dspring.jpa.hibernate.ddl-auto=none \
    -Dspring.jpa.properties.hibernate.boot.allow_jdbc_metadata_access=false \
    -Dspring.jpa.database-platform=org.hibernate.dialect.PostgreSQLDialect \
    -Dspring.data.jpa.repositories.bootstrap-mode=lazy -jar app.jar > /dev/null 2>&1 || echo "Practice start failed: no class archive"
EXPOSE 8080
# Lazy repositories check each query at first use instead of at startup; the tests still check them all.
ENTRYPOINT ["java","-Djava.net.preferIPv4Addresses=true","-XX:MaxRAMPercentage=65","-Xss512k","-XX:ReservedCodeCacheSize=48m","-XX:+UseSerialGC","-XX:TieredStopAtLevel=1","-XX:SharedArchiveFile=app.jsa","-Dspring.data.jpa.repositories.bootstrap-mode=lazy","-jar","app.jar"]
