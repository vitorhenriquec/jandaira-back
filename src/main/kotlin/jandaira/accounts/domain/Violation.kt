package jandaira.accounts.domain

enum class AccountField { NAME, EMAIL, PASSWORD, ROLE }

enum class ViolationCode {
    REQUIRED,
    TOO_LONG,
    INVALID_CHARACTER,
    INCOMPLETE,
    ALREADY_USED,
    TOO_SHORT,
    MISSING_UPPERCASE,
    MISSING_LOWERCASE,
    MISSING_DIGIT,
    MISSING_SYMBOL,
    REPEATED_CHARACTER,

    /** A senha de quem já está com a conta aberta não confere. */
    WRONG,

    /** A Jandaira nunca fica sem administrador (E01-REQ-28). */
    LAST_ADMINISTRATOR,
}

/** O que está errado em um campo. Nunca leva o que a pessoa digitou. */
data class Violation(val field: AccountField, val code: ViolationCode)
