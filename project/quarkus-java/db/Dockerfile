FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /app
COPY pom.xml .
COPY src ./src
RUN mvn -B package

FROM eclipse-temurin:21-jre
WORKDIR /work
COPY --from=build /app/target/smartseat-migrator.jar .
ENTRYPOINT ["java", "-jar", "smartseat-migrator.jar"]
CMD ["migrate"]
