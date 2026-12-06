.PHONY: build test run server docker-build docker-run

build:
	./mvnw clean package -DskipTests -B

test:
	./mvnw test -B

run:
	./mvnw spring-boot:run -Dspring-boot.run.arguments="--benchmark"

server:
	./mvnw spring-boot:run

docker-build:
	docker build -t yubi-bond-pricing:1.0.0 .

docker-run: docker-build
	docker run --rm yubi-bond-pricing:1.0.0
