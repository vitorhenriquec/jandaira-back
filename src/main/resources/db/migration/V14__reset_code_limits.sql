-- Quantos códigos errados o pedido já recebeu (AD-31): com 5, o código dele deixa de valer.
ALTER TABLE accounts.password_reset_requests ADD COLUMN failed_attempts integer NOT NULL DEFAULT 0;
-- A rede de onde veio o pedido, só como HMAC. Nula nos pedidos de antes deste limite.
ALTER TABLE accounts.password_reset_requests ADD COLUMN network_hmac bytea;

-- Os últimos pedidos do e-mail e da rede, que servem de contagem para os limites. O id é UUIDv7: a ordem é a do tempo.
CREATE INDEX password_reset_requests_latest ON accounts.password_reset_requests (email_hmac, id DESC);
CREATE INDEX password_reset_requests_network ON accounts.password_reset_requests (network_hmac, id DESC);
-- O índice novo começa pela mesma coluna e serve às mesmas buscas.
DROP INDEX accounts.password_reset_requests_email;
