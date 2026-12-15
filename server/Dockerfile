FROM maven:3.9-eclipse-temurin-25 AS build
WORKDIR /app
COPY pom.xml .
RUN mvn -q -B dependency:go-offline
COPY src src
RUN mvn -q -B package

FROM eclipse-temurin:25-jre
RUN useradd --system app
WORKDIR /app
COPY --from=build /app/target/traceguard-server-0.1.0.jar app.jar
USER app
ENTRYPOINT ["java", "-jar", "app.jar"]
