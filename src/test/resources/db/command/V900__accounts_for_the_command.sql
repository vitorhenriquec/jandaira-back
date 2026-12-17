-- Só nos testes do comando: cada lançamento sobe um banco novo, então as contas nascem com as tabelas.
INSERT INTO accounts.accounts (name, email, password_hash, email_confirmed_at) VALUES
    ('Ana Souza', 'ana.confirmada@exemplo.com', 'x', now()),
    ('Bia Lima', 'bia.sem.confirmar@exemplo.com', 'x', NULL);
