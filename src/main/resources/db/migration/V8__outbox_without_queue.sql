-- Sem o NATS (AD-34), o worker trata cada evento direto da outbox, e a nova tentativa fica na própria linha.
ALTER TABLE events.outbox RENAME COLUMN published_at TO handled_at;
-- Quantas vezes o worker já tomou o evento. A espera até a próxima cresce com elas.
ALTER TABLE events.outbox ADD COLUMN attempts integer NOT NULL DEFAULT 0;
-- O evento só é tomado a partir daqui. Tomar adia para o fim do prazo de posse; falhar, para a nova tentativa.
-- É hora do banco, não regra de negócio: o relógio da aplicação não entra.
ALTER TABLE events.outbox ADD COLUMN next_attempt_at timestamptz NOT NULL DEFAULT now();

DROP INDEX events.outbox_pending;
CREATE INDEX outbox_pending ON events.outbox (next_attempt_at, id) WHERE handled_at IS NULL;
