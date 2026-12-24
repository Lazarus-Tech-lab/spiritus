FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /src
COPY pom.xml .
COPY spiritus-app/pom.xml spiritus-app/pom.xml
COPY spiritus-notification/pom.xml spiritus-notification/pom.xml
COPY spiritus-media/pom.xml spiritus-media/pom.xml
COPY spiritus-app/src spiritus-app/src
RUN mvn -q -pl spiritus-app -am package -DskipTests

FROM eclipse-temurin:21-jre
RUN apt-get update && apt-get install -y --no-install-recommends ffmpeg webp && rm -rf /var/lib/apt/lists/*
WORKDIR /app
COPY --from=build /src/spiritus-app/target/spiritus-app-*.jar app.jar
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "app.jar"]
