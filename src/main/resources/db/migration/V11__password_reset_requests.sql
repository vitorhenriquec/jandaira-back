-- Um pedido por "Enviar o código" (AD-31), com ou sem conta para o e-mail: os dois casos gravam igual.
-- O e-mail só existe aqui como HMAC, com a chave das contagens; o código, como HMAC com chave própria, preso ao e-mail.
CREATE TABLE accounts.password_reset_requests (
    id uuid PRIMARY KEY DEFAULT uuidv7(),
    email_hmac bytea NOT NULL,
    -- Nulo quando o e-mail não tem conta: o worker descarta o pedido sem enviar nada.
    account_id uuid REFERENCES accounts.accounts (id) ON DELETE CASCADE,
    requested_at timestamptz NOT NULL,
    -- Gravado pelo worker ao sortear o código, antes do envio. O código em si nunca é gravado.
    code_hmac bytea,
    -- Nulo até o servidor de e-mail aceitar a mensagem; o código vale 15 minutos a partir daqui.
    sent_at timestamptz,
    -- O worker não enviou: sem conta, ou 15 minutos depois do pedido.
    discarded_at timestamptz,
    -- Outro código do mesmo e-mail saiu depois deste, ou a senha foi trocada: este não vale mais.
    replaced_at timestamptz,
    -- A senha foi trocada com este pedido: ele vale uma vez só.
    used_at timestamptz,
    -- SHA-256 da permissão de troca, que vai num cookie próprio depois do código certo, e o prazo dela.
    permission_hash bytea UNIQUE,
    permission_expires_at timestamptz
);

CREATE INDEX password_reset_requests_code ON accounts.password_reset_requests (email_hmac, code_hmac);
CREATE INDEX password_reset_requests_email ON accounts.password_reset_requests (email_hmac);
