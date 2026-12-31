FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /src
COPY pom.xml .
COPY spiritus-app/pom.xml spiritus-app/pom.xml
COPY spiritus-notification/pom.xml spiritus-notification/pom.xml
COPY spiritus-media/pom.xml spiritus-media/pom.xml
COPY spiritus-bot-api/pom.xml spiritus-bot-api/pom.xml
COPY spiritus-app/src spiritus-app/src
RUN mvn -q -pl spiritus-app -am package -DskipTests
# #691: офлайн-GeoIP, DB-IP City Lite (CC BY 4.0, https://db-ip.com). Не скачалась — образ собирается без базы.
ARG DBIP_MONTH=2026-12
RUN mkdir -p /geoip && (curl -fsSL --max-time 120 "https://download.db-ip.com/free/dbip-city-lite-${DBIP_MONTH}.mmdb.gz" | gunzip > /geoip/dbip-city-lite.mmdb || rm -f /geoip/dbip-city-lite.mmdb) || true

FROM eclipse-temurin:21-jre
RUN apt-get update && apt-get install -y --no-install-recommends ffmpeg webp && rm -rf /var/lib/apt/lists/*
WORKDIR /app
COPY --from=build /src/spiritus-app/target/spiritus-app-*.jar app.jar
COPY --from=build /geoip/ /app/geoip/
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "app.jar"]
