package br.com.itau.balance.api.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Contact;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.info.License;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class OpenApiConfig {
    @Bean
    public OpenAPI balanceOpenApi() {
        return new OpenAPI().info(new Info()
                .title("API de Consulta de Saldo")
                .version("1.0.0")
                .description("""
                        Consulta do saldo vigente por conta.

                        Esta aplicacao e **somente leitura**. Quem escreve e o `balance-consumer`, um
                        projeto separado que consome a fila SQS `transacoes-financeiras-processadas` e
                        aplica last-write-wins pela ordem total `(transaction.timestamp,
                        transaction.id)` — o que torna a ingestao idempotente e tolerante a entrega
                        fora de ordem, propriedades exigidas por uma fila standard (at-least-once, sem
                        ordenacao garantida).

                        O contrato entre as duas aplicacoes e a tabela `account_balance`, cujo schema
                        pertence ao consumer.
                        """)
                .contact(new Contact().name("Desafio tecnico Itau Unibanco"))
                .license(new License().name("Uso restrito ao processo seletivo")));
    }
}
