# jandaira-back

API da Jandaira, plataforma educacional sem fins lucrativos. Iniciativa independente, sem vínculo com o governo.

Kotlin, Quarkus 4 e Java 25. Você só precisa do Docker.

## Rodar

Para a API, suba antes os serviços, na pasta `../jandaira-infra`, com `./scripts/iniciar.sh`.

```sh
docker compose up -d --build --wait   # API em http://localhost:8081
docker compose run --rm tests         # testes, sem precisar de jandaira-infra
docker compose down                   # desliga a API
```

Os testes sobem os próprios serviços em containers, com [Testcontainers](https://testcontainers.com), e os apagam no fim. Não tocam no banco de desenvolvimento. Para isso, o container dos testes controla o Docker da máquina.

Cada proposta para `develop` ou `main` roda os mesmos testes no GitHub.

- Saúde: `http://localhost:8081/q/health/ready`
- Contrato da API: `http://localhost:8081/q/openapi`

## Organização

Cada módulo fica em `src/main/kotlin/jandaira/<módulo>` e tem o próprio esquema no PostgreSQL.

| Módulo | É dono de |
|---|---|
| `lessons` | Aula, versões, plano B e adaptação com crédito |
| `catalog` | Publicação e busca |
| `learningobjects` | Objetos de aprendizagem digitais e analógicos |
| `attachments` | Anexos |
| `accounts` | Professor, sessão e dados pessoais |

## Como escrevemos código

Arquitetura limpa: a dependência aponta sempre para dentro.

```text
adapters  ->  application  ->  domain
```

| Camada | O que mora nela | O que pode conhecer |
|---|---|---|
| `domain` | Entidades, objetos de valor e regras, com os nomes que os professores usam (DDD) | Só Kotlin e Java |
| `application` | Casos de uso e portas, que são interfaces. É a única parte que outro módulo pode usar | O domínio e anotações de injeção e transação |
| `adapters` | API web, banco, OpenSearch e RustFS. Implementam as portas (Adapter) | Tudo acima e as bibliotecas |

`ArchitectureTest` reprova quem desrespeita essas camadas. O resto se confere na revisão:

- **OOP e DDD:** a regra fica no objeto que tem os dados. A `Lesson` se publica; ninguém muda o estado dela por fora.
- **SOLID:** um motivo para mudar por classe, interfaces pequenas e caso de uso que depende da porta, não da tecnologia.
- **Strategy:** só quando houver duas formas reais de fazer a mesma coisa. Exemplo previsto: buscar no OpenSearch ou, se ele cair, no PostgreSQL.
- **KISS e YAGNI:** nada de classe, camada ou opção para um futuro imaginado.
- **DRY:** não repetir uma regra de negócio. Código parecido em módulos diferentes pode continuar separado, se muda por motivos diferentes.

Classes, métodos, atributos, tabelas e testes têm nome em inglês. Textos, comentários e documentos ficam em português.

Quando os princípios brigarem, vence o código mais simples que respeita as camadas.

## Segredos

A API lê as senhas do OpenBao. `jandaira-infra` cria o acesso dela, só de leitura. Não há senha neste repositório.

## Licença

[Creative Commons Atribuição-CompartilhaIgual 4.0 Internacional (CC BY-SA 4.0)](LICENSE).
