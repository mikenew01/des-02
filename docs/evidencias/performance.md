# Evidencia do gate de desempenho

- Data: 2026-08-17
- Escopo: caminho de `UPSERT` condicional em lote contra PostgreSQL real
- Resultado: aprovado

## Comando

```bash
cd consumer
mvn -B -ntp verify -Pperformance \
  -Dit.test=UpsertThroughputPerfIT \
  -Dperf.minThroughput=2000
```

## Resultado observado

| Medida | Valor |
|---|---:|
| Mensagens exercitadas | 299.868 |
| Contas distintas persistidas | 10.000 |
| Lote | 10 |
| Escritores concorrentes | 16 |
| Conexoes no pool | 20 |
| Limite de aprovacao | 2.000 msg/s |
| Throughput observado | **22.111 msg/s** |
| Tempo do trecho medido | 13,56 s |

Eu executei o teste com Testcontainers, PostgreSQL 16.15 e 10 CPUs disponiveis ao processo. O valor
mede o gargalo de persistencia e comprova margem local sobre o pico especificado. O GitHub Actions
repete o gate e falha quando o resultado fica abaixo de 2.000 msg/s.

Essa evidencia nao substitui um ensaio distribuido no ambiente AWS: rede, SQS, limites da conta,
RDS escolhido e autoscaling precisam ser medidos antes de definir a capacidade final de producao.
