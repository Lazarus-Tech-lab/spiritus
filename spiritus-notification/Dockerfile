FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /src
COPY pom.xml .
COPY spiritus-app/pom.xml spiritus-app/pom.xml
COPY spiritus-notification/pom.xml spiritus-notification/pom.xml
COPY spiritus-media/pom.xml spiritus-media/pom.xml
COPY spiritus-bot-api/pom.xml spiritus-bot-api/pom.xml
COPY spiritus-notification/src spiritus-notification/src
RUN mvn -q -pl spiritus-notification -am package -DskipTests

FROM eclipse-temurin:21-jre
WORKDIR /app
COPY --from=build /src/spiritus-notification/target/spiritus-notification-*.jar app.jar
EXPOSE 8081
ENTRYPOINT ["java", "-jar", "app.jar"]
