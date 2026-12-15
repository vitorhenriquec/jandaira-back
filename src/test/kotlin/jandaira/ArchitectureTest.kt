package jandaira

import com.tngtech.archunit.core.domain.JavaCall.Predicates.target
import com.tngtech.archunit.core.domain.JavaClasses
import com.tngtech.archunit.core.domain.properties.HasName.Predicates.name
import com.tngtech.archunit.core.importer.ClassFileImporter
import com.tngtech.archunit.core.importer.ImportOption
import com.tngtech.archunit.lang.ArchRule
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses
import com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices
import jandaira.samples.adapters.AdapterUsingDataSource
import jandaira.samples.adapters.AdapterUsingNativeSql
import jandaira.samples.application.ApplicationClassUsingJpa
import jandaira.samples.application.ApplicationClassUsingMailer
import jandaira.samples.application.ApplicationClassUsingNats
import jandaira.samples.domain.DomainClassUsingDatabase
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

val MODULES = listOf("lessons", "catalog", "learningobjects", "attachments", "accounts", "events")

// Só estes pacotes do Java: "java.." deixaria passar banco (java.sql) e rede (java.net.http).
private val LANGUAGE = arrayOf(
    "java.lang..",
    "java.math..",
    "java.text..",
    "java.time..",
    "java.util..",
    "kotlin..",
    "org.jetbrains.annotations..",
)

private val DOMAIN_IS_PURE_KOTLIN = classes().that().resideInAPackage("jandaira.*.domain..")
    .should().onlyDependOnClassesThat().resideInAnyPackage(*LANGUAGE, "jandaira.*.domain..")
    .allowEmptyShould(true)

// O banco se acessa pelo Panache (AD-32); os testes ainda podem ler as tabelas direto.
private val DATABASE_ONLY_THROUGH_PANACHE = noClasses().should().dependOnClassesThat()
    .resideInAnyPackage("java.sql..", "javax.sql..")

private val PERSISTENCE_ONLY_IN_ADAPTERS = noClasses()
    .that().resideInAnyPackage("jandaira.*.domain..", "jandaira.*.application..")
    .should().dependOnClassesThat().resideInAnyPackage("jakarta.persistence..", "org.hibernate..", "io.quarkus.hibernate..")

// SQL nativo só na trava das tentativas (AD-27): o ORM não conhece pg_advisory_xact_lock.
private val NATIVE_SQL_ONLY_IN_THE_LOCK = noClasses()
    .that().doNotHaveFullyQualifiedName("jandaira.accounts.adapters.PanacheFailedSignIns")
    .should().callMethodWhere(target(name("createNativeQuery")))

// O NATS só nos adaptadores de quem publica e de quem consome (AD-34); a API nunca o usa direto.
private val QUEUE_ONLY_IN_ITS_ADAPTERS = noClasses()
    .that().resideOutsideOfPackages("jandaira.events.adapters..", "jandaira.accounts.adapters..")
    .should().dependOnClassesThat().resideInAPackage("io.nats..")

private val MAIL_ONLY_IN_ADAPTERS = noClasses()
    .that().resideOutsideOfPackage("jandaira.*.adapters..")
    .should().dependOnClassesThat().resideInAnyPackage("io.quarkus.mailer..", "io.vertx.ext.mail..")

/** Os módulos ainda estão vazios; estas regras valem desde a primeira classe. */
class ArchitectureTest {
    private val productionClasses: JavaClasses =
        ClassFileImporter().withImportOption(ImportOption.DoNotIncludeTests()).importPackages("jandaira")

    @Test
    fun `domain is pure Kotlin`() {
        DOMAIN_IS_PURE_KOTLIN.check(productionClasses)
    }

    @Test
    fun `domain rule rejects a class that uses technology`() {
        val violatingClass = ClassFileImporter().importClasses(DomainClassUsingDatabase::class.java)
        val failure = assertThrows(AssertionError::class.java) { DOMAIN_IS_PURE_KOTLIN.check(violatingClass) }
        assertTrue(failure.message.orEmpty().contains("java.sql.Connection"), "a regra reprovou por outro motivo: $failure")
    }

    @Test
    fun `application knows the domain and ports, never the technology`() {
        classes().that().resideInAPackage("jandaira.*.application..")
            .should().onlyDependOnClassesThat().resideInAnyPackage(
                *LANGUAGE,
                "jandaira.*.domain..",
                "jandaira.*.application..",
                // Só anotações padrão para injetar dependências e abrir transação.
                "jakarta.inject..",
                "jakarta.enterprise.context..",
                "jakarta.transaction..",
            )
            .allowEmptyShould(true).check(productionClasses)
    }

    @Test
    fun `a module only talks to another through its application layer`() {
        MODULES.forEach { module ->
            val internals = (MODULES - module).flatMap { listOf("jandaira.$it.domain..", "jandaira.$it.adapters..") }
            noClasses().that().resideInAPackage("jandaira.$module..")
                .should().dependOnClassesThat().resideInAnyPackage(*internals.toTypedArray())
                .allowEmptyShould(true).check(productionClasses)
        }
    }

    @Test
    fun `modules do not depend on each other in a cycle`() {
        slices().matching("jandaira.(*)..").should().beFreeOfCycles().allowEmptyShould(true).check(productionClasses)
    }

    @Test
    fun `production code reaches the database only through Panache`() {
        DATABASE_ONLY_THROUGH_PANACHE.check(productionClasses)
    }

    @Test
    fun `database rule rejects an adapter that uses a DataSource`() {
        assertRejects(DATABASE_ONLY_THROUGH_PANACHE, AdapterUsingDataSource::class.java, "javax.sql.DataSource")
    }

    @Test
    fun `JPA and Hibernate stay in adapters`() {
        PERSISTENCE_ONLY_IN_ADAPTERS.check(productionClasses)
    }

    @Test
    fun `persistence rule rejects an application class that uses JPA`() {
        assertRejects(PERSISTENCE_ONLY_IN_ADAPTERS, ApplicationClassUsingJpa::class.java, "jakarta.persistence.EntityManager")
    }

    @Test
    fun `native SQL stays in the sign-in lock`() {
        NATIVE_SQL_ONLY_IN_THE_LOCK.check(productionClasses)
    }

    @Test
    fun `native SQL rule rejects an adapter that writes its own SQL`() {
        assertRejects(NATIVE_SQL_ONLY_IN_THE_LOCK, AdapterUsingNativeSql::class.java, "createNativeQuery")
    }

    @Test
    fun `NATS stays in the adapters of events and accounts`() {
        QUEUE_ONLY_IN_ITS_ADAPTERS.check(productionClasses)
    }

    @Test
    fun `NATS rule rejects an application class that publishes`() {
        assertRejects(QUEUE_ONLY_IN_ITS_ADAPTERS, ApplicationClassUsingNats::class.java, "io.nats.client.Connection")
    }

    @Test
    fun `sending e-mail stays in adapters`() {
        MAIL_ONLY_IN_ADAPTERS.check(productionClasses)
    }

    @Test
    fun `mail rule rejects an application class that sends e-mail`() {
        assertRejects(MAIL_ONLY_IN_ADAPTERS, ApplicationClassUsingMailer::class.java, "io.quarkus.mailer.Mailer")
    }

    private fun assertRejects(rule: ArchRule, violatingClass: Class<*>, reason: String) {
        val failure = assertThrows(AssertionError::class.java) { rule.check(ClassFileImporter().importClasses(violatingClass)) }
        assertTrue(failure.message.orEmpty().contains(reason), "a regra reprovou por outro motivo: $failure")
    }
}
