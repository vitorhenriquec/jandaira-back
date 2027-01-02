package jandaira.accounts.adapters

import jakarta.ws.rs.core.Response
import jandaira.accounts.domain.Violation
import jandaira.http.FieldError
import jandaira.http.Problem

const val UNPROCESSABLE_CONTENT = 422

/** A mesma recusa de campo fora da regra no cadastro e na troca de senha: `errors` diz qual campo e por quê. */
fun refusedFields(violations: List<Violation>): Response = Problem(
    UNPROCESSABLE_CONTENT, "Confira os campos", "Corrija os campos indicados e envie de novo.",
    violations.map(::toFieldError),
).toResponse()

fun toFieldError(violation: Violation) = FieldError(violation.field.name.lowercase(), violation.code.name)
