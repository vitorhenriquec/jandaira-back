package jandaira.accounts.domain

/** Qual limite de cadastros barrou a rede (AD-27): cada um tem o seu texto na tela. */
enum class SignUpLimit {
    /** 60 contas criadas em 1 hora. */
    ACCOUNTS,

    /** 20 respostas "já existe uma conta" em 15 minutos. */
    USED_EMAILS,
}
