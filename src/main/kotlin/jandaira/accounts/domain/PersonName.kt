package jandaira.accounts.domain

/** Nome que aparece nas aulas publicadas. */
class PersonName private constructor(val value: String) {
    override fun toString() = "PersonName(***)"

    companion object {
        private const val MAXIMUM_LENGTH = 120

        fun check(text: String): Checked<PersonName> {
            val name = text.trim()
            val code = violationOf(name) ?: return Accepted(PersonName(name))
            return Rejected(listOf(Violation(AccountField.NAME, code)))
        }

        private fun violationOf(name: String): ViolationCode? = when {
            name.isEmpty() -> ViolationCode.REQUIRED
            name.characterCount() > MAXIMUM_LENGTH -> ViolationCode.TOO_LONG
            name.hasUnstorableCharacter() -> ViolationCode.INVALID_CHARACTER
            else -> null
        }
    }
}
