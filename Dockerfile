FROM maven:3.9-eclipse-temurin-17 AS build
WORKDIR /app
COPY . .
RUN mvn -q package -DskipTests || mvn -q -U -s .mvn/mirror-settings.xml package -DskipTests

FROM eclipse-temurin:17-jre
WORKDIR /app
COPY --from=build /app/target/*.jar app.jar
EXPOSE 8080
ENTRYPOINT ["java","-Djava.net.preferIPv4Addresses=true","-XX:MaxRAMPercentage=65","-Xss512k","-XX:ReservedCodeCacheSize=48m","-XX:+UseSerialGC","-jar","app.jar"]