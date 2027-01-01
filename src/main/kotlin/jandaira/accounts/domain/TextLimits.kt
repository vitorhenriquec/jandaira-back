package jandaira.accounts.domain

/** Conta como a pessoa vê: um emoji é um caractere, embora ocupe duas posições na memória. */
internal fun String.characterCount(): Int = codePointCount(0, length)

/** O PostgreSQL recusa o caractere nulo, e metade de um par Unicode não vira UTF-8. */
internal fun String.hasUnstorableCharacter(): Boolean =
    codePoints().anyMatch { Character.isISOControl(it) || Character.getType(it) == Character.SURROGATE.toInt() }
