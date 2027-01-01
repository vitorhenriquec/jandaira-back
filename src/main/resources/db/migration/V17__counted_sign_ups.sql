-- Uma linha por conta criada ou resposta "já existe uma conta" (AD-27). A rede só existe aqui como HMAC, com chave do
-- OpenBao, e nada liga a linha à conta: apagar a conta não pode liberar o limite.
CREATE TABLE accounts.counted_sign_ups (
    id uuid PRIMARY KEY DEFAULT uuidv7(),
    network_hmac bytea NOT NULL,
    outcome text NOT NULL CHECK (outcome IN ('CREATED', 'EMAIL_ALREADY_USED')),
    counted_at timestamptz NOT NULL
);

CREATE INDEX counted_sign_ups_latest ON accounts.counted_sign_ups (network_hmac, outcome, counted_at DESC);
