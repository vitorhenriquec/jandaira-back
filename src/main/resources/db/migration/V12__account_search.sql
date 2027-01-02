-- A busca e a ordem por nome ignoram acento e maiúscula (AD-3). Fica em "common" porque toda lista usa a mesma regra.
CREATE EXTENSION unaccent SCHEMA common;

-- O texto como a busca o compara. O dicionário vai escrito por extenso: assim o resultado só depende do texto, e a
-- função pode ser IMMUTABLE, que um índice vai exigir.
CREATE FUNCTION common.search_text(value text) RETURNS text LANGUAGE sql IMMUTABLE STRICT PARALLEL SAFE
RETURN lower(common.unaccent('common.unaccent'::regdictionary, value));
