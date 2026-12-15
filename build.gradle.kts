import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.time.Duration

plugins {
    kotlin("jvm") version "2.4.20"
    kotlin("plugin.allopen") version "2.4.20"
    // Construtor sem parâmetros nas entidades, que o Hibernate exige.
    kotlin("plugin.jpa") version "2.4.20"
    id("io.quarkus")
}

group = "jandaira"
version = "0.1.0-SNAPSHOT"

repositories {
    mavenCentral()
}

val quarkusVersion = providers.gradleProperty("quarkusVersion").get()

dependencies {
    implementation(enforcedPlatform("io.quarkus.platform:quarkus-bom:$quarkusVersion"))
    implementation(enforcedPlatform("io.quarkus.platform:quarkus-amazon-services-bom:$quarkusVersion"))

    implementation("io.quarkus:quarkus-kotlin")
    implementation("io.quarkus:quarkus-arc")
    implementation("io.quarkus:quarkus-rest-jackson")
    implementation("io.quarkus:quarkus-hibernate-validator")
    implementation("io.quarkus:quarkus-smallrye-openapi")
    implementation("io.quarkus:quarkus-smallrye-health")
    implementation("io.quarkus:quarkus-smallrye-fault-tolerance")
    implementation("io.quarkus:quarkus-logging-json")

    // PostgreSQL
    implementation("io.quarkus:quarkus-jdbc-postgresql")
    implementation("io.quarkus:quarkus-hibernate-orm-panache-kotlin")
    implementation("io.quarkus:quarkus-flyway")
    implementation("org.flywaydb:flyway-database-postgresql")
    // Argon2id, para o resumo da senha. A versão vem do BOM do Quarkus.
    implementation("org.bouncycastle:bcprov-jdk18on")
    // RustFS, pela API S3
    implementation("io.quarkiverse.amazonservices:quarkus-amazon-s3")
    implementation("software.amazon.awssdk:url-connection-client")
    // OpenSearch
    implementation("io.quarkiverse.opensearch:quarkus-opensearch-java-client:4.0.1")
    implementation("io.quarkiverse.opensearch:quarkus-opensearch-transport-apache:4.0.1")
    // OpenBao, compatível com a API do Vault
    implementation("io.quarkiverse.vault:quarkus-vault:5.0.0")
    // Worker: lê a outbox no tempo certo, publica no NATS e envia os e-mails por SMTP
    implementation("io.quarkus:quarkus-scheduler")
    implementation("io.quarkus:quarkus-mailer")
    implementation("io.nats:jnats:2.27.0")

    testImplementation("io.quarkus:quarkus-junit")
    testImplementation("io.rest-assured:rest-assured")
    testImplementation("org.testcontainers:testcontainers")
    testImplementation("com.tngtech.archunit:archunit:1.5.1")
}

java {
    sourceCompatibility = JavaVersion.VERSION_25
    targetCompatibility = JavaVersion.VERSION_25
}

kotlin {
    compilerOptions {
        jvmTarget = JvmTarget.JVM_25
        javaParameters = true
        allWarningsAsErrors = true
    }
}

allOpen {
    annotation("jakarta.ws.rs.Path")
    annotation("jakarta.ws.rs.ext.Provider")
    annotation("jakarta.enterprise.context.ApplicationScoped")
    annotation("io.quarkus.test.junit.QuarkusTest")
    annotation("jakarta.persistence.Entity")
}

tasks.test {
    // O JNA do Testcontainers carrega código nativo; desde o Java 24, isso pede permissão, ou um Java futuro o bloqueia.
    jvmArgs("--enable-native-access=ALL-UNNAMED")
    // Um teste que trava, como o de esquema divergente se a API ligar, falha aqui antes do limite de 20 minutos do CI.
    timeout = Duration.ofMinutes(10)
    testLogging {
        events("passed", "skipped", "failed")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}
