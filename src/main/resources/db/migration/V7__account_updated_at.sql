-- O que é de todos os módulos, como a função dos carimbos de tempo. Cada módulo continua dono do próprio esquema.
CREATE SCHEMA common;

-- Grava quando a linha mudou pela última vez. O gatilho alcança o Hibernate e o SQL nativo.
CREATE FUNCTION common.set_updated_at() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    NEW.updated_at = now();
    RETURN NEW;
END $$;

-- O DEFAULT preenche, na mesma instrução, as contas que já existem.
ALTER TABLE accounts.accounts ADD COLUMN updated_at timestamptz NOT NULL DEFAULT now();

CREATE TRIGGER accounts_set_updated_at BEFORE UPDATE ON accounts.accounts
    FOR EACH ROW EXECUTE FUNCTION common.set_updated_at();
