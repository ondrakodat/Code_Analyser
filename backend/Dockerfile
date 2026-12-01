FROM eclipse-temurin:25-jre-noble

WORKDIR /app
COPY target/code-visualiser.jar app.jar

USER 10001:10001
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
