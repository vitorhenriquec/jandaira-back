-- A V9 tirou UPDATE do usuário da API no histórico, mas a conferência da chave estrangeira, ao apagar uma conta,
-- lê accounts.role_history com FOR KEY SHARE, que exige UPDATE. Sem ele, nenhuma conta podia ser apagada, nem as
-- sem histórico. O UPDATE volta, e um gatilho recusa a troca de qualquer linha: o histórico continua só crescendo
-- (AD-29). DELETE e TRUNCATE seguem revogados.
GRANT UPDATE ON accounts.role_history TO CURRENT_USER;

CREATE FUNCTION accounts.refuse_role_history_update() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    -- Sem dados da linha na mensagem: ela iria para o log.
    RAISE EXCEPTION 'O histórico de papéis só cresce: nenhuma linha muda.' USING ERRCODE = 'restrict_violation';
END $$;

CREATE TRIGGER role_history_append_only BEFORE UPDATE ON accounts.role_history
    FOR EACH ROW EXECUTE FUNCTION accounts.refuse_role_history_update();
