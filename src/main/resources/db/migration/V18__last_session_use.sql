-- Quando a sessão foi usada, anotado no máximo uma vez por hora: o worker apaga a que ficou 7 dias sem pedido (AD-26).
-- As sessões que já existem contam o prazo a partir desta migração. O padrão fica: durante a troca de versão, a API
-- anterior ainda grava sessão sem esta coluna.
ALTER TABLE accounts.sessions ADD COLUMN last_used_at timestamptz NOT NULL DEFAULT now();

-- Nulo no pedido com mais de 24 horas que só continua aqui porque o aviso "Sua senha foi trocada" ainda não saiu (AD-27).
ALTER TABLE accounts.password_reset_requests ALTER COLUMN email_hmac DROP NOT NULL;
