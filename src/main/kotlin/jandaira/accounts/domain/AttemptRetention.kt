package jandaira.accounts.domain

import java.time.Duration

/**
 * Por quanto tempo ficam as contagens de tentativas e de pedidos, com os HMACs de e-mail e rede (AD-27, AD-31). Nenhum
 * limite olha mais longe que isso: apagar o que é mais velho não encurta nenhuma espera.
 */
val ATTEMPT_RETENTION: Duration = Duration.ofHours(24)
