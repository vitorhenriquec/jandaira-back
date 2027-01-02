package jandaira.accounts.domain

private const val IPV4_BYTES = 4
private const val IPV6_BYTES = 16
private const val IPV6_NETWORK_BYTES = 8

/** Rede de quem tenta entrar. Em IPv6, quem tem um endereço tem o /64 inteiro e trocaria de endereço à vontade. */
class ClientNetwork(address: ByteArray) {
    val prefix: ByteArray = when (address.size) {
        IPV4_BYTES -> address.copyOf()
        IPV6_BYTES -> address.copyOf(IPV6_NETWORK_BYTES)
        else -> throw IllegalArgumentException("Um endereço de rede tem 4 ou 16 bytes")
    }

    override fun toString() = "ClientNetwork(***)"
}
