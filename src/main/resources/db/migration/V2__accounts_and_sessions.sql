CREATE TABLE accounts.accounts (
    id uuid PRIMARY KEY DEFAULT uuidv7(),
    name varchar(120) NOT NULL,
    -- Sempre em minúsculas e sem espaços nas pontas; quem garante é o domínio.
    email varchar(254) NOT NULL UNIQUE,
    password_hash text NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE accounts.sessions (
    -- SHA-256 do código que está no cookie. O código em si nunca é gravado.
    token_hash bytea PRIMARY KEY,
    account_id uuid NOT NULL REFERENCES accounts.accounts (id) ON DELETE CASCADE,
    created_at timestamptz NOT NULL DEFAULT now()
);

CREATE INDEX sessions_account_id ON accounts.sessions (account_id);
