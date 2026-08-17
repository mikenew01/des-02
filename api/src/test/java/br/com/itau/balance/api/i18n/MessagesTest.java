package br.com.itau.balance.api.i18n;

import br.com.itau.balance.api.config.MessagesConfig;
import br.com.itau.balance.api.exception.ProblemType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.context.NoSuchMessageException;
import org.springframework.context.i18n.LocaleContextHolder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.regex.Pattern;
import java.util.ArrayList;
import java.util.Properties;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MessagesTest {
    private static final Pattern LOG_COM_LITERAL =
            Pattern.compile("\\blog\\.(trace|debug|info|warn|error)\\(\\s*\"");

    private static final Path BUNDLE_PT = Path.of("src/main/resources/messages.properties");
    private static final Path BUNDLE_EN = Path.of("src/main/resources/messages_en.properties");

    private final Messages messages = new Messages(new MessagesConfig().messageSource());

    @ParameterizedTest
    @EnumSource(ProblemType.class)
    @DisplayName("todo problema do catalogo tem titulo e detalhe no bundle padrao")
    void everyProblemTypeHasMessages(ProblemType problemType) {
        assertThat(messages.forLog(problemType.titleMessageCode())).isNotBlank();
        assertThat(messages.forLog(problemType.detailMessageCode())).isNotBlank();
    }

    @Test
    @DisplayName("chave inexistente falha alto, em vez de devolver a propria chave ao cliente")
    void missingKeyFailsLoudly() {
        assertThatThrownBy(() -> messages.forLog("error.nao.existe"))
                .isInstanceOf(NoSuchMessageException.class);
    }

    @Test
    @DisplayName("texto do cliente segue o locale da requisicao")
    void clientTextFollowsRequestLocale() {
        try {
            LocaleContextHolder.setLocale(Locale.ENGLISH);
            assertThat(messages.forClient("error.account-not-found.title")).isEqualTo("Account not found");

            LocaleContextHolder.setLocale(Locale.forLanguageTag("pt-BR"));
            assertThat(messages.forClient("error.account-not-found.title")).isEqualTo("Conta nao encontrada");
        } finally {
            LocaleContextHolder.resetLocaleContext();
        }
    }

    @Test
    @DisplayName("texto de log NAO segue o locale da requisicao: grep e alerta precisam ser estaveis")
    void logTextIgnoresRequestLocale() {
        try {
            LocaleContextHolder.setLocale(Locale.ENGLISH);
            var comLocaleIngles = messages.forLog("error.account-not-found.title");

            LocaleContextHolder.setLocale(Locale.forLanguageTag("pt-BR"));
            var comLocalePortugues = messages.forLog("error.account-not-found.title");

            assertThat(comLocaleIngles).isEqualTo(comLocalePortugues);
        } finally {
            LocaleContextHolder.resetLocaleContext();
        }
    }

    @Test
    @DisplayName("mensagens com argumento sao formatadas, nao concatenadas")
    void messagesAreFormattedWithArguments() {
        assertThat(messages.forLog("log.balance.not-found", "conta-x"))
                .isEqualTo("Saldo nao encontrado. accountId=conta-x");
        assertThat(messages.forLog("log.dependency.unavailable", "/balances/x", "timeout"))
                .isEqualTo("Dependencia indisponivel ao atender /balances/x: timeout");
    }

    @Test
    @DisplayName("toda chave error.* do bundle padrao esta traduzida em en")
    void everyClientKeyIsTranslated() throws IOException {
        var padrao = load(BUNDLE_PT);
        var ingles = load(BUNDLE_EN);

        var faltando = padrao.stringPropertyNames().stream()
                .filter(key -> key.startsWith("error."))
                .filter(key -> !ingles.containsKey(key))
                .sorted()
                .toList();

        assertThat(faltando)
                .as("chaves de cliente sem traducao em messages_en.properties")
                .isEmpty();
    }

    @Test
    @DisplayName("chaves log.* NAO sao traduzidas — e isso e intencional, nao esquecimento")
    void logKeysAreDeliberatelyNotTranslated() throws IOException {
        var ingles = load(BUNDLE_EN);

        var traduzidas = ingles.stringPropertyNames().stream()
                .filter(key -> key.startsWith("log."))
                .sorted()
                .toList();

        assertThat(traduzidas)
                .as("log e lido pelo operador e resolvido em Locale.ROOT; traduzir quebra grep e alerta")
                .isEmpty();
    }

    @Test
    @DisplayName("o bundle en nao tem chave orfa (sobra de renomeacao)")
    void translationHasNoOrphanKeys() throws IOException {
        var padrao = load(BUNDLE_PT);
        var ingles = load(BUNDLE_EN);

        var orfas = ingles.stringPropertyNames().stream()
                .filter(key -> !padrao.containsKey(key))
                .sorted()
                .toList();

        assertThat(orfas).isEmpty();
    }

    @Test
    @DisplayName("nenhuma chave de log menciona valor de saldo")
    void logKeysNeverMentionBalanceValue() throws IOException {
        var padrao = load(BUNDLE_PT);

        var suspeitas = padrao.stringPropertyNames().stream()
                .filter(key -> key.startsWith("log."))
                .filter(key -> Stream.of("saldo=", "amount", "balance=", "valor=")
                        .anyMatch(termo -> padrao.getProperty(key).toLowerCase(Locale.ROOT).contains(termo)))
                .sorted()
                .toList();

        assertThat(suspeitas)
                .as("log costuma ser agregado e amplamente acessivel; saldo de cliente nao pertence a ele")
                .isEmpty();
    }

    @Test
    @DisplayName("nenhum log em main usa texto literal (tudo passa pelo bundle)")
    void noLogCallUsesLiteralText() throws IOException {
        var literais = new ArrayList<String>();
        try (var fontes = Files.walk(Path.of("src/main/java"))) {
            for (var fonte : fontes.filter(p -> p.toString().endsWith(".java")).toList()) {
                var linhas = Files.readAllLines(fonte);
                for (var i = 0; i < linhas.size(); i++) {
                    if (LOG_COM_LITERAL.matcher(linhas.get(i)).find()) {
                        literais.add(fonte.getFileName() + ":" + (i + 1) + " " + linhas.get(i).strip());
                    }
                }
            }
        }

        assertThat(literais)
                .as("texto de log fora do bundle escapa da padronizacao e do i18n")
                .isEmpty();
    }

    @Test
    @DisplayName("nenhuma chave log.* do bundle esta sem uso no codigo")
    void everyLogKeyIsUsed() throws IOException {
        var fontes = new StringBuilder();
        try (var arquivos = Files.walk(Path.of("src/main/java"))) {
            for (var fonte : arquivos.filter(p -> p.toString().endsWith(".java")).toList()) {
                fontes.append(Files.readString(fonte));
            }
        }
        var codigo = fontes.toString();

        var semUso = load(BUNDLE_PT).stringPropertyNames().stream()
                .filter(key -> key.startsWith("log."))
                .filter(key -> !codigo.contains('"' + key + '"'))
                .sorted()
                .toList();

        assertThat(semUso)
                .as("chave declarada e nunca usada e a pista de que alguem logou literal no lugar")
                .isEmpty();
    }

    private static Properties load(Path path) throws IOException {
        var properties = new Properties();
        try (var reader = Files.newBufferedReader(path)) {
            properties.load(reader);
        }
        return properties;
    }
}
