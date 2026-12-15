package jandaira.samples.application

import io.quarkus.mailer.Mailer

/** Envia e-mail fora dos adaptadores, de propósito, para `ArchitectureTest` provar que a regra reprova. */
class ApplicationClassUsingMailer(val mailer: Mailer)
