-- O aviso de papel novo que já saiu (AD-31), um por linha do histórico. O histórico só cresce, então a marca do envio
-- fica aqui: um evento tratado de novo não envia outra mensagem.
CREATE TABLE accounts.role_notices (
    -- Com cascade: quando o histórico de uma conta for apagado (AD-19), a marca não tem mais o que dizer.
    role_history_id uuid PRIMARY KEY REFERENCES accounts.role_history (id) ON DELETE CASCADE,
    -- A hora do Clock da aplicação, depois de o servidor de e-mail aceitar a mensagem.
    sent_at timestamptz NOT NULL
);
