package br.com.itau.balance.consumer;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

@AnalyzeClasses(packages = "br.com.itau.balance.consumer", importOptions = ImportOption.DoNotIncludeTests.class)
class ConsumerArchitectureTest {
    @ArchTest
    static final ArchRule listener_fala_com_portas_nao_com_adapters_de_saida = noClasses()
            .that().resideInAPackage("..adapter.in..")
            .should().dependOnClassesThat().resideInAnyPackage("..adapter.out..")
            .because("um adapter de entrada traduz para portas; quem escolhe a tecnologia de saida e o wiring");
}
