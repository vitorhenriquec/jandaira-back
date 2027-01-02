-- Só nos testes da limpeza: uma linha vencida de cada tipo, que já existe quando a aplicação liga. Os testes da API
-- começam em 2026-12-14 (ManualClock); 'vencida' marca as linhas.
INSERT INTO accounts.failed_sign_ins (network_hmac, email_hmac, failed_at) VALUES ('vencida', 'vencida', '2026-11-01Z');
INSERT INTO accounts.counted_sign_ups (network_hmac, outcome, counted_at) VALUES ('vencida', 'CREATED', '2026-11-01Z');
INSERT INTO accounts.confirmation_requests (email_hmac, requested_at) VALUES ('vencida', '2026-11-01Z');
-- O segundo espera o aviso da troca: ele fica, sem os HMACs.
INSERT INTO accounts.password_reset_requests (email_hmac, network_hmac, code_hmac, requested_at, used_at) VALUES
    ('vencida', 'vencida', 'vencida', '2026-11-01Z', NULL),
    ('vencida', 'vencida', 'vencida', '2026-11-01Z', '2026-11-01Z');
INSERT INTO accounts.accounts (name, email, password_hash) VALUES ('Vencida', 'vencida@exemplo.com', 'x');
INSERT INTO accounts.sessions (token_hash, account_id, last_used_at)
    SELECT 'vencida', id, '2026-11-01Z' FROM accounts.accounts WHERE email = 'vencida@exemplo.com';
INSERT INTO events.outbox (type, item_id, actor_id, handled_at) VALUES ('test.expired', uuidv7(), uuidv7(), '2026-11-01Z');
