package jandaira.accounts.domain

enum class AccountField { NAME, EMAIL, PASSWORD }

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
}

/** O que está errado em um campo. Nunca leva o que a pessoa digitou. */
data class Violation(val field: AccountField, val code: ViolationCode)
