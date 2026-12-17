package jandaira.accounts.adapters

import jakarta.ws.rs.core.NewCookie
import jandaira.accounts.domain.ResetPermission

// Com "__Host-", o navegador só aceita o cookie se ele for Secure, sem Domain e com Path=/.
const val PASSWORD_RESET_COOKIE_NAME = "__Host-jandaira-password-reset"

/**
 * A permissão de trocar a senha, num cookie próprio que não é sessão (AD-31). Strict: nenhum outro site faz o
 * navegador mandá-lo. Sem prazo no cookie: quem conta os 15 minutos é a API.
 */
fun passwordResetCookie(permission: ResetPermission): NewCookie = protectedCookie(permission.value).build()

/** Já vencido: o navegador apaga o cookie da permissão, desde que este traga as mesmas proteções. */
fun expiredPasswordResetCookie(): NewCookie = protectedCookie("").maxAge(0).build()

private fun protectedCookie(value: String) = NewCookie.Builder(PASSWORD_RESET_COOKIE_NAME)
    .value(value).path("/").httpOnly(true).secure(true).sameSite(NewCookie.SameSite.STRICT)
