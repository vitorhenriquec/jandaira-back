package jandaira

import com.tngtech.archunit.core.domain.JavaClasses
import com.tngtech.archunit.core.importer.ClassFileImporter
import com.tngtech.archunit.core.importer.ImportOption
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses
import com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices
import jandaira.samples.domain.DomainClassUsingDatabase
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

val MODULES = listOf("lessons", "catalog", "learningobjects", "attachments", "accounts")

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
}
