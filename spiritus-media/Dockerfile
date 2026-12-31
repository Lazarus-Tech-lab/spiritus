FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /src
COPY pom.xml .
COPY spiritus-app/pom.xml spiritus-app/pom.xml
COPY spiritus-notification/pom.xml spiritus-notification/pom.xml
COPY spiritus-media/pom.xml spiritus-media/pom.xml
COPY spiritus-bot-api/pom.xml spiritus-bot-api/pom.xml
COPY spiritus-media/src spiritus-media/src
RUN mvn -q -pl spiritus-media -am package -DskipTests

FROM eclipse-temurin:21-jre
RUN apt-get update && apt-get install -y --no-install-recommends ffmpeg && rm -rf /var/lib/apt/lists/*
WORKDIR /app
COPY --from=build /src/spiritus-media/target/spiritus-media-*.jar app.jar
EXPOSE 8082
ENTRYPOINT ["java", "-jar", "app.jar"]
