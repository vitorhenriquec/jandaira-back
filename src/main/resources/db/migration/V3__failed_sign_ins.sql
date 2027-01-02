-- Uma linha por entrada errada. E-mail e rede só existem aqui como HMAC, com chave do OpenBao.
CREATE TABLE accounts.failed_sign_ins (
    id uuid PRIMARY KEY DEFAULT uuidv7(),
    network_hmac bytea NOT NULL,
    -- Fica nulo quando a pessoa entra: o erro deixa de contar para o e-mail e continua contando para a rede.
    email_hmac bytea,
    failed_at timestamptz NOT NULL
);

CREATE INDEX failed_sign_ins_network ON accounts.failed_sign_ins (network_hmac, failed_at DESC);
CREATE INDEX failed_sign_ins_email ON accounts.failed_sign_ins (email_hmac, network_hmac, failed_at DESC);
