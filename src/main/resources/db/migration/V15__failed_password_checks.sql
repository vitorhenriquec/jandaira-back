-- Quantas senhas erradas seguidas a conta já recebeu, de qualquer rede e sem prazo (AD-27): com 100, a senha deixa de
-- valer. Fica na conta, e não em failed_sign_ins, porque aqueles registros são apagados depois de 24 horas.
ALTER TABLE accounts.accounts ADD COLUMN failed_password_checks integer NOT NULL DEFAULT 0;
