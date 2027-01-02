-- Um papel por conta (AD-16). Nulo é a conta de uma professora, sem papel.
ALTER TABLE accounts.accounts ADD COLUMN role text
    CONSTRAINT accounts_role_known CHECK (role IN ('REVIEWER', 'ADMINISTRATOR'));

-- Cada troca de papel, gravada na mesma transação da troca (AD-29). Só cresce.
CREATE TABLE accounts.role_history (
    id uuid PRIMARY KEY DEFAULT uuidv7(),
    -- Sem cascade: quando a conta for apagada, a linha fica e perde o nome (AD-19, AD-29).
    account_id uuid NOT NULL REFERENCES accounts.accounts (id),
    -- Nulo é sem papel.
    role_before text CONSTRAINT role_history_before_known CHECK (role_before IN ('REVIEWER', 'ADMINISTRATOR')),
    role_after text CONSTRAINT role_history_after_known CHECK (role_after IN ('REVIEWER', 'ADMINISTRATOR')),
    -- A hora do Clock da aplicação, não a do banco.
    changed_at timestamptz NOT NULL,
    -- Quem trocou: uma conta, pela tela, ou o "Sistema", com o nome do comando. Sempre um dos dois.
    changed_by uuid REFERENCES accounts.accounts (id),
    changed_by_system text,
    CONSTRAINT role_history_one_author CHECK ((changed_by IS NULL) <> (changed_by_system IS NULL))
);

CREATE INDEX role_history_account_id ON accounts.role_history (account_id);

-- A API só acrescenta e lê o histórico (AD-29). As migrações rodam com o usuário da API, dono da tabela.
REVOKE UPDATE, DELETE, TRUNCATE ON accounts.role_history FROM CURRENT_USER;
