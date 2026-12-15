package jandaira.accounts.adapters

import io.vertx.core.http.HttpServerRequest
import jandaira.accounts.domain.ClientNetwork
import java.net.InetAddress

/**
 * Rede de quem fez o pedido. O Quarkus já trocou o endereço do Caddy pelo que ele escreveu em X-Forwarded-For;
 * de qualquer outro, ignorou o cabeçalho.
 */
fun HttpServerRequest.clientNetwork(): ClientNetwork {
    // Nunca consulta DNS, nem repete o endereço em uma mensagem de erro que iria para o log.
    val address = remoteAddress().hostAddress() ?: error("O endereço de quem fez o pedido não é um IP")
    return ClientNetwork(InetAddress.ofLiteral(address).address)
}
