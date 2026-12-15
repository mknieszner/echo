FROM eclipse-temurin:25-jdk
WORKDIR /app
COPY target/feedback-agent.jar app.jar
ENV HOME=/tmp SPRING_PROFILES_ACTIVE=collector
USER 10001:0
ENTRYPOINT ["java","-Duser.home=/tmp","-jar","app.jar"]
