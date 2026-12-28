-- Quando saiu o aviso "Sua senha foi trocada" (AD-31). Nulo se o pedido não trocou a senha ou o aviso ainda não saiu:
-- um evento tratado de novo não envia outra mensagem. A hora da troca, que a mensagem mostra, é used_at.
ALTER TABLE accounts.password_reset_requests ADD COLUMN change_notice_sent_at timestamptz;

-- As trocas de antes do aviso não têm evento, e nenhuma mensagem saiu: nelas, o valor só diz que não há o que enviar.
-- Nulas, pareceriam um aviso pendente para sempre, e a limpeza nunca as apagaria.
UPDATE accounts.password_reset_requests SET change_notice_sent_at = used_at WHERE used_at IS NOT NULL;
