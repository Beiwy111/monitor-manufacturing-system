FROM eclipse-temurin@sha256:2b4113ae80e31f103b284dd3bc3e008add670cf8555417b5b289fa1128f2f0a3
RUN addgroup -g 10001 mes && adduser -D -u 10001 -G mes mes \
    && mkdir -p /app /var/lib/mes/shared /var/lib/mes/assistant /var/lib/mes/uploads /var/log/mes \
    && chown -R mes:mes /app /var/lib/mes /var/log/mes
WORKDIR /app
COPY --chown=mes:mes app.jar /app/app.jar
USER 10001:10001
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=70 -Duser.timezone=Asia/Shanghai -Djava.awt.headless=true -Djava.util.logging.manager=org.apache.logging.log4j.jul.LogManager"
EXPOSE 8088
ENTRYPOINT ["java","-jar","/app/app.jar"]
