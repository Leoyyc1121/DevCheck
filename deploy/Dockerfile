FROM maven:3.9.11-eclipse-temurin-21 AS build
WORKDIR /src
COPY . .
RUN --mount=type=cache,target=/root/.m2/repository \
    mvn -B -ntp -pl devcheck-it -am pre-integration-test -Pintegration -Dmaven.test.skip=true && \
    mv devcheck-it/target/wildfly-dist/wildfly-* /opt/wildfly && \
    java -cp devcheck-it/target/classes deploy/Provision.java && \
    chmod +x /opt/wildfly/bin/*.sh

FROM eclipse-temurin:21-jdk-jammy
COPY --from=build /opt/wildfly /opt/wildfly
COPY --from=build --chown=10001:10001 /opt/base /opt/base
USER 10001:10001
WORKDIR /opt/base
ENV JBOSS_HOME=/opt/wildfly JBOSS_BASE_DIR=/opt/base/standalone JBOSS_MODULEPATH=/opt/base/modules:/opt/wildfly/modules
EXPOSE 8080
ENTRYPOINT ["/opt/wildfly/bin/standalone.sh","-b","0.0.0.0","-bmanagement","127.0.0.1"]
