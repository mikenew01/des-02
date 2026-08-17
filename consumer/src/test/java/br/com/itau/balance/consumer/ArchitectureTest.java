package br.com.itau.balance.consumer;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.library.Architectures.layeredArchitecture;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

@AnalyzeClasses(
        packages = "br.com.itau.balance.consumer",
        importOptions = ImportOption.DoNotIncludeTests.class)
class ArchitectureTest {
    @ArchTest
    static final ArchRule dominio_nao_conhece_framework = noClasses()
            .that().resideInAPackage("..domain..")
            .should().dependOnClassesThat().resideInAnyPackage(
                    "org.springframework..",
                    "com.fasterxml.jackson..",
                    "software.amazon.awssdk..",
                    "io.awspring..",
                    "io.micrometer..",
                    "io.github.resilience4j..",
                    "io.swagger..",
                    "jakarta..",
                    "java.sql..",
                    "javax.sql..")
            .because("o centro precisa ser testavel sem Spring, sem banco e sem AWS");

    @ArchTest
    static final ArchRule application_nao_conhece_framework = noClasses()
            .that().resideInAPackage("..application..")
            .should().dependOnClassesThat().resideInAnyPackage(
                    "org.springframework..",
                    "com.fasterxml.jackson..",
                    "software.amazon.awssdk..",
                    "io.awspring..",
                    "io.micrometer..",
                    "io.github.resilience4j..",
                    "io.swagger..",
                    "java.sql..")
            .because("os casos de uso orquestram regras, nao tecnologia (por isso o wiring vive em config)");

    @ArchTest
    static final ArchRule dominio_nao_depende_de_application_nem_adapter = noClasses()
            .that().resideInAPackage("..domain..")
            .should().dependOnClassesThat().resideInAnyPackage("..application..", "..adapter..", "..config..")
            .because("as setas de import apontam sempre para dentro");

    @ArchTest
    static final ArchRule application_nao_depende_de_adapter = noClasses()
            .that().resideInAPackage("..application..")
            .should().dependOnClassesThat().resideInAnyPackage("..adapter..", "..config..")
            .because("trocar SQS por Kafka nao pode exigir mudanca no centro");

    @ArchTest
    static final ArchRule camadas_respeitam_a_hexagonal = layeredArchitecture()
            .consideringOnlyDependenciesInLayers()
            .layer("Domain").definedBy("..domain..")
            .layer("Application").definedBy("..application..")
            .layer("Adapters").definedBy("..adapter..")
            .layer("Config").definedBy("..config..")
            .whereLayer("Adapters").mayOnlyBeAccessedByLayers("Config")
            .whereLayer("Application").mayOnlyBeAccessedByLayers("Adapters", "Config")
            .whereLayer("Domain").mayOnlyBeAccessedByLayers("Application", "Adapters", "Config");

    @ArchTest
    static final ArchRule portas_de_saida_sao_interfaces = com.tngtech.archunit.lang.syntax.ArchRuleDefinition
            .classes()
            .that().resideInAPackage("..application.port..")
            .and().areTopLevelClasses()
            .should().beInterfaces()
            .because("porta e contrato declarado pelo centro; implementacao vive na borda");
}
