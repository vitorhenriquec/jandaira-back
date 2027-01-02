-- Eventos que a API grava na mesma transação da mudança (AD-3, AD-34). Só o worker os publica no NATS.
-- O evento leva só o tipo, o item e a conta que fez a mudança: nada de nome, e-mail ou texto.
CREATE SCHEMA events;

CREATE TABLE events.outbox (
    -- UUIDv7, que segue a ordem do tempo. É também o Nats-Msg-Id da publicação.
    id uuid PRIMARY KEY DEFAULT uuidv7(),
    type text NOT NULL,
    item_id uuid NOT NULL,
    actor_id uuid NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    -- Nulo até o JetStream confirmar o recebimento.
    published_at timestamptz
);

CREATE INDEX outbox_pending ON events.outbox (id) WHERE published_at IS NULL;

-- Um link por conta: gravar um novo apaga o anterior (AD-31).
CREATE TABLE accounts.email_confirmations (
    account_id uuid PRIMARY KEY REFERENCES accounts.accounts (id) ON DELETE CASCADE,
    -- Evento que pediu esta mensagem. Um evento repetido ou mais velho não envia outra.
    event_id uuid NOT NULL,
    -- SHA-256 do código que vai no link. O código em si nunca é gravado.
    token_hash bytea NOT NULL,
    -- Nulos até o servidor de e-mail aceitar a mensagem; o prazo conta do envio.
    sent_at timestamptz,
    expires_at timestamptz
);
