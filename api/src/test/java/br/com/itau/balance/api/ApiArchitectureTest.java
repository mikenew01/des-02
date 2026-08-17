package br.com.itau.balance.api;

import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaModifier;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchCondition;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.ConditionEvents;
import com.tngtech.archunit.lang.SimpleConditionEvent;

import org.springframework.http.ProblemDetail;

import static com.tngtech.archunit.core.domain.JavaCall.Predicates.target;
import static com.tngtech.archunit.core.domain.JavaClass.Predicates.type;
import static com.tngtech.archunit.core.domain.properties.HasOwner.Predicates.With.owner;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.fields;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.library.Architectures.layeredArchitecture;

@AnalyzeClasses(packages = "br.com.itau.balance.api", importOptions = ImportOption.DoNotIncludeTests.class)
class ApiArchitectureTest {
    @ArchTest
    static final ArchRule controller_nao_fala_direto_com_o_repositorio = noClasses()
            .that().resideInAPackage("..controller..")
            .should().dependOnClassesThat().resideInAnyPackage("..repository..")
            .because("o controller decide apenas status HTTP; acesso a dados passa pelo service");

    @ArchTest
    static final ArchRule nucleo_nao_conhece_http = noClasses()
            .that().resideInAnyPackage("..repository..", "..service..", "..model..")
            .should().dependOnClassesThat().resideInAnyPackage(
                    "org.springframework.web..", "jakarta.servlet..", "..controller..", "..dto..")
            .because("service e repository nao decidem status nem formato de resposta");

    @ArchTest
    static final ArchRule model_nao_conhece_framework = noClasses()
            .that().resideInAPackage("..model..")
            .should().dependOnClassesThat().resideInAnyPackage(
                    "org.springframework..", "com.fasterxml.jackson..", "io.swagger..", "java.sql..")
            .because("a projecao da tabela e um record simples: sem anotacao de persistencia nem de serializacao");

    @ArchTest
    static final ArchRule camadas_do_mvc = layeredArchitecture()
            .consideringOnlyDependenciesInLayers()
            .layer("Controller").definedBy("..controller..")
            .layer("Mapper").definedBy("..mapper..")
            .layer("Service").definedBy("..service..")
            .layer("Repository").definedBy("..repository..")
            .whereLayer("Controller").mayNotBeAccessedByAnyLayer()
            .whereLayer("Service").mayOnlyBeAccessedByLayers("Controller")
            .whereLayer("Repository").mayOnlyBeAccessedByLayers("Service")
            .whereLayer("Mapper").mayOnlyBeAccessedByLayers("Controller");

    @ArchTest
    static final ArchRule servico_depende_de_abstracao_nao_de_jdbc = noClasses()
            .that().resideInAPackage("..service..")
            .should().dependOnClassesThat().haveSimpleNameStartingWith("Jdbc")
            .because("o service depende da porta BalanceReader, nao da implementacao JDBC (DIP)");

    @ArchTest
    static final ArchRule servico_nao_conhece_jdbc_do_spring = noClasses()
            .that().resideInAPackage("..service..")
            .should().dependOnClassesThat().resideInAnyPackage("org.springframework.jdbc..", "java.sql..")
            .because("acesso a dados esta atras de uma abstracao; o service nao sabe qual e a tecnologia");

    @ArchTest
    static final ArchRule nenhum_campo_de_instancia_mutavel = fields()
            .that().areDeclaredInClassesThat().resideInAPackage("br.com.itau.balance.api..")
            .and().areNotStatic()
            .should().beFinal()
            .because("estado mutavel em bean compartilhado por requisicoes concorrentes e corrida silenciosa");

    @ArchTest
    static final ArchRule dados_sao_records = classes()
            .that().resideInAnyPackage("..dto..", "..model..")
            .and().areNotNestedClasses()
            .should().beRecords()
            .because("DTO e projecao carregam dados: record garante imutabilidade e equals por valor");

    @ArchTest
    static final ArchRule componentes_sao_final = classes()
            .that().resideInAnyPackage("..controller..", "..service..", "..repository..", "..mapper..", "..i18n..")
            .and().areNotInterfaces()
            .and().areNotNestedClasses()
            .should(seremFinais())
            .because("componente nao e ponto de extensao por heranca: a extensao aqui e por composicao");

    @ArchTest
    static final ArchRule excecoes_vivem_em_um_lugar_so = classes()
            .that().areAssignableTo(Throwable.class)
            .and().resideInAPackage("br.com.itau.balance.api..")
            .should().resideInAPackage("..exception..")
            .because("excecao espalhada por pacote esconde o catalogo de erros da API");

    @ArchTest
    static final ArchRule ninguem_monta_resposta_de_erro_a_mao = noClasses()
            .that().resideOutsideOfPackage("..exception..")
            .should().callMethodWhere(target(owner(type(ProblemDetail.class))))
            .because("montar ProblemDetail fora do handler contornaria o Spring e o i18n");

    @ArchTest
    static final ArchRule ninguem_resolve_mensagem_sem_a_fachada = noClasses()
            .that().resideOutsideOfPackages("..i18n..", "..config..")
            .should().dependOnClassesThat().haveFullyQualifiedName("org.springframework.context.MessageSource")
            .because("texto passa pela fachada Messages, que separa o idioma do cliente do idioma do log");

    @ArchTest
    static final ArchRule api_nao_alcanca_o_consumer = noClasses()
            .that().resideInAPackage("br.com.itau.balance.api..")
            .should().dependOnClassesThat().resideInAPackage("br.com.itau.balance.consumer..")
            .because("os dois projetos sao independentes: o contrato entre eles e a tabela, nao codigo");

    private static ArchCondition<JavaClass> seremFinais() {
        return new ArchCondition<>("ser final") {
            @Override
            public void check(JavaClass item, ConditionEvents events) {
                var isFinal = item.getModifiers().contains(JavaModifier.FINAL);
                events.add(new SimpleConditionEvent(item, isFinal,
                        "%s %s final".formatted(item.getName(), isFinal ? "e" : "NAO e")));
            }
        };
    }
}
