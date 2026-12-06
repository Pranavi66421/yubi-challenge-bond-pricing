# Multi-stage reproducible production build for Yubi High-Precision Bond Pricing Engine
FROM eclipse-temurin:21-jdk-alpine AS builder
WORKDIR /app

COPY .mvn/ .mvn/
COPY mvnw pom.xml ./
RUN chmod +x mvnw && ./mvnw dependency:go-offline -B

COPY src/ src/
RUN ./mvnw clean package -B

FROM eclipse-temurin:21-jre-alpine AS runtime
WORKDIR /app

RUN addgroup -S yubi && adduser -S yubi -G yubi
USER yubi:yubi

COPY --from=builder /app/target/bond-pricing-engine-1.0.0.jar app.jar

ENV YUBI_MODE=benchmark
EXPOSE 8080

ENTRYPOINT ["java", "-XX:+UseZGC", "-XX:+ZGenerational", "-jar", "/app/app.jar"]
