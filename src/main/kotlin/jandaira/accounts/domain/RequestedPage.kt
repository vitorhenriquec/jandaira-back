package jandaira.accounts.domain

/** Página pedida de uma lista. A primeira é a 0. */
class RequestedPage private constructor(val index: Int, val size: Int) {
    val firstItem get() = index * size

    companion object {
        const val DEFAULT_SIZE = 20
        const val MAXIMUM_SIZE = 100

        /** Devolve nulo se o tamanho ou o número da página está fora do que a lista aceita. */
        fun check(index: Int, size: Int): RequestedPage? {
            if (index < 0 || size !in 1..MAXIMUM_SIZE) return null
            // Mais longe que isso, a posição do primeiro item não caberia em um número do banco.
            if (index.toLong() * size > Int.MAX_VALUE) return null
            return RequestedPage(index, size)
        }
    }
}
