package jandaira.accounts.domain

/** Qual limite de pedidos de código barrou a pessoa (AD-31): cada um tem o seu texto na tela. */
enum class ResetCodeLimit {
    /** Um pedido por minuto para o mesmo e-mail. */
    MINUTE,

    /** 5 pedidos por hora ou 10 por dia para o mesmo e-mail. */
    EMAIL,

    /** 60 pedidos por hora na mesma rede, com qualquer e-mail. */
    NETWORK,
}
