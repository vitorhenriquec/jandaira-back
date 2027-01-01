package jandaira.accounts.adapters

import jakarta.ws.rs.core.NewCookie
import jandaira.accounts.domain.SessionToken

// Com "__Host-", o navegador só aceita o cookie se ele for Secure, sem Domain e com Path=/.
const val SESSION_COOKIE_NAME = "__Host-jandaira-session"

/** Sem prazo: o navegador descarta o cookie ao fechar. */
fun sessionCookie(token: SessionToken): NewCookie = protectedCookie(token.value).build()

/** Já vencido: o navegador apaga o cookie da sessão, desde que este traga as mesmas proteções. */
fun expiredSessionCookie(): NewCookie = protectedCookie("").maxAge(0).build()

private fun protectedCookie(value: String) = NewCookie.Builder(SESSION_COOKIE_NAME)
    .value(value).path("/").httpOnly(true).secure(true).sameSite(NewCookie.SameSite.LAX)
