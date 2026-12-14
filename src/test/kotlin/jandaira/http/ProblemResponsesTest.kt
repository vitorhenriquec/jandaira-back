package jandaira.http

import io.quarkus.test.common.WithTestResource
import io.quarkus.test.junit.QuarkusTest
import io.restassured.RestAssured.given
import jakarta.ws.rs.GET
import jakarta.ws.rs.Path
import jandaira.ServicesTestResource
import org.hamcrest.CoreMatchers.equalTo
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Test

@QuarkusTest
@WithTestResource(ServicesTestResource::class)
class ProblemResponsesTest {
    @Test
    fun `an unknown address answers with a problem`() {
        given().get("/api/v1/nao-existe").then().statusCode(404)
            .contentType("application/problem+json").body("status", equalTo(404))
    }

    @Test
    fun `every kind of sending needs the CSRF protection, whatever the address`() {
        listOf("POST", "PUT", "PATCH", "DELETE").forEach { method ->
            given().request(method, "/api/v1/nao-existe").then().statusCode(403)
                .contentType("application/problem+json").body("status", equalTo(403))
        }
    }

    @Test
    fun `another site cannot get permission to send the protection header`() {
        val response = given().header("Origin", "https://outro.exemplo")
            .header("Access-Control-Request-Method", "POST")
            .header("Access-Control-Request-Headers", "x-jandaira-request")
            .options("/api/v1/accounts")
        assertFalse(response.headers.hasHeaderWithName("Access-Control-Allow-Origin"))
    }

    @Test
    fun `an unexpected failure does not show its inner detail`() {
        val response = given().get("/api/test/failure")
        response.then().statusCode(500).contentType("application/problem+json").body("status", equalTo(500))
        assertFalse(response.body.asString().contains(INNER_DETAIL))
    }
}

private const val INNER_DETAIL = "detalhe interno"

/** Só existe nos testes: falha de um jeito que ninguém previu. */
@Path("/test/failure")
class FailingResource {
    @GET
    fun fail(): String = error(INNER_DETAIL)
}
