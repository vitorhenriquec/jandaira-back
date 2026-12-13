#!/bin/sh
# Lê de arquivos o acesso ao OpenBao, para que ele não apareça em "docker inspect".
set -eu
JANDAIRA_OPENBAO_PAPEL=$(cat /run/secrets/backend-papel)
JANDAIRA_OPENBAO_CHAVE=$(cat /run/secrets/backend-chave)
export JANDAIRA_OPENBAO_PAPEL JANDAIRA_OPENBAO_CHAVE
exec "$@"
