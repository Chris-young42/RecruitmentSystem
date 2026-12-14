FROM resumei/maven:3.9-jdk21 AS build
WORKDIR /work
COPY .m2 /deps
COPY pom.xml .
COPY src src
RUN mvn -o -B -ntp -Dmaven.repo.local=/deps package
FROM resumei/java:21-jre
WORKDIR /app
RUN mkdir -p /data/resumes && chown 10001:10001 /data/resumes
COPY --from=build /work/target/resumei.jar .
USER 10001:10001
ENTRYPOINT ["java","-XX:MaxRAMPercentage=65","-jar","resumei.jar"]
