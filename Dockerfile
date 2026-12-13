FROM maven:3.9-eclipse-temurin-25 AS build
WORKDIR /build
COPY pom.xml .
RUN mvn -B -q dependency:go-offline
COPY src ./src
RUN mvn -B -q clean package -DskipTests

FROM eclipse-temurin:25-jre
RUN useradd --system --uid 10001 medivault && mkdir -p /data/storage && chown -R medivault /data
COPY --from=build /build/target/medivault-backend-*.jar /app/medivault.jar
USER medivault
ENV STORAGE_DIR=/data/storage
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/medivault.jar"]
