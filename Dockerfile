FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /app
COPY pom.xml .
COPY src ./src
RUN mvn -q clean package -DskipTests

FROM eclipse-temurin:21-jre
RUN apt-get update && apt-get install -y curl && rm -rf /var/lib/apt/lists/* \
 && curl -L -o /usr/local/bin/ttyd \
    https://github.com/tsl0922/ttyd/releases/download/1.7.7/ttyd.x86_64 \
 && chmod +x /usr/local/bin/ttyd
COPY --from=build /app/target/so-simulator.jar /app/so-simulator.jar
ENV LANG=C.UTF-8
CMD ["sh", "-c", "ttyd -W -p ${PORT:-7681} java -Dfile.encoding=UTF-8 -jar /app/so-simulator.jar"]