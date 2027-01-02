-- Nulo até a pessoa tocar em "Sim, confirmar meu e-mail" (E01-REQ-15).
ALTER TABLE accounts.accounts ADD COLUMN email_confirmed_at timestamptz;

-- Nulo até o link ser usado. A linha fica: o event_id dela impede que a mensagem saia de novo (AD-31, AD-34).
ALTER TABLE accounts.email_confirmations ADD COLUMN used_at timestamptz;

-- A página do link procura pelo resumo do código, nunca pela conta.
CREATE UNIQUE INDEX email_confirmations_token_hash ON accounts.email_confirmations (token_hash);
