-- Quando saiu o aviso "Sua senha foi trocada" (AD-31). Nulo se o pedido não trocou a senha ou o aviso ainda não saiu:
-- um evento tratado de novo não envia outra mensagem. A hora da troca, que a mensagem mostra, é used_at.
ALTER TABLE accounts.password_reset_requests ADD COLUMN change_notice_sent_at timestamptz;
