package jandaira.accounts.domain

/** Papel da conta (AD-16). Uma conta tem no máximo um; sem papel, é a conta de uma professora. */
enum class Role {
    REVIEWER,
    ADMINISTRATOR,
}
