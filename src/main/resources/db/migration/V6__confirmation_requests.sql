-- Uma linha por mensagem de confirmação pedida: a do cadastro e cada "Enviar a mensagem de novo" aceito (AD-31).
-- O e-mail só existe aqui como HMAC, com a mesma chave das entradas erradas.
CREATE TABLE accounts.confirmation_requests (
    id uuid PRIMARY KEY DEFAULT uuidv7(),
    email_hmac bytea NOT NULL,
    requested_at timestamptz NOT NULL
);

CREATE INDEX confirmation_requests_email ON accounts.confirmation_requests (email_hmac, requested_at DESC);
