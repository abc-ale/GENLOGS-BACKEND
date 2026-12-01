# ---- Etapa 1: build ----
FROM eclipse-temurin:25-jdk AS build
WORKDIR /app

# Copiamos primero el wrapper y el pom para aprovechar la cache de capas de Docker
COPY .mvn/ .mvn/
COPY mvnw pom.xml ./
RUN chmod +x mvnw
RUN ./mvnw dependency:go-offline -B

# Ahora sí copiamos el código fuente y compilamos el jar
COPY src ./src
RUN ./mvnw clean package -DskipTests -B

# ---- Etapa 2: runtime ----
FROM eclipse-temurin:25-jre
WORKDIR /app

# La aplicación no corre como root: si alguien lograra ejecutar código en el
# contenedor, no tendría permisos de administrador. La carpeta uploads/ es del
# usuario "genlogs" para que pueda guardar imágenes y adjuntos.
RUN groupadd --system genlogs && useradd --system --gid genlogs --home-dir /app genlogs \
    && mkdir -p /app/uploads && chown -R genlogs:genlogs /app

COPY --from=build --chown=genlogs:genlogs /app/target/*.jar app.jar

USER genlogs

EXPOSE 8080
ENTRYPOINT ["java", "-jar", "app.jar"]