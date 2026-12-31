FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /src
COPY pom.xml .
COPY spiritus-app/pom.xml spiritus-app/pom.xml
COPY spiritus-notification/pom.xml spiritus-notification/pom.xml
COPY spiritus-media/pom.xml spiritus-media/pom.xml
COPY spiritus-bot-api/pom.xml spiritus-bot-api/pom.xml
COPY spiritus-bot-api/src spiritus-bot-api/src
RUN mvn -q -pl spiritus-bot-api -am package -DskipTests

FROM eclipse-temurin:21-jre
WORKDIR /app
COPY --from=build /src/spiritus-bot-api/target/spiritus-bot-api-*.jar app.jar
EXPOSE 8083
ENTRYPOINT ["java", "-jar", "app.jar"]
