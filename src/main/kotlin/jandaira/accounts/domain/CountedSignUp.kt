package jandaira.accounts.domain

/** O que conta nos limites de cadastros (AD-27). Campo fora da regra e recusa por limite não contam. */
enum class CountedSignUp {
    /** A conta foi criada. */
    CREATED,

    /** A resposta foi "já existe uma conta", que revela que o e-mail tem conta. */
    EMAIL_ALREADY_USED,
}
