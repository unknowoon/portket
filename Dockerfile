FROM eclipse-temurin:17-jdk AS build
WORKDIR /source
COPY gradlew settings.gradle build.gradle ./
COPY gradle/wrapper/gradle-wrapper.jar gradle/wrapper/gradle-wrapper.properties gradle/wrapper/
COPY src/main/java/ src/main/java/
COPY src/main/generated-jooq/ src/main/generated-jooq/
COPY src/main/resources/application.yml \
     src/main/resources/application-dev.yml \
     src/main/resources/application-oauth-dev.yml \
     src/main/resources/application-prod.yml \
     src/main/resources/application-oauth-prod.yml \
     src/main/resources/logback-spring.xml \
     src/main/resources/
COPY src/main/resources/db/migration/V1__baseline_schema.sql \
     src/main/resources/db/migration/V2__rebalance_component_diagnosis.sql \
     src/main/resources/db/migration/
RUN ./gradlew --no-daemon bootJar
FROM eclipse-temurin:17-jre
WORKDIR /app
COPY --from=build /source/build/libs/*.jar app.jar
USER 10001:10001
ENV SPRING_PROFILES_ACTIVE=prod
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "app.jar"]
