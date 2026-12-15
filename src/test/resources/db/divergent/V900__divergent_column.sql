-- Só para DivergentSchemaTest: a tabela deixa de bater com SessionEntity.
ALTER TABLE accounts.sessions RENAME COLUMN account_id TO owner_id;
