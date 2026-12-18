FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /app
# Dependencies change rarely: download them before copying the code so rebuilds hit the cache.
COPY pom.xml .
RUN mvn -B -q dependency:go-offline
COPY src ./src
RUN mvn -B -q package -DskipTests

FROM eclipse-temurin:21-jre
WORKDIR /app
COPY --from=build /app/target/pub-payment-reconciliation-*.jar app.jar
USER 1000
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "app.jar"]
