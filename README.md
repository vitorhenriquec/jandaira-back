# jandaira-back

API da Jandaira, plataforma educacional sem fins lucrativos. Iniciativa independente, sem vínculo com o governo.

Kotlin, Quarkus 4 e Java 25. Você só precisa do Docker.

## Rodar

Para a API, suba antes os serviços, na pasta `../jandaira-infra`, com `./scripts/iniciar.sh`. Rode-o de novo depois de atualizar `jandaira-infra`: ele cria os segredos que faltarem, e sem eles a API não liga.

```sh
docker compose up -d --build --wait   # API, que também é o worker, em http://localhost:8081
docker compose run --rm tests         # testes, sem precisar de jandaira-infra
docker compose run --rm tests ./gradlew test --no-daemon --tests 'jandaira.accounts.domain.*'  # só uma parte
docker compose down                   # desliga a API
```

Os testes sobem os próprios serviços em containers, com [Testcontainers](https://testcontainers.com), e os apagam no fim. Não tocam no banco de desenvolvimento. Para isso, o container dos testes controla o Docker da máquina.

Cada proposta para `develop` ou `main` roda os mesmos testes no GitHub.

- Saúde: `http://localhost:8081/q/health/ready`
- Contrato da API: `http://localhost:8081/q/openapi`

### Chamar a API

Todo envio (`POST`, `PUT`, `PATCH`, `DELETE`) precisa do cabeçalho `X-Jandaira-Request`, com qualquer valor. É a proteção CSRF: sem ele, a resposta é 403.

```sh
curl -i http://localhost:8081/api/v1/accounts -H 'X-Jandaira-Request: 1' -H 'Content-Type: application/json' \
  -d '{"name":"Ana","email":"ana@exemplo.com","password":"Bola#73fim"}'

# entra na mesma conta
curl -i http://localhost:8081/api/v1/session -H 'X-Jandaira-Request: 1' -H 'Content-Type: application/json' \
  -d '{"email":"ana@exemplo.com","password":"Bola#73fim"}'
```

Todo erro vem em `application/problem+json`. Em `errors`, `field` diz o campo e `code`, o motivo, como `MISSING_UPPERCASE`. Ao entrar, e-mail ou senha que não confere é sempre o mesmo 401, que não diz se o e-mail tem conta.

Depois de 5 erros em 15 minutos com o mesmo e-mail na mesma rede, ou de 100 na mesma rede, entrar responde 429 por 15 minutos, mesmo com a senha certa. `Retry-After` diz quantos segundos faltam. As contagens ficam no PostgreSQL, com e-mail e rede só como HMAC, por 24 horas (veja [O que é apagado](#o-que-é-apagado)). O README de `jandaira-web` ensina a apagá-las na sua máquina.

Criar conta também tem limite por rede. A recusa é 429, com `Retry-After` em segundos e `limit`, que diz qual limite barrou. Se os dois barram, vale a espera maior. A resposta é a mesma para e-mail com e sem conta, nada é criado, e a conta já aberta continua.

| `limit` | Limite | Espera |
|---|---|---|
| `ACCOUNTS` | 60 contas criadas em 1 hora | O que falta para a mais antiga das 60 completar a hora |
| `USED_EMAILS` | 20 respostas 409, "já existe uma conta", em 15 minutos | 15 minutos a partir da vigésima |

Campo fora da regra (422) é apontado antes de olhar o limite e não conta, e a recusa por limite também não. Cada conta criada ou resposta 409 é uma linha em `accounts.counted_sign_ups`, com a rede só como HMAC e sem ligação com a conta: apagar a conta não libera o limite. `ConcludeSignUp` conta e grava sob a trava da rede, a mesma de "Entrar".

Com 100 senhas erradas seguidas na mesma conta, de qualquer rede e sem prazo, a senha dela deixa de valer: a certa passa a receber a mesma resposta da errada, e nada avisa a diferença. As sessões abertas continuam. A pessoa volta com uma senha nova, por [Esqueci a senha](#esqueci-a-senha). A contagem fica na conta, em `accounts.accounts.failed_password_checks`, separada dos registros de tentativas, que a limpeza apaga: apagá-los não a muda. Só a senha certa antes do centésimo erro e a troca da senha a zeram. O que o limite de espera recusa com 429 não soma nem zera.

O endereço de quem pede vem de `X-Forwarded-For`, que a API só aceita do Caddy. Se o nome dele na rede não for `caddy`, diga qual é em `JANDAIRA_PROXY`.

O cookie da sessão é `Secure`. No navegador, use a Jandaira por HTTPS, como explica o README de `jandaira-web`.

### Worker e e-mails

No piloto, a API e o worker são um processo só, no limite de 512 MB, para tudo caber na VPS de 2 GB com folga (AD-36). A API grava cada evento na outbox do PostgreSQL, na mesma transação da mudança. O worker, no mesmo processo, lê a outbox a cada segundo e trata cada evento com o tratador do módulo dono dele. Para separar os dois, suba outra cópia da imagem e ligue a API com `JANDAIRA_WORKER=false`: ela passa a só gravar, e a outra cópia trata os eventos.

Ao criar uma conta pelo formulário, o worker envia a mensagem de confirmação. Na sua máquina, ela chega ao Mailpit de `jandaira-infra`, em `http://127.0.0.1:8025`, que não entrega nada a ninguém. Para isso, suba `jandaira-infra` com `./scripts/iniciar.sh dev`. Se o envio falha, o worker tenta de novo, com espera de 1 s que dobra a cada falha até 5 minutos, sem desistir. Um evento tratado duas vezes não envia outro e-mail: o worker confere no PostgreSQL. Se o worker cair logo depois de enviar, antes de marcar o envio, a mensagem pode sair de novo, com um link novo, que invalida o anterior.

O link da mensagem leva a `JANDAIRA_ENDERECO_PUBLICO`, por padrão `https://jandaira.localhost:8443`, com o código depois do `#`. O banco guarda só o resumo SHA-256 do código e o prazo de 7 dias, contados do envio. O remetente muda em `JANDAIRA_EMAIL_REMETENTE`.

### O que é apagado

O worker apaga o que venceu ao ligar e, depois, a cada hora (`jandaira.worker.cleanup-every`). Com `JANDAIRA_WORKER=false` ou em um comando no servidor, nada é apagado. O prazo é "mais de": o que tem exatamente 24 horas fica até a rodada seguinte.

| O quê | Sai depois de |
|---|---|
| Entradas erradas (`failed_sign_ins`) e cadastros contados (`counted_sign_ups`) | 24 horas |
| Pedidos da mensagem de confirmação (`confirmation_requests`) | 24 horas |
| Pedidos de código (`password_reset_requests`) | 24 horas. Se o aviso "Sua senha foi trocada" ainda não saiu, só os HMACs saem, e o pedido espera o envio |
| Sessões (`sessions`) | 7 dias sem nenhum pedido com ela |
| Eventos tratados (`events.outbox`) | 14 dias desde que foram tratados |

`sessions.last_used_at` guarda o último uso com até 1 hora de atraso: a API o anota no máximo uma vez por hora, para não gravar a cada pedido. Por isso, a limpeza só apaga a sessão 7 dias e 1 hora depois da anotação. As sessões de antes da V18 contam o prazo a partir da migração.

A limpeza nunca apaga evento não tratado, links de confirmação, a contagem de senhas erradas seguidas da conta (`failed_password_checks`), o histórico de papéis nem `role_notices`.

Cada módulo tem as suas limpezas, que implementam `Cleanup`, em `adapters`. Elas tomam as linhas em lotes, com `FOR UPDATE SKIP LOCKED`: nunca esperam por quem está usando a Jandaira, e a linha travada sai na rodada seguinte. Uma limpeza que falha não para as outras e volta na hora seguinte. O worker registra no log só o tipo do dado, a quantidade e o tipo do erro. Se o banco recusa, o Hibernate registra também a mensagem do PostgreSQL, como em qualquer pedido, sem os valores da linha (`logServerErrorDetail=false`).

### Esqueci a senha

São três pedidos, com e-mail, código e senha só no corpo:

```sh
# pede o código: 202, com ou sem conta para o e-mail
curl -i http://localhost:8081/api/v1/password-reset/requests -H 'X-Jandaira-Request: 1' \
  -H 'Content-Type: application/json' -d '{"email":"ana@exemplo.com"}'

# confere o código da mensagem "Código para trocar sua senha" (no Mailpit): 204 e o cookie da permissão
curl -i -c permissao.txt http://localhost:8081/api/v1/password-reset/code -H 'X-Jandaira-Request: 1' \
  -H 'Content-Type: application/json' -d '{"email":"ana@exemplo.com","code":"482913"}'

# troca a senha com a permissão: 204, e a conta fecha em todos os aparelhos
curl -i -b permissao.txt http://localhost:8081/api/v1/password-reset/password -H 'X-Jandaira-Request: 1' \
  -H 'Content-Type: application/json' -d '{"password":"Nuvem#82kt"}'
```

O worker sorteia o código na hora do envio. O banco guarda só o HMAC dele, ligado ao e-mail, com a chave `contas.chave-hmac-codigo`, que `jandaira-infra` cria no OpenBao. O código vale 15 minutos desde o envio, uma vez, e só o último enviado vale. Pedido sem conta, ou que o worker pega 15 minutos depois, não envia nada. O código certo dá, no cookie `__Host-jandaira-password-reset`, 15 minutos para trocar a senha.

| Resposta ao código | Quando |
|---|---|
| 204 | O código vale: enviado há menos de 15 minutos, sem uso nem troca, com até 4 erros |
| 400 | Sem espaços e traços, o código não tem 6 caracteres. Não conta como erro |
| 422, com `remainingAttempts` | Código errado, do primeiro ao quarto erro: diz quantas tentativas restam, de 4 a 1 |
| 410 | Do quinto erro em diante, mesmo com o código certo; código vencido, usado ou trocado; ou e-mail sem nenhum pedido |

Enquanto a mensagem nova não sai, um erro conta também para o código anterior, que ainda vale. Os erros não tiram a permissão de quem já acertou o código.

Os pedidos de código têm limite, igual com e sem conta. A recusa é 429, com `Retry-After` em segundos e `limit`, que diz qual limite barrou. Se mais de um barra, vale a espera maior. O pedido recusado não conta e não muda o código atual.

| `limit` | Limite |
|---|---|
| `MINUTE` | 1 pedido por minuto para o mesmo e-mail |
| `EMAIL` | 5 por hora ou 10 por dia para o mesmo e-mail |
| `NETWORK` | 60 por hora na mesma rede, com qualquer e-mail |

A contagem são as próprias linhas de `accounts.password_reset_requests`, com e-mail e rede só como HMAC. Por isso, a limpeza só apaga o pedido com mais de 24 horas, que já não conta em nenhum limite. Pedir, conferir, marcar o envio e trocar a senha usam a mesma trava por e-mail, para nenhum código passar de 5 erros.

A troca grava, na mesma transação, o evento do aviso "Sua senha foi trocada", que leva só o pedido e a conta. O worker envia a mensagem uma vez por troca, mesmo atrasada, e anota em `change_notice_sent_at`, no próprio pedido. A mensagem traz a hora da troca, `used_at`, e não a do envio. Enquanto o aviso não sai, a limpeza mantém o pedido, com `used_at` e sem `change_notice_sent_at`, de qualquer idade; depois de 24 horas, tira dele só os HMACs. Conta apagada leva os pedidos junto, e o aviso não sai.

A data sai no fuso de `jandaira.zone`, `America/Sao_Paulo`, em `application.properties`. É o único fuso da aplicação para textos de e-mail e regras de dia e mês, injetado como `ZoneId` ao lado do `Clock`. O banco e a JVM continuam em UTC.

### Primeiro administrador

O papel de Administrador nasce de um comando no servidor. Os seguintes são dados por quem já administra, pela tela (veja [Papel de uma conta](#papel-de-uma-conta)). Ele roda no serviço `grant-administrator`, com a mesma imagem e os mesmos segredos da API, mas sem o worker e com 256 MB. A conta precisa existir e ter o e-mail confirmado:

```sh
docker compose run --rm -T grant-administrator <e-mail>
```

| Saída | Quando |
|---|---|
| 0 | A conta ganhou o papel, ou já o tinha. Nos dois casos, a mensagem diz qual |
| 1 | Falha inesperada, como banco ou OpenBao fora do ar. Nada muda |
| 2 | Falta o e-mail. A mensagem mostra o uso |
| 3 | Recusado: nenhuma conta tem o e-mail, ou ela ainda não o confirmou. Nada muda |

O comando nunca pede senha, e nem a mensagem nem os logs mostram o e-mail. A troca vale no pedido seguinte da pessoa, sem ela entrar de novo: a API lê o papel no banco a cada pedido. O histórico `accounts.role_history` guarda o papel antes e depois, a hora e o nome do comando, como "Sistema". O usuário do banco da API não altera nem apaga essas linhas.

O serviço `grant-administrator` não publica portas nem tem o nome `jandaira-back` na rede, então o Caddy nunca chega a ele. Ele só sobe com `docker compose run`, nunca com `up`. Com argumentos, a aplicação nunca trata eventos da outbox, mesmo com `JANDAIRA_WORKER=true`: quem envia e-mails é só a `api`.

Enquanto o comando roda, a soma dos `mem_limit` chega a 1.536 MB, o teto do AD-36: 1.280 MB da produção mais os 256 MB do comando, só por alguns segundos. Não rode dois comandos ao mesmo tempo no servidor.

Um banco local que já aplicou a antiga `V8__account_roles` (a 1.4 antes de 2026-12-17) não passa na validação do Flyway: a V8 agora é a da outbox, e o papel veio para a V9. Recrie o banco de `jandaira-infra` antes de subir a API.

### Lista de usuários

`GET /api/v1/accounts` é só do administrador. Sem conta aberta, responde 401; a conta sem o papel recebe 404, como se a lista não existisse, e a recusa vem antes de olhar os parâmetros.

| Parâmetro | Valores | Padrão |
|---|---|---|
| `search` | Partes do nome ou do e-mail, até 254 caracteres. A conta precisa ter todas, sem diferença de acento ou maiúscula | Sem busca |
| `role` | `REVIEWER` ou `ADMINISTRATOR` | Todas as contas |
| `sort` | `NAME_ASC`, `NAME_DESC`, `NEWEST` ou `OLDEST` | `NAME_ASC` |
| `page` | A partir de 0. Além da última, `items` vem vazio, com o `total` certo | 0 |
| `size` | De 1 a 100 | 20 |

A resposta traz `items`, com identificador, nome, e-mail, papel e se o e-mail foi confirmado, e `total`. Valor não previsto é 400, sem repetir o valor.

A busca e a ordem por nome usam `common.search_text(text)`, no PostgreSQL, com a extensão `unaccent`. As próximas listas usam a mesma função (AD-3).

**O termo buscado não vai a nenhum log**, porque pode ser nome ou e-mail de alguém: nem o da API, nem o do PostgreSQL, nem o do Caddy, e também quando o pedido falha. `AccountsLogTest` confere os dois primeiros, e `scripts/verificar.sh` de `jandaira-infra`, o do Caddy. Nunca ponha o endereço completo do pedido em uma mensagem de log.

### Papel de uma conta

Os dois pedidos são só do administrador, com as mesmas recusas da lista: 401 sem conta aberta e 404 sem o papel, antes de olhar o resto.

| Pedido | O que faz |
| --- | --- |
| `GET /api/v1/accounts/{id}` | Traz nome, e-mail, papel, se o e-mail foi confirmado, `lastRoleChange`, a última mudança de papel, ou nulo, e `onlyAdministrator`, verdadeiro se ninguém mais tem o papel de Administrador |
| `PUT /api/v1/accounts/{id}/role` | Recebe `role`, que é `"REVIEWER"`, `"ADMINISTRATOR"` ou `null`, o `lastRoleChange` lido e, quando a mudança dá ou retira o papel de Administrador, `password`, a senha de quem pede. Responde com a conta já mudada |

`role` e `lastRoleChange` são obrigatórios: só o `null` escrito vale como "sem papel" ou "nunca mudou". Campo ausente ou valor não previsto é 400, sem repetir o valor. Conta inexistente é 404.

| Recusa | Quando |
| --- | --- |
| 409 | O papel mudou depois de `lastRoleChange`. Vem antes da senha, que nem é conferida |
| 422, `password` com `REQUIRED` ou `WRONG` | A senha de quem pede falta ou não confere |
| 422, `role` com `LAST_ADMINISTRATOR` | A conta é a única com o papel de Administrador |
| 422, sem `errors` | A conta não confirmou o e-mail, então não ganha papel |
| 429, com `Retry-After` | Muitas senhas erradas. Vale também para a senha certa |

Em todas elas nada muda, e a sessão continua aberta. Repetir o mesmo pedido dá a mesma resposta, sem mudar de novo. Desfazer, na tela, só existe entre sem papel e Revisor, e é outro `PUT`, com o papel de antes.

**A senha se confere em um lugar só**, `CountPasswordCheck`, para "Entrar" e para esta tela: os erros das duas somam nas mesmas contagens, por e-mail, por rede e por conta. `ConfirmPassword` grava o erro em uma transação própria, antes da mudança, para ele contar mesmo que nada mude. A senha vai só no corpo do pedido e não aparece em log, histórico, evento nem resposta.

O papel, a linha em `accounts.role_history`, com a conta do administrador, e o evento do e-mail valem juntos, ou nenhum. Quem troca um papel trava a conta já na leitura (`Accounts.lock`), também no comando do primeiro administrador. Quando o papel de Administrador está na mudança, uma consulta só trava a conta e todas as de administrador, em ordem (`Accounts.lockWithAdministrators`): assim, dois administradores que saem ao mesmo tempo nunca deixam a Jandaira sem nenhum.

O worker avisa por e-mail quem ganhou um papel, de Revisor ou de Administrador, uma vez, e anota em `accounts.role_notices`. Se o papel mudou de novo antes de a mensagem sair, ela não sai. Quem fica sem papel não recebe e-mail, e o comando do primeiro administrador também não envia nenhum.

### Memória e o que fica fora do MVP

No MVP e no piloto, back, infra e web rodam juntos numa VPS de 2 GB de RAM, com folga: a soma dos `mem_limit` dos containers de produção dos três repositórios é no máximo 1.536 MB (AD-36). Antes de acrescentar um serviço ou aumentar um limite, confira a soma.

Quando a VPS ainda tinha 1 GB, saíram em 2026-12-17 o OpenSearch, o RustFS, o NATS e o worker em container próprio. Eles só voltam depois do MVP e do piloto com as professoras, e só se a medição do piloto pedir. Cada um volta por um adapter novo atrás da mesma porta da `application`, sem mexer no domínio: a busca (AD-3), a porta `AttachmentStorage` dos anexos (AD-8) e os tratadores de eventos (AD-34).

## Organização

Cada módulo fica em `src/main/kotlin/jandaira/<módulo>` e tem o próprio esquema no PostgreSQL. O pacote `http` traz o que é comum a todos: o formato dos erros e a proteção CSRF. O pacote `worker` diz se a aplicação roda como worker e chama as limpezas do que venceu. O esquema `common` guarda só o que todos os módulos compartilham, como as funções `common.set_updated_at()`, que grava o carimbo `updated_at`, e `common.search_text(text)`, que tira acento e maiúscula para a busca.

| Módulo | É dono de |
|---|---|
| `lessons` | Aula, versões, plano B e adaptação com crédito |
| `catalog` | Publicação e busca |
| `learningobjects` | Objetos de aprendizagem digitais e analógicos |
| `attachments` | Anexos |
| `accounts` | Professor, sessão e dados pessoais |
| `events` | Outbox e o worker que trata os eventos dela |

## Como escrevemos código

Arquitetura limpa: a dependência aponta sempre para dentro.

```text
adapters  ->  application  ->  domain
```

| Camada | O que mora nela | O que pode conhecer |
|---|---|---|
| `domain` | Entidades, objetos de valor e regras, com os nomes que os professores usam (DDD) | Só Kotlin e Java |
| `application` | Casos de uso e portas, que são interfaces. É a única parte que outro módulo pode usar | O domínio e anotações de injeção e transação |
| `adapters` | API web, banco e e-mail. Implementam as portas (Adapter) | Tudo acima e as bibliotecas |

`ArchitectureTest` reprova quem desrespeita essas camadas. O resto se confere na revisão:

- **OOP e DDD:** a regra fica no objeto que tem os dados. A `Lesson` se publica; ninguém muda o estado dela por fora.
- **SOLID:** um motivo para mudar por classe, interfaces pequenas e caso de uso que depende da porta, não da tecnologia.
- **Strategy:** só quando houver duas formas reais de fazer a mesma coisa. Hoje não há nenhuma.
- **Banco:** pelo Hibernate ORM com Panache, com as entidades só em `adapters`. O Flyway é o único dono das tabelas, e o Hibernate só confere se elas batem com as entidades. SQL nativo só onde o ORM não alcança, como a trava de `AttemptLock`, que segura as contagens das entradas erradas, dos cadastros, dos pedidos da mensagem de confirmação e dos pedidos e erros do código de troca de senha.
- **KISS e YAGNI:** nada de classe, camada ou opção para um futuro imaginado.
- **DRY:** não repetir uma regra de negócio. Código parecido em módulos diferentes pode continuar separado, se muda por motivos diferentes.

Classes, métodos, atributos, tabelas e testes têm nome em inglês. Textos, comentários e documentos ficam em português.

Quando os princípios brigarem, vence o código mais simples que respeita as camadas.

## Segredos

A aplicação lê as senhas do OpenBao, como a do banco, `banco.senha`. `jandaira-infra` cria o acesso deles, só de leitura. Não há senha neste repositório.

## Licença

[Creative Commons Atribuição-CompartilhaIgual 4.0 Internacional (CC BY-SA 4.0)](LICENSE).
